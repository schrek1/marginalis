package dev.marginalis.plugin.settings

import com.intellij.ide.ActivityTracker
import com.intellij.openapi.options.ConfigurationException
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.util.xmlb.XmlSerializerUtil
import dev.marginalis.core.CommentThread
import dev.marginalis.core.FoldingPrefs
import dev.marginalis.core.LeavingAStep
import dev.marginalis.core.ListWhileInFront
import dev.marginalis.core.LongThreadFolding
import dev.marginalis.core.MarginTabShows
import dev.marginalis.core.Message
import dev.marginalis.core.Mark
import dev.marginalis.core.MarkSubject
import dev.marginalis.core.Intent
import dev.marginalis.core.People
import dev.marginalis.core.ReadWhen
import dev.marginalis.plugin.store.Authors
import dev.marginalis.plugin.store.MarginalisStore
import dev.marginalis.plugin.testing.Relays
import dev.marginalis.plugin.testing.SettingsPage
import dev.marginalis.plugin.transport.HttpContractTestCase
import dev.marginalis.plugin.ui.MarginalisIcons
import dev.marginalis.plugin.ui.ThreadPanel
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class SettingsPageTest : HttpContractTestCase() {

    private lateinit var saved: MarginalisSettings.State
    private val settings get() = MarginalisSettings.getInstance()

    override fun setUp() {
        super.setUp()
        saved = XmlSerializerUtil.createCopy(settings.state)
        sample()
    }

    override fun tearDown() {
        try {
            settings.loadState(saved)
        } catch (e: Throwable) {
            addSuppressedException(e)
        } finally {
            super.tearDown()
        }
    }

    private fun page() = SettingsPage.open(testRootDisposable)

    private fun bylines(panel: ThreadPanel): List<String> =
        user.shownText(panel).lines().filter { it.matches(Regex("^.+ · \\d{1,2}:\\d{2}.*$")) }.map { it.substringBefore(" · ") }

    private fun openedInFull(threadId: String): ThreadPanel = user.open(threadId).also { user.press(it, "Expand All") }

    private fun relayedBy(login: String, body: String = "From GitHub."): String =
        agent.add("file" to SAMPLE, "line" to 5, "anchor_text" to lineText(5), "body" to body, "relayed" to Relays.reviewComment(101, login = login))

    fun testThePageIsCalledMarginalisAndOpensUnchangedWithTheSavedSettings() {
        settings.state.navigationEnabled = false
        settings.state.displayName = "Ada"
        settings.state.githubLogin = "ada-l"

        val page = page()

        assertEquals("Marginalis", page.title)
        assertFalse(page.isTicked("Allow agent navigation"))
        assertEquals("Ada", page.text("Display name:"))
        assertEquals("ada-l", page.text("GitHub login:"))
        assertTrue(page.isTicked("Show GitHub avatars when no picture is set"))
        assertTrue(page.isTicked("Jump to the next thread after resolving"))
        assertFalse(page.isTicked(STEPS_ACROSS_REVIEW_FILES))
        assertTrue(page.isTicked("Notify when the agent posts elsewhere"))
        assertFalse(page.isTicked(GROUP_STEPS_BY_DEFAULT))
        assertEquals("Auto (system)", page.chosen(TimeFormat.AUTO))
        assertFalse(page.isModified)
    }

    fun testSwitchingAgentNavigationOffRefusesTheAgentsRequestsAndOnAgainAllowsThem() {
        val page = page()

        page.tick("Allow agent navigation", false)
        assertTrue(page.isModified)
        page.apply()
        assertFalse(page.isModified)

        assertRefused(agent.post("navigate", "file" to SAMPLE, "line" to 3), 403, "disabled")

        page.tick("Allow agent navigation", true)
        page.apply()

        val navigated = agent.post("navigate", "file" to SAMPLE, "line" to 3)
        assertEquals(navigated.body, 200, navigated.status)
        assertEquals(3, user.editor().caretModel.logicalPosition.line + 1)
    }

    fun testYourDisplayNameSignsYourRepliesForTheAgentToo() {
        val id = agent.addOnLine(5, "body" to "Which name?")
        val page = page()

        page.type("Display name:", "Ada Lovelace")
        page.apply()
        user.reply(id, "This one.")

        assertEquals(listOf("Claude", "Ada Lovelace"), bylines(user.open(id)))
        assertEquals("Ada Lovelace", agent.threads().single().messages().last().getAsJsonObject("author").string("name"))
    }

    fun testABlankDisplayNameSignsWithYourComputerAccountName() {
        val id = agent.addOnLine(5)
        val page = page()

        page.type("Display name:", "   ")
        page.apply()
        user.reply(id, "Mine.")

        val account = System.getProperty("user.name").replaceFirstChar { it.uppercaseChar() }
        assertEquals(account, bylines(user.open(id)).last())
    }

    fun testRenamingYourselfSignsNewRepliesWhileEarlierOnesKeepTheirName() {
        val id = agent.addOnLine(5)
        user.reply(id, "Before.")
        val before = bylines(user.open(id)).last()
        val page = page()

        page.type("Display name:", "Grace")
        page.apply()
        user.reply(id, "After.")

        assertEquals(listOf("Claude", before, "Grace"), bylines(openedInFull(id)))
        assertEquals(listOf(before, "Grace"), agent.threads().single().messages().drop(1).map { it.getAsJsonObject("author").string("name") })
    }

    fun testYourGitHubLoginMakesYourRelayedCommentsYours() {
        val page = page()
        page.type("Display name:", "Mona")
        page.type("GitHub login:", "@monalisa")
        page.apply()

        val shown = user.shownText(user.open(relayedBy("monalisa")))

        assertTrue(shown, shown.lines().contains("on GitHub"))
        assertTrue(shown, shown.lines().any { it.startsWith("Mona · via Claude · ") })
    }

    fun testANicknameForAnAgentNamesItInPanelsAndInTheStopMenu() {
        val id = agent.addOnLine(5)
        val page = page()

        page.addPerson("claude-main", nickname = "Bard", kind = "Agent")
        assertEquals(listOf(listOf("claude-main", "Bard", "Agent")), page.rows())
        page.apply()
        agent.startWait()

        assertEquals(listOf("Bard"), bylines(user.open(id)))
        assertEquals(listOf("Bard"), user.stoppableAgents())
        assertEquals(listOf(listOf("claude-main", "Bard", "Agent")), page.rows())
    }

    fun testANicknameForAGitHubLoginNamesTheirRelayedComments() {
        val page = page()

        page.addPerson("@mona", nickname = "Mo")
        page.apply()

        val shown = user.shownText(user.open(relayedBy("mona")))
        assertTrue(shown, shown.lines().any { it.startsWith("Mo · via Claude · ") })
        assertEquals(listOf(listOf("mona", "Mo", "Person")), page.rows())
    }

    fun testANicknameReachesPanelsAlreadyOpen() {
        val id = agent.addOnLine(5)
        user.open(id)
        val page = page()

        page.addPerson("claude-main", nickname = "Bard", kind = "Agent")
        page.apply()
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

        assertEquals(listOf("Bard"), bylines(user.panel()))
    }

    fun testSwitchingGitHubAvatarsRedrawsTheAvatarsOfPanelsAlreadyOpen() {
        val id = agent.addOnLine(5)
        val panel = user.open(id)
        val before = user.avatars(panel).single()
        val page = page()

        page.tick("Show GitHub avatars when no picture is set", false)
        page.apply()
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

        assertNotSame(before, user.avatars(panel).single())
    }

    fun testListingSomeoneTwiceIsRefusedAndNothingIsSaved() {
        val page = page()
        page.addPerson("mona", nickname = "Mo")
        page.addPerson("@Mona", nickname = "Lisa")

        val refusal = runCatching { page.apply() }.exceptionOrNull()

        assertInstanceOf(refusal, ConfigurationException::class.java)
        assertEquals("'Mona' is listed twice as a person", refusal!!.localizedMessage)
        assertEquals(emptyList<Any>(), settings.rows)
        assertTrue(page.isModified)
    }

    fun testAnAgentListedTwiceIsRefusedAsAnAgent() {
        val page = page()
        page.addPerson("claude-main", nickname = "Claude", kind = "Agent")
        page.addPerson("claude-main", nickname = "Bard", kind = "Agent")

        val refusal = runCatching { page.apply() }.exceptionOrNull() as ConfigurationException

        assertEquals("'claude-main' is listed twice as an agent", refusal.localizedMessage)
    }

    fun testTheSameNameMayBeAPersonAndAnAgent() {
        val page = page()
        page.addPerson("mona", nickname = "Mo")
        page.addPerson("mona", nickname = "Mo-bot", kind = "Agent")

        page.apply()

        assertEquals(2, settings.rows.size)
    }

    fun testARowLeftWithoutAnIdentityIsDroppedOnApply() {
        val page = page()
        page.addPerson("", nickname = "Nobody")

        page.apply()

        assertEquals(emptyList<Any>(), settings.rows)
        assertEquals(emptyList<List<String>>(), page.rows())
    }

    fun testRemovingSomeoneForgetsTheirNickname() {
        val id = agent.addOnLine(5)
        settings.rows = listOf(People.Row("claude-main", People.Kind.AGENT, "Bard"))
        val page = page()
        assertEquals(listOf(listOf("claude-main", "Bard", "Agent")), page.rows())

        page.select(0)
        page.removeSelected()
        page.apply()

        assertEquals(emptyList<Any>(), settings.rows)
        assertEquals(listOf("Claude"), bylines(user.open(id)))
    }

    fun testANewRowShowsNoPictureUntilItNamesSomeone() {
        val page = page()

        page.startAdding()
        assertNull(page.avatarOf(0))

        page.typeInCell(0, SettingsPage.IDENTITY, "mona", editing = true)
        assertNotNull(page.avatarOf(0))
    }

    fun testRemovingARowWhileTypingInItDropsTheRow() {
        val page = page()
        page.addPerson("mona", nickname = "Mo")
        page.startTyping(0, SettingsPage.NICKNAME).text = "Half"

        page.select(0)
        page.removeSelected()
        page.apply()

        assertEquals(emptyList<List<String>>(), page.rows())
        assertEquals(emptyList<Any>(), settings.rows)
    }

    fun testAnEmptyPeopleTableExplainsWhatShowsInstead() {
        assertEquals("No one added yet: everyone shows their GitHub picture or initials", page().peopleEmptyText)
    }

    fun testAnEditInProgressCountsAsAChangeAndResetDiscardsIt() {
        val page = page()

        page.startAdding().text = "half-typ"
        assertTrue(page.isModified)

        page.reset()

        assertEquals(emptyList<List<String>>(), page.rows())
        assertFalse(page.isModified)
    }

    fun testApplyFinishesTheCellBeingEdited() {
        val page = page()
        page.addPerson("claude-main", kind = "Agent")

        page.startTyping(0, SettingsPage.NICKNAME).text = "Bard"
        page.apply()

        assertEquals(listOf("Bard"), settings.rows.map { it.nickname })
    }

    // FixMe: Known issue - #63 a person or agent added without a nickname or picture vanishes from the table on Apply, without a word
    fun testSomeoneAddedWithoutNicknameOrPictureVanishesOnApply() {
        val page = page()
        page.addPerson("claude-main", kind = "Agent")
        assertEquals(listOf(listOf("claude-main", "", "Agent")), page.rows())

        page.apply()

        assertEquals(emptyList<Any>(), settings.rows)
        assertEquals(emptyList<List<String>>(), page.rows())
        assertFalse(page.isModified)
    }

    fun testResetBringsBackWhatWasSaved() {
        val page = page()
        page.tick("Allow agent navigation", false)
        page.type("Display name:", "Unsaved")
        page.addPerson("mona")

        page.reset()

        assertTrue(page.isTicked("Allow agent navigation"))
        assertEquals("", page.text("Display name:"))
        assertEquals(emptyList<List<String>>(), page.rows())
        assertFalse(page.isModified)
    }

    fun testTurningNotificationsOffSilencesAgentMessagesInOtherFiles() {
        val shown = user.notifications()
        val page = page()

        agent.addOnLine(12, "body" to "Look here.")
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        assertEquals(1, shown.size)

        page.tick("Notify when the agent posts elsewhere", false)
        page.apply()
        agent.addOnLine(14, "body" to "And here.")
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

        assertEquals(1, shown.size)
    }

    fun testTheAutoAdvanceSwitchDecidesWhetherResolvingAStepOpensTheNext() {
        val first = agent.addOnLine(5, "order" to 1, "walkthrough" to "tour", "body" to "Step one")
        val second = agent.addOnLine(15, "order" to 2, "walkthrough" to "tour", "body" to "Step two")
        agent.addOnLine(25, "order" to 3, "walkthrough" to "tour", "body" to "Step three")
        val page = page()

        page.tick("Jump to the next thread after resolving", false)
        page.apply()
        user.press(user.open(first), "Resolve")

        assertEquals(emptyList<ThreadPanel>(), user.panels())
        assertEquals(5, user.editor().caretModel.logicalPosition.line + 1)

        page.tick("Jump to the next thread after resolving", true)
        page.apply()
        user.press(user.open(second), "Resolve")

        assertTrue(user.shownText(user.panel()).contains("Step three"))
        assertEquals(25, user.editor().caretModel.logicalPosition.line + 1)
    }

    fun testThePageOffersKeepingStepsInAReviewAcrossFilesAsAnExperimentAndSavesTheChoice() {
        val page = page()

        page.tick(STEPS_ACROSS_REVIEW_FILES, true)
        assertTrue(page.isModified)
        page.apply()

        assertTrue(settings.state.keepStepsInReviewAcrossFiles)
        assertTrue(page.comments().toString(), page.comments().any { it.startsWith("Relies on a part of the IDE that may change.") })
        page.tick(STEPS_ACROSS_REVIEW_FILES, false)
        page.apply()
        assertFalse(settings.state.keepStepsInReviewAcrossFiles)
    }

    fun testTheTabRowChoicesStartOnAndApplyingOneUpdatesTheToolbarsAndSavesIt() {
        val page = page()
        assertTrue(page.isTicked(THREADS_IN_TAB_ROW))
        assertTrue(page.isTicked(STEPS_SKIP_ORPHANS))
        assertTrue(page.isTicked(COUNT_OPEN_ONLY))
        assertTrue(page.comments().toString(), page.comments().any { "a 2026.1 or newer IDE" in it })

        for ((label, saved) in listOf<Pair<String, () -> Boolean>>(
            THREADS_IN_TAB_ROW to { settings.state.showThreadsInTabRow },
            STEPS_SKIP_ORPHANS to { settings.state.stepsSkipOrphanedThreads },
            COUNT_OPEN_ONLY to { settings.state.tabRowCountsOpenThreadsOnly },
        )) {
            val before = ActivityTracker.getInstance().count
            page.tick(label, false)
            page.apply()

            assertFalse(label, saved())
            assertTrue(label, ActivityTracker.getInstance().count > before)
        }
    }

    fun testTheSteppingChoiceDecidesWhetherTheStepYouLeaveFolds() {
        val first = agent.addOnLine(5, "order" to 1, "walkthrough" to "tour", "body" to "Step one")
        agent.addOnLine(15, "order" to 2, "walkthrough" to "tour", "body" to "Step two")
        val page = page()
        assertEquals(listOf("Fold the step you leave", "Keep it open"), page.options(LeavingAStep.FOLD))
        assertEquals("Fold the step you leave", page.chosen(LeavingAStep.FOLD))

        page.choose(LeavingAStep.FOLD, "Keep it open")
        page.apply()
        user.press(user.open(first), "Next Step")

        assertEquals(LeavingAStep.KEEP_OPEN, settings.leavingAStep)
        assertEquals(2, user.panels().size)
    }

    fun testTheClockChoiceReachesEveryByline() {
        val id = agent.addOnLine(5)
        val page = page()
        assertEquals(listOf("Auto (system)", "12-hour", "24-hour"), page.options(TimeFormat.AUTO))

        page.choose(TimeFormat.AUTO, "12-hour")
        page.apply()
        val twelve = user.shownText(user.open(id)).lines().single { it.startsWith("Claude · ") }
        assertTrue(twelve, twelve.matches(Regex("Claude · \\d{1,2}:\\d{2}\\s?[AaPp]\\.?[Mm]\\.?")))

        page.choose(TimeFormat.AUTO, "24-hour")
        page.apply()
        val twentyFour = user.shownText(user.open(id)).lines().single { it.startsWith("Claude · ") }
        assertTrue(twentyFour, twentyFour.matches(Regex("Claude · \\d{2}:\\d{2}")))
        assertEquals(TimeFormat.TWENTY_FOUR_HOUR, settings.timeFormat)
    }

    fun testTheClockChoiceReachesTheWalkthroughTitlesInTheToolWindow() {
        listOf("morning" to 9, "evening" to 21).forEach { (walkthroughId, hour) ->
            val step = CommentThread(null, null, null, createdAt = today(hour, 15), order = 1, walkthroughId = walkthroughId)
            step.addMessage(Message(Authors.user, walkthroughId))
            MarginalisStore.getInstance(project).threads.add(step)
        }
        val window = user.openToolWindow()
        val page = page()

        page.choose(TimeFormat.AUTO, "24-hour")
        page.apply()
        assertEquals(listOf("Walkthrough · 09:15  1", "Walkthrough · 21:15  1"), window.outline().lines().filter { it.startsWith("Walkthrough") })

        page.choose(TimeFormat.AUTO, "12-hour")
        page.apply()
        val twelve = window.outline().lines().filter { it.startsWith("Walkthrough") }
        assertTrue(twelve.toString(), twelve.all { it.matches(Regex("Walkthrough · \\d{1,2}:15\\s?[AaPp]\\.?[Mm]\\.?  1")) })
    }

    private fun today(hour: Int, minute: Int): Instant =
        LocalDateTime.now().withHour(hour).withMinute(minute).withSecond(0).atZone(ZoneId.systemDefault()).toInstant()

    fun testTheProjectTabChoicesOfferTheirPlainWordLabels() {
        val page = page()

        assertEquals(listOf("Live", "Hold still"), page.options(ListWhileInFront.LIVE))
        assertEquals(listOf("Expanded while the tab is in front", "Only when you click into the thread"), page.options(ReadWhen.EXPANDED_IN_FRONT))

        page.choose(ListWhileInFront.LIVE, "Hold still")
        page.choose(ReadWhen.EXPANDED_IN_FRONT, "Only when you click into the thread")
        page.tick("Expand a collapsed thread when it becomes your move", false)
        page.tick("Group a pull request's relayed conversation", false)
        page.apply()

        assertEquals(ListWhileInFront.HOLD_STILL, settings.listWhileInFront)
        assertEquals(ReadWhen.CLICKED_INTO, settings.readWhen)
        assertFalse(settings.state.expandOnYourMove)
        assertFalse(settings.state.groupRelayedConversation)
    }

    fun testTheMarginTabShowsWithSomethingInItUntilYouChooseToKeepItOpen() {
        val page = page()
        assertEquals(listOf("Keep the Margin tab open", "Show it when there's something in it"), page.options(MarginTabShows.ALWAYS))
        assertEquals("Show it when there's something in it", page.chosen(MarginTabShows.ALWAYS))

        page.choose(MarginTabShows.ALWAYS, "Keep the Margin tab open")
        page.apply()

        assertEquals(MarginTabShows.ALWAYS, settings.marginTabShows)
    }

    fun testWhatCountsAsReadSaysWhereAReadThreadDropsItsEnvelope() {
        val page = page()

        assertTrue(page.comments().any { "A thread you've read drops its ✉ in the tool window, its stripe icon and the tab title, and an FYI asks nothing more." in it })
    }

    fun testTheLongThreadChoicesOpenWithTheirDefaults() {
        val page = page()

        assertEquals(
            listOf("Fold every read message", "Fold long read messages", "Fold nothing"),
            page.options(LongThreadFolding.FOLD_EVERY_READ_MESSAGE),
        )
        assertEquals("Fold every read message", page.chosen(LongThreadFolding.FOLD_EVERY_READ_MESSAGE))
        assertFalse(page.isTicked(ALWAYS_FIRST))
        assertTrue(page.isTicked(ASK_FOR_SUMMARY))
        assertTrue(page.labels().contains("Open long threads with:"))
        assertTrue(page.comments().any { "Agents pick this up from the guide when their next session starts." in it })
    }

    fun testTheLongThreadChoicesApply() {
        val page = page()

        page.choose(LongThreadFolding.FOLD_EVERY_READ_MESSAGE, "Fold long read messages")
        page.tick(ALWAYS_FIRST, true)
        page.tick(ASK_FOR_SUMMARY, false)
        assertTrue(page.isModified)
        page.apply()

        assertFalse(page.isModified)
        assertEquals(FoldingPrefs(LongThreadFolding.FOLD_LONG_READ_MESSAGES, keepFirstOpen = true), settings.foldingPrefs)
        assertFalse(settings.state.askForSummaryLine)
    }

    fun testResetBringsBackTheSavedLongThreadChoices() {
        settings.longThreadFolding = LongThreadFolding.FOLD_NOTHING
        val page = page()

        page.choose(LongThreadFolding.FOLD_NOTHING, "Fold long read messages")
        page.tick(ALWAYS_FIRST, true)
        page.tick(ASK_FOR_SUMMARY, false)
        page.reset()

        assertEquals("Fold nothing", page.chosen(LongThreadFolding.FOLD_NOTHING))
        assertFalse(page.isTicked(ALWAYS_FIRST))
        assertTrue(page.isTicked(ASK_FOR_SUMMARY))
        assertFalse(page.isModified)
    }

    fun testTheIntentLegendShowsEachGlyphWithWhatItMeans() {
        val legend = page().legend()

        assertEquals(
            listOf(
                "Finding: something to fix",
                "Guidance: how to write the code around here",
                "Question: an answer is wanted",
                "FYI: praise, context, a heads-up; nothing is owed once you've read it",
                "Ordinary: a comment with no stated intent",
            ),
            legend.map { it.first },
        )
        assertEquals(
            listOf(Intent.FINDING, Intent.GUIDANCE, Intent.QUESTION, Intent.FYI, null).map { MarginalisIcons.mark(Mark(MarkSubject.LINE, it)) },
            legend.map { it.second },
        )
    }

    private companion object {
        const val ALWAYS_FIRST = "Always show the first message"
        const val ASK_FOR_SUMMARY = "Ask agents to open each reply with a one-line summary"
        const val STEPS_ACROSS_REVIEW_FILES = "Keep walkthrough steps in a pull or merge request review across files (experimental)"
        const val GROUP_STEPS_BY_DEFAULT = "Group consecutive steps by file by default"
        const val THREADS_IN_TAB_ROW = "Show a file's margin threads in the editor tab row"
        const val STEPS_SKIP_ORPHANS = "Previous and Next Margin Thread in File skip orphaned threads"
        const val COUNT_OPEN_ONLY = "Count only open threads in the tab row"
    }
}

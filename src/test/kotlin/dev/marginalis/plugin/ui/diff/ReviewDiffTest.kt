package dev.marginalis.plugin.ui.diff

import com.intellij.diff.tools.fragmented.UnifiedDiffViewer
import com.intellij.diff.tools.util.base.IgnorePolicy
import com.intellij.testFramework.PlatformTestUtil
import dev.marginalis.plugin.testing.Gutter
import dev.marginalis.plugin.testing.LiveBadge
import dev.marginalis.plugin.testing.PluginUnload
import dev.marginalis.plugin.testing.ReviewDiffs
import dev.marginalis.plugin.transport.HttpContractTestCase
import dev.marginalis.plugin.ui.ThreadInlayManager

class ReviewDiffTest : HttpContractTestCase() {

    private val diffs by lazy { ReviewDiffs(project, testRootDisposable) }

    private fun text(lines: List<String>) = lines.joinToString("\n") + "\n"

    private val base get() = text((1..60).map(::lineText))

    private val pullRequest get() = text(
        (1..60).flatMap { line ->
            when (line) {
                5 -> emptyList()
                10 -> listOf("// added 1", "// added 2", "// added 3", lineText(line))
                else -> listOf(lineText(line))
            }
        },
    )

    fun testASideBySideReviewShowsTheThreadOnTheLineItAnchorsToInThePullRequest() {
        sample()
        agent.addOnLine(20, "body" to "Check this")

        val diff = diffs.sideBySide(SAMPLE, base, pullRequest)

        assertEquals(listOf(22), diff.iconRows())
        assertEquals(lineText(20), diff.textOfRow(22))
    }

    fun testAUnifiedReviewShowsTheThreadOnTheRowShowingItsAnchoredLine() {
        sample()
        agent.addOnLine(20, "body" to "Check this")

        val diff = diffs.unified(SAMPLE, base, pullRequest)

        val row = diff.iconRows().single()
        assertEquals(lineText(20), diff.textOfRow(row))
    }

    fun testOpeningAThreadFromAUnifiedReviewPutsItsPanelUnderItsAnchoredRow() {
        sample()
        agent.addOnLine(20, "body" to "Check this")
        val diff = diffs.unified(SAMPLE, base, pullRequest)
        val row = diff.iconRows().single()

        diff.clickIcon(row)

        assertEquals(1, diff.panels().size)
        assertEquals(lineText(20), diff.textOfRow(diff.panelRows().single()))
    }

    fun testAnOpenPanelStaysUnderItsRowWhenAUnifiedReviewIgnoresWhitespace() {
        sample()
        agent.addOnLine(20, "body" to "Check this")
        val reindented = text((1..60).flatMap { if (it == 10) listOf("// added", "  " + lineText(it)) else listOf(lineText(it)) })
        val diff = diffs.unified(SAMPLE, base, reindented)
        diff.clickIcon(diff.iconRows().single())
        val rowBefore = diff.panelRows().single()
        val settings = (diff.viewer as UnifiedDiffViewer).textSettings
        val policy = settings.ignorePolicy
        try {
            settings.ignorePolicy = IgnorePolicy.IGNORE_WHITESPACES
            diff.rediff()

            val row = diff.panelRows().single()
            assertTrue("the review should have moved its rows", row != rowBefore)
            assertEquals(lineText(20), diff.textOfRow(row))
            assertEquals(listOf(row), diff.iconRows())
            diff.clickIcon(row)
            assertEquals(emptyList<Any>(), diff.panels())
        } finally {
            settings.ignorePolicy = policy
        }
    }

    fun testAnAddedFileShowsItsThreads() {
        sample()
        agent.addOnLine(20, "body" to "Check this")

        val diff = diffs.added(SAMPLE, pullRequest)

        assertEquals(listOf(22), diff.iconRows())
    }

    fun testAnOrphanWhoseAnchorIsInThePullRequestShowsInASideBySideReview() {
        sample()
        agent.addOnLine(20, "body" to "Gone locally")
        eraseLine(20)
        agent.threads()

        val diff = diffs.sideBySide(SAMPLE, base, pullRequest)

        assertEquals(listOf(22), diff.iconRows())
        assertTrue(diff.tooltipAt(22), diff.tooltipAt(22).contains("orphaned"))
    }

    fun testAnOrphanWhoseAnchorIsInThePullRequestShowsInAUnifiedReview() {
        sample()
        agent.addOnLine(20, "body" to "Gone locally")
        eraseLine(20)
        agent.threads()

        val diff = diffs.unified(SAMPLE, base, pullRequest)

        val row = diff.iconRows().single()
        assertEquals(lineText(20), diff.textOfRow(row))
    }

    fun testAResolvedThreadShowsInNoReview() {
        sample()
        val id = agent.addOnLine(20, "body" to "Done")
        agent.post("comment_resolve", "thread_id" to id)

        assertEquals(emptyList<Int>(), diffs.sideBySide(SAMPLE, base, pullRequest).iconRows())
        assertEquals(emptyList<Int>(), diffs.unified(SAMPLE, base, pullRequest).iconRows())
    }

    fun testAThreadWhoseAnchorIsNotInAUnifiedReviewOpensNoPanelThere() {
        sample()
        val id = agent.addOnLine(5, "body" to "Removed by the pull request")
        val diff = diffs.unified(SAMPLE, base, pullRequest)

        ThreadInlayManager.open(project, diff.editor, user.thread(id))

        assertEquals(emptyList<Any>(), diff.panels())
    }

    fun testAThreadWhoseAnchorIsNotInASideBySideReviewOpensNoPanelThere() {
        sample()
        val id = agent.addOnLine(5, "body" to "Removed by the pull request")
        val diff = diffs.sideBySide(SAMPLE, base, pullRequest)

        ThreadInlayManager.open(project, diff.editor, user.thread(id))

        assertEquals(emptyList<Any>(), diff.panels())
    }

    fun testAUnifiedDiffOfLocalChangesShowsTheIconAndOpensTheThread() {
        sample()
        agent.addOnLine(20, "body" to "Check this")

        val diff = diffs.localChanges(SAMPLE, pullRequest, unified = true)
        val row = diff.iconRows().single()
        diff.clickIcon(row)

        assertEquals(lineText(20), diff.textOfRow(row))
        assertEquals(listOf(row), diff.panelRows())
    }

    fun testAnOrphanShowsNoIconInAUnifiedDiffOfLocalChanges() {
        sample()
        agent.addOnLine(20, "body" to "Gone locally")
        eraseLine(20)
        agent.threads()

        val diff = diffs.localChanges(SAMPLE, pullRequest, unified = true)

        assertEquals(emptyList<Int>(), diff.iconRows())
    }

    fun testAFileLevelThreadShowsOnTheFirstLineOfAUnifiedDiffOfLocalChangesAndOpensThere() {
        sample()
        agent.add("file" to SAMPLE, "body" to "split this file")

        val diff = diffs.localChanges(SAMPLE, pullRequest, unified = true)
        val row = diff.iconRows().single()
        diff.clickIcon(row)

        assertEquals(lineText(1), diff.textOfRow(row))
        assertEquals(1, diff.panels().size)
    }

    fun testAResolvedThreadShowsNoIconInAUnifiedDiffOfLocalChanges() {
        sample()
        val id = agent.addOnLine(20, "body" to "Done")
        agent.post("comment_resolve", "thread_id" to id)

        assertEquals(emptyList<Int>(), diffs.localChanges(SAMPLE, pullRequest, unified = true).iconRows())
    }

    fun testClosingAUnifiedDiffOfLocalChangesLeavesNothingListening() {
        sample()
        agent.addOnLine(20, "body" to "Check this")
        val listeningForLive = store.liveListenerCount
        val listeningToTheMargin = store.threads.listenerCount
        val diff = diffs.localChanges(SAMPLE, pullRequest, unified = true)
        diff.clickIcon(diff.iconRows().single())

        diff.close()

        assertEquals(listeningForLive, store.liveListenerCount)
        assertEquals(listeningToTheMargin, store.threads.listenerCount)
    }

    fun testASideBySideDiffOfLocalChangesGetsNoIconsOfItsOwn() {
        sample()
        agent.addOnLine(20, "body" to "Check this")

        val diff = diffs.localChanges(SAMPLE, pullRequest, unified = false)

        assertEquals(listOf(20), Gutter.linesShowing(project, document(), "Check this"))
        assertEquals(emptyList<Int>(), diff.iconRows())
    }

    fun testANewThreadAppearsInAnOpenReview() {
        sample()
        val diff = diffs.sideBySide(SAMPLE, base, pullRequest)

        agent.addOnLine(20, "body" to "Late")

        assertEquals(listOf(22), diff.iconRows())
    }

    fun testAReviewsMarksCarryTheLiveBadgeWhileTheProjectIsLive() {
        sample()
        agent.addOnLine(20, "body" to "Check this")
        val diff = diffs.sideBySide(SAMPLE, base, pullRequest)
        assertFalse(LiveBadge.shownIn(diff.iconAt(22)))

        user.goProjectLive()
        assertTrue(LiveBadge.shownIn(diff.iconAt(22)))

        user.stopProjectLive()
        assertFalse(LiveBadge.shownIn(diff.iconAt(22)))
    }

    fun testClosingAReviewLeavesNothingListeningForLiveChanges() {
        sample()
        agent.addOnLine(20, "body" to "Check this")
        val listening = store.liveListenerCount
        val diff = diffs.sideBySide(SAMPLE, base, pullRequest)

        diff.close()

        assertEquals(listening, store.liveListenerCount)
    }

    fun testClosingAReviewWhereAThreadWasOpenedLeavesNothingListeningToTheMargin() {
        sample()
        agent.addOnLine(20, "body" to "Check this")
        val listening = store.threads.listenerCount
        val diff = diffs.unified(SAMPLE, base, pullRequest)
        diff.clickIcon(diff.iconRows().single())
        assertEquals(1, diff.panels().size)

        diff.close()

        assertEquals(listening, store.threads.listenerCount)
    }

    fun testClosingAReviewLetsGoOfItsIconsAndStillTellsTheViewersOtherListeners() {
        sample()
        agent.addOnLine(20, "body" to "Check this")
        val diff = diffs.sideBySide(SAMPLE, base, pullRequest)
        diff.clickIcon(22)
        val icons = diff.iconHighlighters()
        assertEquals(1, icons.size)

        diff.close()

        assertTrue(diff.laterListenersToldOfClose)
        assertTrue(icons.none { it.isValid })
        assertNull(diff.editor.getUserData(ThreadInlayManager.SHOWN_THREADS))
        assertNull(diff.baseEditor.getUserData(ThreadInlayManager.SHOWN_THREADS))
    }

    fun testAThreadAddedAfterAReviewClosedStillReachesTheEditor() {
        sample()
        val diff = diffs.sideBySide(SAMPLE, base, pullRequest)
        diff.close()

        agent.addOnLine(30, "body" to "After the diff closed")

        assertNotNull(user.gutterIcon(SAMPLE, 30))
    }

    fun testUpdatingThePluginWithAReviewOpenTakesItsIconsPanelsAndListenersOutOfTheDiff() {
        sample()
        agent.addOnLine(20, "body" to "Open in the review")
        val listening = store.threads.listenerCount
        val diff = diffs.unified(SAMPLE, base, pullRequest)
        diff.clickIcon(diff.iconRows().single())
        assertEquals(1, diff.panels().size)

        val failure = PluginUnload.forUpdate()

        assertNull(failure)
        assertEquals(emptyList<Int>(), diff.iconRows())
        assertEquals(emptyList<Any>(), diff.panels())
        assertNull(diff.editor.getUserData(ThreadInlayManager.SHOWN_THREADS))
        assertEquals(listening, store.threads.listenerCount)
    }

    fun testADiffOfLocalChangesThatBuildsANewViewerOpensTheThreadThatWasOpen() {
        sample()
        agent.addOnLine(20, "body" to "Check this")
        val diff = diffs.localChanges(SAMPLE, pullRequest, unified = false)
        diff.clickProjectFileIcon(20)
        assertEquals(listOf(20), diff.panelRows())

        val rebuilt = diff.rebuilt()

        assertEquals(listOf(20), rebuilt.panelRows())
    }

    fun testAReviewRebuiltInABackgroundTabOpensItsThreadOnceBroughtToFront() {
        sample()
        agent.addOnLine(20, "body" to "Open in the review")
        val diff = diffs.sideBySide(SAMPLE, base, pullRequest)
        diff.clickIcon(22)
        val rebuilt = diff.rebuilt(inBackground = true)

        rebuilt.broughtToFront()

        assertEquals(listOf(22), rebuilt.panelRows())
    }

    fun testUpdatingThePluginWhileARebuiltReviewWaitsInABackgroundTabLeavesItsThreadClosed() {
        sample()
        agent.addOnLine(20, "body" to "Open in the review")
        val diff = diffs.sideBySide(SAMPLE, base, pullRequest)
        diff.clickIcon(22)
        val rebuilt = diff.rebuilt(inBackground = true)

        assertNull(PluginUnload.forUpdate { rebuilt.broughtToFront() })

        assertEquals(emptyList<Int>(), rebuilt.panelRows())
    }

    fun testUpdatingThePluginJustAsARebuiltReviewLandsItsDiffLeavesItsThreadClosed() {
        sample()
        agent.addOnLine(20, "body" to "Open in the review")
        val diff = diffs.sideBySideDiffedOnTheEdt(SAMPLE, base, pullRequest)
        diff.clickIcon(22)
        val rebuilt = diff.rebuilt(inBackground = true)
        rebuilt.broughtToFrontBeforeAnythingLaterRuns()

        assertNull(PluginUnload.forUpdate { PlatformTestUtil.dispatchAllEventsInIdeEventQueue() })

        assertEquals(emptyList<Int>(), rebuilt.panelRows())
    }

    fun testUpdatingThePluginWithAReviewOpenForgetsWhatBothItsEditorsShow() {
        sample()
        agent.addOnLine(20, "body" to "Open in the review")
        val diff = diffs.sideBySide(SAMPLE, base, pullRequest)
        assertNotNull(diff.editor.getUserData(ThreadInlayManager.SHOWN_THREADS))
        assertNotNull(diff.baseEditor.getUserData(ThreadInlayManager.SHOWN_THREADS))

        assertNull(PluginUnload.forUpdate())

        assertNull(diff.editor.getUserData(ThreadInlayManager.SHOWN_THREADS))
        assertNull(diff.baseEditor.getUserData(ThreadInlayManager.SHOWN_THREADS))
    }

    fun testClosingADiffOfLocalChangesForgetsWhatItsBaseShows() {
        sample()
        val diff = diffs.localChanges(SAMPLE, pullRequest, unified = false)
        assertNotNull(diff.baseEditor.getUserData(ThreadInlayManager.SHOWN_THREADS))
        assertNull(diff.editor.getUserData(ThreadInlayManager.SHOWN_THREADS))

        diff.close()

        assertNull(diff.baseEditor.getUserData(ThreadInlayManager.SHOWN_THREADS))
    }
}

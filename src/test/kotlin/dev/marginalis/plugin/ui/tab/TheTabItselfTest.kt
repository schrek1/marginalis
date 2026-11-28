package dev.marginalis.plugin.ui.tab

import com.intellij.openapi.fileEditor.ex.FileEditorProviderManager
import com.intellij.openapi.fileEditor.impl.EditorTabPresentationUtil
import com.intellij.util.IconUtil
import dev.marginalis.plugin.ui.MarginalisIcons

class TheTabItselfTest : MarginTabTestCase() {

    fun testAnEmptyMarginIsTitledMarginAndExplainsWhatProjectThreadsAreFor() {
        sample()
        agent.addOnLine(5, "body" to "About a line, not the project")

        assertEquals("Margin", tab.title())
        assertEquals("0 open · 0 your move · 0 agent's move", tab.counts())
        assertEquals(listOf(EMPTY_STATE, NEW_PROJECT_THREAD), shown())
    }

    fun testAProjectStepsCardKeepsTheProjectMarkWithoutAStripe() {
        agent.ask("Project step", "order" to 1, "walkthrough" to "tour")

        assertSame(MarginalisIcons.ProjectMark, tab.markShown("Project step"))
        assertEquals(16, tab.markShown("Project step").iconWidth)
    }

    fun testTheTitleShowsWhatWaitsOnYouAndWhatWaitsOnTheAgent() {
        val first = agent.ask("Which release name?")
        agent.ask("Ship on Friday?")
        assertEquals("✉ 2", tab.title())

        tab.panel("Which release name?").let {
            user.type(it, "Oak.")
            user.submit(it)
        }

        assertEquals("✉ 1 · ✈ 1", tab.title())
        assertEquals("2 open · 1 your move · 1 agent's move · 2 new", tab.counts())
        agent.post("comment_resolve", "thread_id" to first)
        assertEquals("✉ 1", tab.title())
    }

    fun testTheOpenTabsLabelFollowsTheSignalsAsThreadsChange() {
        assertEquals("Margin", tab.shownTitle())
        val first = agent.ask("Which release name?")
        tab.waitForShownTitle("✉ 1")

        agent.post("comment_resolve", "thread_id" to first)

        tab.waitForShownTitle("Margin")
    }

    fun testOnlyOpenProjectThreadsCountTowardsTheTitle() {
        sample()
        agent.addOnLine(5, "body" to "A line question")
        agent.add("file" to SAMPLE, "body" to "A file question")
        val resolved = agent.ask("Settled already")
        agent.post("comment_resolve", "thread_id" to resolved)

        assertEquals("Margin", tab.title())
        assertEquals("0 open · 0 your move · 0 agent's move", tab.counts())
    }

    fun testTheTabCarriesTheMarginalisIcon() {
        assertSame(MarginalisIcons.MarginTab, tab.tabIcon())
    }

    fun testOpeningTheMarginShowsOnlyTheMarginEditor() {
        tab.close()

        val opened = tab.editors.openFile(tab.file, true, true)

        assertEquals(listOf("Margin"), opened.map { it.name })
        assertEquals(listOf(MarginEditorProvider::class.java), FileEditorProviderManager.getInstance().getProviderList(project, tab.file).map { it.javaClass })
        assertFalse(opened.single().isModified)
        assertTrue(opened.single().isValid)
        assertSame(tab.file, opened.single().file)
    }

    fun testHalfWrittenRepliesAreStillThereWhenTheTabOpensAgain() {
        agent.ask("Which release name?")
        user.type(tab.panel("Which release name?"), "Maybe Oak")
        tab.newProjectThread()
        user.type(tab.draft()!!, "Plan the 0.3 release")

        tab.close()
        tab.open()

        assertEquals("Maybe Oak", user.composer(tab.panel("Which release name?")).text)
        assertEquals("Plan the 0.3 release", user.composer(tab.draft()!!).text)
    }

    fun testThreadsThatArriveWhileTheTabIsClosedAreThereWhenItOpens() {
        tab.close()

        agent.ask("Which release name?")
        tab.open()

        assertEquals(listOf("✉ Which release name? ● [expanded]"), shown())
        assertEquals("✉ 1", tab.title())
    }

    fun testOtherFilesKeepTheirOwnTitleAndIcon() {
        val file = tab.openFileInFront(sample())

        assertEquals("Sample.kt", EditorTabPresentationUtil.getEditorTabTitle(project, file))
        assertNotSame(MarginalisIcons.MarginTab, IconUtil.getIcon(file, 0, project))
    }
}

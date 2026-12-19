package dev.marginalis.plugin.actions

import com.intellij.ide.ActivityTracker
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.ActionUiKind
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.actionSystem.PlatformCoreDataKeys
import com.intellij.openapi.actionSystem.Presentation
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.LogicalPosition
import com.intellij.openapi.fileEditor.FileEditor
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.openapi.fileEditor.ex.FileEditorProviderManager
import com.intellij.openapi.fileEditor.impl.FileEditorManagerImpl
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.ui.popup.JBPopup
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.ui.SimpleColoredComponent
import com.intellij.ui.UiInterceptors
import com.intellij.util.ui.UIUtil
import com.intellij.util.xmlb.XmlSerializerUtil
import dev.marginalis.plugin.settings.MarginalisSettings
import dev.marginalis.plugin.testing.MarginTab
import dev.marginalis.plugin.testing.ReviewDiff
import dev.marginalis.plugin.testing.ReviewDiffs
import dev.marginalis.plugin.transport.HttpContractTestCase
import javax.swing.JList

class ThreadsInAFileTest : HttpContractTestCase() {

    private lateinit var saved: MarginalisSettings.State
    private val settings get() = MarginalisSettings.getInstance().state

    override fun setUp() {
        super.setUp()
        saved = XmlSerializerUtil.createCopy(settings)
        sample()
    }

    override fun tearDown() {
        try {
            MarginalisSettings.getInstance().loadState(saved)
        } catch (e: Throwable) {
            addSuppressedException(e)
        } finally {
            super.tearDown()
        }
    }

    private val pill: AnAction get() = action("marginalis.fileThreadsTabRow")
    private val list: AnAction get() = action("marginalis.fileThreads")
    private val next: AnAction get() = action("marginalis.nextFileThread")
    private val previous: AnAction get() = action("marginalis.previousFileThread")

    private fun action(id: String): AnAction = ActionManager.getInstance().getAction(id)

    private val sampleFile: VirtualFile get() = project.guessProjectDir()!!.findFileByRelativePath(SAMPLE)!!

    private fun tabRow(file: VirtualFile = sampleFile, fileEditor: FileEditor? = null): DataContext = SimpleDataContext.builder()
        .add(CommonDataKeys.PROJECT, project)
        .add(CommonDataKeys.VIRTUAL_FILE, file)
        .add(PlatformCoreDataKeys.FILE_EDITOR, fileEditor)
        .build()

    private fun inEditor(editor: Editor = user.editor()): DataContext = SimpleDataContext.builder()
        .add(CommonDataKeys.PROJECT, project)
        .add(CommonDataKeys.EDITOR, editor)
        .add(CommonDataKeys.VIRTUAL_FILE, sampleFile)
        .build()

    private fun presented(action: AnAction, context: DataContext, place: String = FileThreadsTabRowAction.PLACE): Presentation {
        val event = AnActionEvent.createEvent(context, action.templatePresentation.clone(), place, ActionUiKind.TOOLBAR, null)
        action.update(event)
        return event.presentation
    }

    private fun step(action: AnAction, context: DataContext) {
        val event = AnActionEvent.createEvent(context, action.templatePresentation.clone(), FileThreadsTabRowAction.PLACE, ActionUiKind.TOOLBAR, null)
        action.update(event)
        check(event.presentation.isEnabled) { "${event.presentation.text} is greyed out" }
        action.actionPerformed(event)
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
    }

    private fun listed(context: DataContext = inEditor()): List<String> {
        val rows = mutableListOf<String>()
        UiInterceptors.register(object : UiInterceptors.UiInterceptor<JBPopup>(JBPopup::class.java) {
            override fun doIntercept(popup: JBPopup) {
                val shown = UIUtil.findComponentOfType(popup.content, JList::class.java)!!
                @Suppress("UNCHECKED_CAST")
                val threads = shown as JList<Any>
                for (index in 0 until threads.model.size) {
                    val row = threads.cellRenderer.getListCellRendererComponent(threads, threads.model.getElementAt(index), index, false, false)
                    rows += (row as SimpleColoredComponent).getCharSequence(false).toString().trim()
                }
                Disposer.dispose(popup)
            }
        })
        try {
            val event = AnActionEvent.createEvent(context, list.templatePresentation.clone(), FileThreadsTabRowAction.PLACE, ActionUiKind.TOOLBAR, null)
            list.actionPerformed(event)
            PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        } finally {
            UiInterceptors.clear()
        }
        return rows
    }

    private fun caretAt(line: Int, editor: Editor = user.editor()) = editor.caretModel.moveToLogicalPosition(LogicalPosition(line - 1, 0))

    private fun caretLine(editor: Editor = user.editor()): Int = editor.caretModel.logicalPosition.line + 1

    private fun orphan(id: String, line: Int) {
        eraseLine(line)
        agent.threads()
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        check(user.thread(id).status is dev.marginalis.core.ThreadStatus.Orphaned) { "$id did not orphan" }
    }

    fun testThePillIsShownOnlyForAFileWithThreadsAndWhileTheSettingIsOn() {
        user.openFile(SAMPLE)
        assertFalse(presented(pill, tabRow()).isVisible)

        agent.addOnLine(10)
        assertTrue(presented(pill, tabRow()).isVisible)

        settings.showThreadsInTabRow = false
        assertFalse(presented(pill, tabRow()).isVisible)
    }

    fun testWithNoOpenThreadsThePillHidesUnlessItCountsEveryThread() {
        user.openFile(SAMPLE)
        agent.post("comment_resolve", "thread_id" to agent.addOnLine(10))

        assertFalse(presented(pill, tabRow()).isVisible)

        settings.tabRowCountsOpenThreadsOnly = false
        assertTrue(presented(pill, tabRow()).isVisible)
    }

    fun testTheTabRowCountsOpenThreadsOnlyUnlessSwitchedOff() {
        user.openFile(SAMPLE)
        agent.addOnLine(10)
        agent.addOnLine(20)
        agent.post("comment_resolve", "thread_id" to agent.addOnLine(30))
        orphan(agent.addOnLine(40), 40)

        assertEquals("2 open margin threads in this file", presented(list, tabRow()).text)

        settings.tabRowCountsOpenThreadsOnly = false
        assertEquals("4 margin threads in this file", presented(list, tabRow()).text)
    }

    fun testTheRightClickMenuKeepsTheListsMenuName() {
        user.openFile(SAMPLE)
        agent.addOnLine(10)

        assertEquals("Margin Threads in This File", presented(list, inEditor(), ActionPlaces.EDITOR_POPUP).text)
    }

    fun testTheArrowsAreHiddenWithoutThreadsAndGreyedOutWithNothingThatWay() {
        user.openFile(SAMPLE)
        assertFalse(presented(next, inEditor()).isVisible)

        agent.addOnLine(10)
        caretAt(10)

        assertTrue(presented(next, inEditor()).isVisible)
        assertFalse(presented(next, inEditor()).isEnabled)
        assertFalse(presented(previous, inEditor()).isEnabled)
        assertEquals("Next Margin Thread in File", presented(next, inEditor()).text)
    }

    fun testTheArrowsStepByLineOverResolvedAndFileLevelThreads() {
        agent.add("file" to SAMPLE, "body" to "about the file")
        agent.addOnLine(10)
        agent.post("comment_resolve", "thread_id" to agent.addOnLine(15))
        agent.addOnLine(20)
        user.openFile(SAMPLE)
        caretAt(1)

        step(next, inEditor())
        assertEquals(10, caretLine())
        step(next, inEditor())
        assertEquals(20, caretLine())
        step(previous, inEditor())
        assertEquals(10, caretLine())
    }

    fun testTheArrowsSkipOrphanedThreadsUnlessSwitchedOff() {
        agent.addOnLine(10)
        val orphaned = agent.addOnLine(20)
        agent.addOnLine(30)
        orphan(orphaned, 20)
        user.openFile(SAMPLE)
        caretAt(10)

        step(next, inEditor())
        assertEquals(29, caretLine())

        settings.stepsSkipOrphanedThreads = false
        caretAt(10)
        step(next, inEditor())
        assertEquals(20, caretLine())
    }

    fun testTheArrowsAndTheListFollowThreadsWhenLinesAreInsertedAbove() {
        agent.addOnLine(10, "body" to "ten")
        agent.addOnLine(20, "body" to "twenty")
        user.openFile(SAMPLE)
        insertLinesAbove(5, 3)

        caretAt(12)
        step(next, inEditor())
        assertEquals(13, caretLine())

        caretAt(22)
        step(previous, inEditor())
        assertEquals(13, caretLine())

        assertEquals(listOf("L13", "L23"), listed().map { it.substringBefore(' ') })
    }

    fun testOrphanedThreadsAreListedAfterTheOpenOnes() {
        val orphaned = agent.addOnLine(10, "body" to "gone")
        agent.addOnLine(30, "body" to "here")
        orphan(orphaned, 10)
        user.openFile(SAMPLE)

        val rows = listed()

        assertEquals(2, rows.size)
        assertTrue(rows[0], rows[0].startsWith("L29") && rows[0].endsWith("here"))
        assertTrue(rows[1], rows[1].startsWith("orphaned") && rows[1].endsWith("gone"))
    }

    fun testTheArrowsInAnotherEditorOfTheFileStepFromThatEditorsCaret() {
        agent.addOnLine(10)
        agent.addOnLine(20)
        user.openFile(SAMPLE)
        caretAt(1)
        val provider = FileEditorProviderManager.getInstance().getProviderList(project, sampleFile).first()
        val otherSplit = provider.createEditor(project, sampleFile) as TextEditor
        Disposer.register(testRootDisposable, otherSplit)
        caretAt(15, otherSplit.editor)

        step(next, tabRow(fileEditor = otherSplit))

        assertEquals(20, caretLine())
    }

    fun testAThreadChangeUpdatesTheToolbars() {
        val before = ActivityTracker.getInstance().count

        agent.addOnLine(10)
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()

        assertTrue(ActivityTracker.getInstance().count > before)
    }

    private val editors: FileEditorManagerImpl by lazy { MarginTab(project, testRootDisposable).editors }

    private fun reviewInATab(after: String = (listOf("// added 1", "// added 2", "// added 3") + (1..60).map(::lineText)).joinToString("\n") + "\n"): ReviewDiff =
        ReviewDiffs(project, testRootDisposable).inATab(editors, SAMPLE, (1..60).joinToString("\n") { lineText(it) } + "\n", after, unified = false, user::dataContextOf)

    fun testInADiffTabThePillCountsTheFilesThreadsAndTheArrowsStayInTheDiff() {
        agent.addOnLine(10)
        agent.addOnLine(20)
        val diff = reviewInATab()
        val diffTab = editors.selectedEditor!!
        diff.putCaretOnRow(1)

        assertTrue(presented(pill, tabRow(diffTab.file!!)).isVisible)
        assertEquals("2 open margin threads in this file", presented(list, tabRow(diffTab.file!!)).text)
        step(next, tabRow(diffTab.file!!))

        assertSame(diffTab, editors.selectedEditor)
        assertEquals(13, caretLine(diff.editor))
    }

    fun testWithTheCaretInADiffTheArrowsStayInTheDiff() {
        agent.addOnLine(10)
        agent.addOnLine(20)
        val diff = reviewInATab()
        val diffTab = editors.selectedEditor!!
        diff.putCaretOnRow(14)

        step(next, user.dataContextOf(diff.editor.contentComponent))

        assertSame(diffTab, editors.selectedEditor)
        assertEquals(23, caretLine(diff.editor))
    }

    fun testWithTheCaretOnTheBaseSideOfADiffTheArrowsStayInTheDiff() {
        agent.addOnLine(10)
        agent.addOnLine(20)
        val diff = reviewInATab()
        val diffTab = editors.selectedEditor!!
        diff.putCaretOnRow(1)
        diff.putCaretOnRow(14, on = diff.baseEditor)

        step(next, user.dataContextOf(diff.baseEditor.contentComponent))

        assertSame(diffTab, editors.selectedEditor)
        assertEquals(23, caretLine(diff.editor))
    }

    fun testADiffOfNoProjectFileShowsNoPill() {
        agent.addOnLine(10)
        ReviewDiffs(project, testRootDisposable).clipboardInATab(editors, "a\n", "b\n", user::dataContextOf)

        assertFalse(presented(pill, tabRow(editors.selectedEditor!!.file!!)).isVisible)
    }
}

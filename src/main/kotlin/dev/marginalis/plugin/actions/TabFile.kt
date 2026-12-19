package dev.marginalis.plugin.actions

import com.intellij.diff.tools.util.DiffDataKeys
import com.intellij.diff.tools.util.side.TwosideTextDiffViewer
import com.intellij.diff.util.LineCol
import com.intellij.diff.util.Side
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.PlatformCoreDataKeys
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorKind
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorWithTextEditors
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.openapi.project.Project
import dev.marginalis.core.CommentThread
import dev.marginalis.core.FileThreadList
import dev.marginalis.core.ThreadStatus
import dev.marginalis.plugin.ProjectPaths
import dev.marginalis.plugin.settings.MarginalisSettings
import dev.marginalis.plugin.store.MarginalisStore
import dev.marginalis.plugin.ui.ThreadInlayManager
import dev.marginalis.plugin.ui.WalkthroughNavigator

/**
 * The project file the selected tab shows, with the editor showing it. A diff tab's own file is not a project file:
 * there it is the file of the diff's current content, and the editor is the diff side that shows its threads.
 */
internal class TabFile private constructor(
    val project: Project,
    val path: String,
    val editor: Editor?,
    private val caretLineInEditor: () -> Int? = { editor?.caretModel?.logicalPosition?.line },
) {
    val caretLine: Int? get() = caretLineInEditor()

    private val store get() = MarginalisStore.getInstance(project)

    private val inDiff: Boolean = editor != null && (editor.editorKind == EditorKind.DIFF || editor.getUserData(ThreadInlayManager.SHOWN_THREADS) != null)

    val name: String get() = path.substringAfterLast('/')

    val threads: List<CommentThread>
        get() = FileThreadList.of(store.threads.all().filter { it.file == path }.onEach { store.syncLine(it) }, path)

    val threadsCountedInTabRow: List<CommentThread>
        get() = if (MarginalisSettings.getInstance().state.tabRowCountsOpenThreadsOnly) threads.filter { it.status is ThreadStatus.Open } else threads

    /** Where a thread shows in [editor]: a diff shows a revision, at other lines than the file. */
    val lineOf: (CommentThread) -> Int? = editor?.getUserData(ThreadInlayManager.SHOWN_THREADS)?.lineOf ?: store::syncLine

    /** Opens [thread] where this tab shows it, so a diff stays the diff; elsewhere in the file's own editor. */
    fun show(thread: CommentThread) {
        if (inDiff && editor != null && WalkthroughNavigator.navigateWithin(editor, project, thread)) return
        WalkthroughNavigator.navigateTo(project, thread)
    }

    companion object {
        fun of(e: AnActionEvent): TabFile? {
            val project = e.project ?: return null
            val file = e.getData(CommonDataKeys.VIRTUAL_FILE) ?: return null
            val focused = e.getData(CommonDataKeys.EDITOR)?.takeIf { it.virtualFile == file || it.editorKind == EditorKind.DIFF }
            focused?.let { editor -> pathWithThreadsIn(project, editor)?.let { return TabFile(project, it, editor) } }
            if (focused?.editorKind == EditorKind.DIFF) {
                (e.getData(DiffDataKeys.DIFF_VIEWER) as? TwosideTextDiffViewer)?.let { viewer ->
                    val right = viewer.getEditor(Side.RIGHT)
                    pathWithThreadsIn(project, right)?.let { path ->
                        return TabFile(project, path, right) { viewer.transferPosition(Side.LEFT, LineCol.fromCaret(focused)).line }
                    }
                }
            }
            val tab = e.getData(PlatformCoreDataKeys.FILE_EDITOR)?.takeIf { it.file == file }
                ?: FileEditorManager.getInstance(project).getSelectedEditor(file)
            ProjectPaths.of(project, file)?.let { path -> return TabFile(project, path, (tab as? TextEditor)?.editor) }
            return (tab as? FileEditorWithTextEditors)?.let { inDiff(project, it) }
        }

        private fun inDiff(project: Project, diff: FileEditorWithTextEditors): TabFile? =
            diff.embeddedEditors.firstNotNullOfOrNull { editor -> pathWithThreadsIn(project, editor)?.let { TabFile(project, it, editor) } }

        // A diff side holding the file's own document shows its threads like any editor; a revision's side carries
        // the threads it shows, and the base side none.
        private fun pathWithThreadsIn(project: Project, editor: Editor): String? {
            editor.getUserData(ThreadInlayManager.SHOWN_THREADS)?.let { shown -> return shown.file.takeIf { shown.showsThreads } }
            return FileDocumentManager.getInstance().getFile(editor.document)?.let { ProjectPaths.of(project, it) }
        }
    }
}

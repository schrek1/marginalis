package dev.marginalis.plugin.actions

import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorWithTextEditors
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.openapi.project.Project
import dev.marginalis.core.CommentThread
import dev.marginalis.core.FileThreadList
import dev.marginalis.plugin.ProjectPaths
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
    private val inDiff: Boolean,
) {
    val name: String get() = path.substringAfterLast('/')

    val threads: List<CommentThread> get() = FileThreadList.of(MarginalisStore.getInstance(project).threads.all(), path)

    /** Where a thread shows in [editor]: a diff shows a revision, at other lines than the file. */
    val lineOf: (CommentThread) -> Int? = editor?.getUserData(ThreadInlayManager.SHOWN_THREADS)?.lineOf ?: CommentThread::line

    /** Opens [thread] where this tab shows it, so a diff stays the diff; elsewhere in the file's own editor. */
    fun show(thread: CommentThread) {
        if (inDiff && editor != null && WalkthroughNavigator.navigateWithin(editor, project, thread)) return
        WalkthroughNavigator.navigateTo(project, thread)
    }

    companion object {
        fun of(e: AnActionEvent): TabFile? {
            val project = e.project ?: return null
            val file = e.getData(CommonDataKeys.VIRTUAL_FILE) ?: return null
            val selected = FileEditorManager.getInstance(project).getSelectedEditor(file)
            ProjectPaths.of(project, file)?.let { path ->
                // The tab row's context carries the file, not always its editor.
                val editor = e.getData(CommonDataKeys.EDITOR)?.takeIf { it.virtualFile == file } ?: (selected as? TextEditor)?.editor
                return TabFile(project, path, editor, inDiff = false)
            }
            val diff = selected as? FileEditorWithTextEditors ?: return null
            return diff.embeddedEditors.firstNotNullOfOrNull { editor ->
                pathWithThreadsIn(project, editor)?.let { TabFile(project, it, editor, inDiff = true) }
            }
        }

        // A diff side holding the file's own document shows its threads like any editor; a revision's side carries
        // the threads it shows, and the base side none.
        private fun pathWithThreadsIn(project: Project, editor: Editor): String? {
            editor.getUserData(ThreadInlayManager.SHOWN_THREADS)?.let { shown -> return shown.file.takeIf { shown.showsThreads } }
            return FileDocumentManager.getInstance().getFile(editor.document)?.let { ProjectPaths.of(project, it) }
        }
    }
}

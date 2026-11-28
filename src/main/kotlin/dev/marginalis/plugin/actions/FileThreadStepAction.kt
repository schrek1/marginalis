package dev.marginalis.plugin.actions

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.TextEditor
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import dev.marginalis.core.CommentThread
import dev.marginalis.core.FileThreadList
import dev.marginalis.plugin.ProjectPaths
import dev.marginalis.plugin.store.MarginalisStore
import dev.marginalis.plugin.ui.WalkthroughNavigator

class PreviousFileThreadAction : FileThreadStepAction(forward = false)

class NextFileThreadAction : FileThreadStepAction(forward = true)

/** Steps from the caret to the nearest open thread of the file by line, and opens it. */
abstract class FileThreadStepAction(private val forward: Boolean) : AnAction() {

    // The caret is read on the EDT, where the editor lives.
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun update(e: AnActionEvent) {
        val file = e.getData(CommonDataKeys.VIRTUAL_FILE)
        e.presentation.isVisible = FileThreadsAction.threadsOf(e.project, file).isNotEmpty()
        e.presentation.isEnabled = e.presentation.isVisible && target(e) != null
        e.presentation.icon = if (forward) AllIcons.General.ChevronRight else AllIcons.General.ChevronLeft
        if (e.place == FileThreadsTabRowAction.PLACE) {
            e.presentation.text = if (forward) "Next Marginalis thread" else "Previous Marginalis thread"
        }
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        target(e)?.let { WalkthroughNavigator.navigateTo(project, it) }
    }

    private fun target(e: AnActionEvent): CommentThread? {
        val project = e.project ?: return null
        val file = e.getData(CommonDataKeys.VIRTUAL_FILE) ?: return null
        val path = ProjectPaths.of(project, file) ?: return null
        val caretLine = caretLine(e, project, file) ?: return null
        val threads = MarginalisStore.getInstance(project).threads.all()
        return if (forward) FileThreadList.next(threads, path, caretLine) else FileThreadList.previous(threads, path, caretLine)
    }

    // The tab row's context carries the file, not always its editor.
    private fun caretLine(e: AnActionEvent, project: Project, file: VirtualFile): Int? {
        val editor = e.getData(CommonDataKeys.EDITOR)?.takeIf { it.virtualFile == file }
            ?: (FileEditorManager.getInstance(project).getSelectedEditor(file) as? TextEditor)?.editor
        return editor?.caretModel?.logicalPosition?.line
    }
}

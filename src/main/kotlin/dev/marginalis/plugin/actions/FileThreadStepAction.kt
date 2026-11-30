package dev.marginalis.plugin.actions

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import dev.marginalis.core.CommentThread
import dev.marginalis.core.FileThreadList
import dev.marginalis.plugin.store.MarginalisStore

class PreviousFileThreadAction : FileThreadStepAction(forward = false)

class NextFileThreadAction : FileThreadStepAction(forward = true)

/** Steps from the caret to the nearest open thread of the file by line, and opens it. */
abstract class FileThreadStepAction(private val forward: Boolean) : AnAction() {

    // The caret is read on the EDT, where the editor lives.
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun update(e: AnActionEvent) {
        val tab = TabFile.of(e)
        e.presentation.isVisible = tab?.threads.orEmpty().isNotEmpty()
        e.presentation.isEnabled = e.presentation.isVisible && tab?.let(::target) != null
        e.presentation.icon = if (forward) AllIcons.General.ChevronRight else AllIcons.General.ChevronLeft
        if (e.place == FileThreadsTabRowAction.PLACE) {
            e.presentation.text = if (forward) "Next Marginalis thread" else "Previous Marginalis thread"
        }
    }

    override fun actionPerformed(e: AnActionEvent) {
        val tab = TabFile.of(e) ?: return
        target(tab)?.let(tab::show)
    }

    private fun target(tab: TabFile): CommentThread? {
        val caretLine = tab.editor?.caretModel?.logicalPosition?.line ?: return null
        val threads = MarginalisStore.getInstance(tab.project).threads.all()
        return if (forward) FileThreadList.next(threads, tab.path, caretLine, tab.lineOf)
        else FileThreadList.previous(threads, tab.path, caretLine, tab.lineOf)
    }
}

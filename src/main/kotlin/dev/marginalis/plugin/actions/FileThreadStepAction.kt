package dev.marginalis.plugin.actions

import com.intellij.icons.AllIcons
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import dev.marginalis.core.CommentThread
import dev.marginalis.core.FileThreadList
import dev.marginalis.plugin.settings.MarginalisSettings
import dev.marginalis.plugin.store.MarginalisStore

class PreviousFileThreadAction : FileThreadStepAction(forward = false)

class NextFileThreadAction : FileThreadStepAction(forward = true)

abstract class FileThreadStepAction(private val forward: Boolean) : AnAction() {

    // The caret is read on the EDT, where the editor lives.
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun update(e: AnActionEvent) {
        val tab = TabFile.of(e)
        e.presentation.isVisible = tab?.threads.orEmpty().isNotEmpty()
        e.presentation.isEnabled = e.presentation.isVisible && tab?.let(::target) != null
        e.presentation.icon = if (forward) AllIcons.General.ChevronRight else AllIcons.General.ChevronLeft
    }

    override fun actionPerformed(e: AnActionEvent) {
        val tab = TabFile.of(e) ?: return
        target(tab)?.let(tab::show)
    }

    private fun target(tab: TabFile): CommentThread? {
        val caretLine = tab.caretLine ?: return null
        val threads = MarginalisStore.getInstance(tab.project).threads.all()
        val includeOrphans = !MarginalisSettings.getInstance().state.stepsSkipOrphanedThreads
        return if (forward) FileThreadList.next(threads, tab.path, caretLine, tab.lineOf, includeOrphans)
        else FileThreadList.previous(threads, tab.path, caretLine, tab.lineOf, includeOrphans)
    }
}

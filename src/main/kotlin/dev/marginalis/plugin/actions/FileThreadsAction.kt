package dev.marginalis.plugin.actions

import com.intellij.openapi.actionSystem.ActionButtonComponent
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.util.text.StringUtil
import com.intellij.ui.ColoredListCellRenderer
import com.intellij.ui.SimpleTextAttributes
import dev.marginalis.core.CommentThread
import dev.marginalis.core.ThreadStatus
import dev.marginalis.plugin.settings.MarginalisSettings
import dev.marginalis.plugin.ui.MarginalisIcons
import dev.marginalis.plugin.ui.MarkdownRenderer
import dev.marginalis.plugin.ui.WalkthroughNavigator
import javax.swing.JList

/** Every thread of the file in one popup, across walkthroughs, loose comments and resolved ones. */
class FileThreadsAction : AnAction() {

    // A diff tab's file is read from its viewer, which lives on the EDT.
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun update(e: AnActionEvent) {
        val tab = TabFile.of(e)
        e.presentation.isEnabledAndVisible = tab?.threads.orEmpty().isNotEmpty()
        if (tab == null || e.place != FileThreadsTabRowAction.PLACE) {
            e.presentation.icon = MarginalisIcons.Brand
            return
        }
        val openOnly = MarginalisSettings.getInstance().state.tabRowCountsOpenThreadsOnly
        val count = tab.threadsCountedInTabRow.size
        e.presentation.icon = CountIcon(MarginalisIcons.Brand, count)
        e.presentation.text = countText(count, openOnly)
    }

    private fun countText(count: Int, openOnly: Boolean): String {
        val kind = if (openOnly) "open margin thread" else "margin thread"
        return if (count == 1) "1 $kind in this file" else "$count ${kind}s in this file"
    }

    override fun actionPerformed(e: AnActionEvent) {
        val tab = TabFile.of(e) ?: return
        val project = tab.project
        val threads = tab.threads.ifEmpty { return }
        val popup = JBPopupFactory.getInstance()
            .createPopupChooserBuilder(threads)
            .setTitle("Threads in ${tab.name}")
            .setRenderer(RowRenderer(project))
            .setNamerForFiltering { rowText(project, it) }
            .setItemChosenCallback(tab::show)
            .createPopup()
        val button = e.inputEvent?.component?.takeIf { it is ActionButtonComponent && it.isShowing }
        val editor = e.getData(CommonDataKeys.EDITOR)
        when {
            button != null -> popup.showUnderneathOf(button)
            editor != null -> popup.showInBestPositionFor(editor)
            else -> popup.showInBestPositionFor(e.dataContext)
        }
    }

    private class RowRenderer(private val project: Project) : ColoredListCellRenderer<CommentThread>() {
        override fun customizeCellRenderer(
            list: JList<out CommentThread>,
            thread: CommentThread,
            index: Int,
            selected: Boolean,
            hasFocus: Boolean,
        ) {
            val notOpen = thread.status !is ThreadStatus.Open
            val plain = if (notOpen) SimpleTextAttributes.GRAYED_ATTRIBUTES else SimpleTextAttributes.REGULAR_ATTRIBUTES
            icon = MarginalisIcons.markOf(listOf(thread))
            append("${placeOf(thread)}  ", SimpleTextAttributes.GRAYED_ATTRIBUTES)
            append("${listName(project, thread)}  ", if (notOpen) plain else SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
            append(firstWords(thread), plain)
        }
    }

    internal companion object {
        fun placeOf(thread: CommentThread): String = when {
            thread.status is ThreadStatus.Orphaned -> "orphaned"
            else -> thread.line?.let { "L${it + 1}" } ?: "file"
        }

        fun listName(project: Project, thread: CommentThread): String =
            thread.order?.let { "${WalkthroughNavigator.title(project, thread)} #$it" } ?: "Comment"

        fun firstWords(thread: CommentThread): String =
            StringUtil.shortenTextWithEllipsis(MarkdownRenderer.previewText(thread.messages.firstOrNull()?.body ?: ""), 60, 0)

        fun rowText(project: Project, thread: CommentThread): String =
            "${placeOf(thread)} ${listName(project, thread)} ${firstWords(thread)}"
    }
}

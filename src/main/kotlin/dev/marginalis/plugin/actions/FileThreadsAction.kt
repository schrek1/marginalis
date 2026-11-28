package dev.marginalis.plugin.actions

import com.intellij.openapi.actionSystem.ActionButtonComponent
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.ColoredListCellRenderer
import com.intellij.ui.SimpleTextAttributes
import dev.marginalis.core.CommentThread
import dev.marginalis.core.FileThreadList
import dev.marginalis.core.ThreadStatus
import dev.marginalis.plugin.ProjectPaths
import dev.marginalis.plugin.store.MarginalisStore
import dev.marginalis.plugin.ui.MarginalisIcons
import dev.marginalis.plugin.ui.MarkdownRenderer
import dev.marginalis.plugin.ui.WalkthroughNavigator
import javax.swing.JList

/** Every thread of the file in one popup, across walkthroughs, loose comments and resolved ones. */
class FileThreadsAction : AnAction() {

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val count = threadsOf(e.project, e.getData(CommonDataKeys.VIRTUAL_FILE)).size
        e.presentation.isEnabledAndVisible = count > 0
        e.presentation.icon = if (e.place == FileThreadsTabRowAction.PLACE) CountIcon(MarginalisIcons.Brand, count) else MarginalisIcons.Brand
        e.presentation.text = if (count == 1) "1 margin thread in this file" else "$count margin threads in this file"
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val file = e.getData(CommonDataKeys.VIRTUAL_FILE) ?: return
        val threads = threadsOf(project, file).ifEmpty { return }
        val popup = JBPopupFactory.getInstance()
            .createPopupChooserBuilder(threads)
            .setTitle("Threads in ${file.name}")
            .setRenderer(RowRenderer(project))
            .setNamerForFiltering { rowText(project, it) }
            .setItemChosenCallback { WalkthroughNavigator.navigateTo(project, it) }
            .createPopup()
        val button = e.inputEvent?.component?.takeIf { it is ActionButtonComponent && it.isShowing }
        if (button != null) popup.showUnderneathOf(button) else popup.showInBestPositionFor(e.dataContext)
    }

    private class RowRenderer(private val project: Project) : ColoredListCellRenderer<CommentThread>() {
        override fun customizeCellRenderer(
            list: JList<out CommentThread>,
            thread: CommentThread,
            index: Int,
            selected: Boolean,
            hasFocus: Boolean,
        ) {
            val resolved = thread.status is ThreadStatus.Resolved
            val plain = if (resolved) SimpleTextAttributes.GRAYED_ATTRIBUTES else SimpleTextAttributes.REGULAR_ATTRIBUTES
            icon = MarginalisIcons.markOf(listOf(thread))
            append("${placeOf(thread)}  ", SimpleTextAttributes.GRAYED_ATTRIBUTES)
            append("${listName(project, thread)}  ", if (resolved) plain else SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
            append(firstWords(thread), plain)
        }
    }

    internal companion object {
        fun threadsOf(project: Project?, file: VirtualFile?): List<CommentThread> {
            if (project == null || file == null) return emptyList()
            val path = ProjectPaths.of(project, file) ?: return emptyList()
            return FileThreadList.of(MarginalisStore.getInstance(project).threads.all(), path)
        }

        fun placeOf(thread: CommentThread): String = thread.line?.let { "L${it + 1}" } ?: "file"

        fun listName(project: Project, thread: CommentThread): String =
            thread.order?.let { "${WalkthroughNavigator.title(project, thread)} #$it" } ?: "Comment"

        fun firstWords(thread: CommentThread): String =
            StringUtil.shortenTextWithEllipsis(MarkdownRenderer.previewText(thread.messages.firstOrNull()?.body ?: ""), 60, 0)

        fun rowText(project: Project, thread: CommentThread): String =
            "${placeOf(thread)} ${listName(project, thread)} ${firstWords(thread)}"
    }
}

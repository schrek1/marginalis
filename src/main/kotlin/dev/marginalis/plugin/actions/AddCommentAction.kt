package dev.marginalis.plugin.actions

import com.intellij.diff.tools.util.DiffDataKeys
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.TextRange
import dev.marginalis.core.CommentThread
import dev.marginalis.core.Segment
import dev.marginalis.core.ThreadStatus
import dev.marginalis.plugin.ProjectPaths
import dev.marginalis.plugin.store.MarginalisStore
import dev.marginalis.plugin.ui.ThreadChooserPopup
import dev.marginalis.plugin.ui.ThreadInlayManager
import dev.marginalis.plugin.ui.diff.ReviewDiffComments

class AddCommentAction : AnAction() {

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val editor = e.getData(CommonDataKeys.EDITOR)
        val project = e.project
        e.presentation.isEnabledAndVisible = editor != null && project != null &&
            (editor.getUserData(ThreadInlayManager.SHOWN_THREADS) != null || projectPathOf(project, editor) != null)
    }

    override fun actionPerformed(e: AnActionEvent) {
        val editor = e.getData(CommonDataKeys.EDITOR) ?: return
        val project = e.project ?: return
        // A review diff editor shows a revision's copy of the file, never the file itself.
        val shown = editor.getUserData(ThreadInlayManager.SHOWN_THREADS)
        val relPath = shown?.file ?: projectPathOf(project, editor) ?: return

        val document = editor.document
        val segment = captureSegment(editor)
        val line = when {
            segment != null -> document.getLineNumber(editor.selectionModel.selectionStart)
            else -> editor.caretModel.logicalPosition.line.coerceIn(0, document.lineCount - 1)
        }

        // A selection always drafts: a span thread beside an existing one is
        // how a second point on the same line gets raised.
        if (segment == null) {
            val store = MarginalisStore.getInstance(project)
            val lineOf = shown?.lineOf ?: { thread -> if (store.markerOf(thread)?.isValid == true) store.syncLine(thread) else null }
            val existing = store.threads.all().filter { thread ->
                thread.file == relPath &&
                    thread.status !is ThreadStatus.Resolved &&
                    lineOf(thread) == line
            }
            existing.singleOrNull()?.let {
                ThreadInlayManager.open(project, editor, it)
                return
            }
            if (existing.size > 1) {
                ThreadChooserPopup.show(project, editor, existing)
                return
            }
        }

        if (shown != null) return ReviewDiffComments.start(project, editor, e.getData(DiffDataKeys.DIFF_VIEWER), relPath)

        val anchorText = document.getText(
            TextRange(document.getLineStartOffset(line), document.getLineEndOffset(line)),
        )
        ThreadInlayManager.openDraft(project, editor, CommentThread(relPath, line, anchorText, segment = segment))
    }

    private fun projectPathOf(project: Project, editor: Editor): String? =
        FileDocumentManager.getInstance().getFile(editor.document)?.let { ProjectPaths.of(project, it) }

    companion object {
        fun captureSegment(editor: Editor): Segment? {
            val selection = editor.selectionModel
            if (!selection.hasSelection()) return null
            return Segment.capture(editor.document.charsSequence, selection.selectionStart, selection.selectionEnd)
        }
    }
}

package dev.marginalis.plugin.ui.diff

import com.intellij.codeInsight.hint.HintManager
import com.intellij.diff.FrameDiffTool
import com.intellij.diff.contents.DocumentContent
import com.intellij.diff.tools.fragmented.UnifiedDiffViewer
import com.intellij.diff.tools.util.side.OnesideTextDiffViewer
import com.intellij.diff.tools.util.side.TwosideTextDiffViewer
import com.intellij.diff.util.LineCol
import com.intellij.diff.util.Side
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.util.TextRange
import dev.marginalis.core.AnchorPolicy
import dev.marginalis.core.CommentThread
import dev.marginalis.core.Segment
import dev.marginalis.plugin.actions.AddCommentAction
import dev.marginalis.plugin.store.MarginalisStore
import dev.marginalis.plugin.ui.ThreadInlayManager

/**
 * Starts a thread from a selection in a review diff, whose editors show revision copies rather than the file.
 *
 * The thread lives on the working copy, so it is created only where the selected line is found there: the agent then
 * reads the code the thread is about. A selection on the old side anchors where the new side has that spot, and the
 * draft opens with the old lines quoted.
 */
object ReviewDiffComments {

    fun start(project: Project, editor: Editor, viewer: FrameDiffTool.DiffViewer?, path: String) {
        val pick = Pick.of(viewer, editor)
            ?: return hint(editor, "Margin threads start from the changed version of this file")
        val workingCopy = project.guessProjectDir()?.findFileByRelativePath(path)
            ?.let { FileDocumentManager.getInstance().getDocument(it) }
        val anchorText = lineText(pick.newSide, pick.newLine)
        val anchor = workingCopy?.let { document ->
            AnchorPolicy.findAnchor(
                lineCount = document.lineCount,
                lineTextAt = { line -> lineText(document, line) },
                nearLine = pick.newLine,
                anchorText = anchorText,
                segment = pick.segment,
            )
        } ?: return hint(pick.editor, "This line is not in your working copy: check out the merge request's branch first")

        val thread = CommentThread(path, anchor.line, lineText(workingCopy, anchor.line), segment = pick.segment)
        pick.quote?.let { quote ->
            MarginalisStore.getInstance(project).drafts[thread.id] = MarginalisStore.Draft("```\n$quote\n```\n\n", null)
        }
        ThreadInlayManager.openDraft(project, pick.editor, thread, markerDocument = workingCopy)
    }

    private fun hint(editor: Editor, text: String) = HintManager.getInstance().showInformationHint(editor, text)

    /**
     * Where a selection in a diff editor lands on the new side.
     *
     * @property editor the diff editor that shows the new side's line, where the draft opens
     * @property quote the selected old-side text, for a selection that only exists on the old side
     */
    private class Pick(
        val editor: Editor,
        val newSide: Document,
        val newLine: Int,
        val segment: Segment?,
        val quote: String?,
    ) {
        companion object {
            fun of(viewer: FrameDiffTool.DiffViewer?, editor: Editor): Pick? {
                val line = selectedLine(editor)
                return when (viewer) {
                    is TwosideTextDiffViewer -> {
                        val newSide = newDocument(viewer.getContent(Side.RIGHT)) ?: return null
                        if (viewer.getEditor(Side.RIGHT) === editor) onNewSide(editor, newSide, line)
                        else onOldSide(viewer.getEditor(Side.RIGHT), newSide, viewer.transferPosition(Side.LEFT, LineCol(line)).line, editor)
                    }

                    is UnifiedDiffViewer -> {
                        val newSide = newDocument(viewer.getContent(Side.RIGHT)) ?: return null
                        val newLine = viewer.transferLineFromOnesideStrict(Side.RIGHT, line)
                        if (newLine >= 0) onNewSide(editor, newSide, newLine)
                        else onOldSide(editor, newSide, viewer.transferLineFromOneside(Side.RIGHT, line), editor)
                    }

                    is OnesideTextDiffViewer ->
                        if (viewer.side == Side.RIGHT) newDocument(viewer.content)?.let { onNewSide(editor, it, line) } else null

                    else -> null
                }
            }

            private fun onNewSide(editor: Editor, newSide: Document, newLine: Int) =
                Pick(editor, newSide, newLine, AddCommentAction.captureSegment(editor), quote = null)

            private fun onOldSide(newEditor: Editor, newSide: Document, newLine: Int, oldEditor: Editor) =
                Pick(newEditor, newSide, nearestCodeLine(newSide, newLine), segment = null, quote = selectedText(oldEditor))

            // A removed block often leaves a blank line behind, and a blank anchor matches any blank line nearby.
            private fun nearestCodeLine(document: Document, line: Int): Int {
                val start = line.coerceIn(0, document.lineCount - 1)
                return (start downTo 0).firstOrNull { lineText(document, it).isNotBlank() }
                    ?: (start until document.lineCount).firstOrNull { lineText(document, it).isNotBlank() }
                    ?: start
            }

            private fun newDocument(content: Any?): Document? =
                (content as? DocumentContent)?.document?.takeIf { it.lineCount > 0 }

            private fun selectedLine(editor: Editor): Int = editor.document.getLineNumber(
                if (editor.selectionModel.hasSelection()) editor.selectionModel.selectionStart else editor.caretModel.offset,
            )

            private fun selectedText(editor: Editor): String {
                val document = editor.document
                val selection = editor.selectionModel
                val range =
                    if (selection.hasSelection()) TextRange(selection.selectionStart, selection.selectionEnd)
                    else document.getLineNumber(editor.caretModel.offset).let { TextRange(document.getLineStartOffset(it), document.getLineEndOffset(it)) }
                return document.getText(range).trimEnd('\n')
            }
        }
    }

    private fun lineText(document: Document, line: Int): String =
        document.getText(TextRange(document.getLineStartOffset(line), document.getLineEndOffset(line)))
}

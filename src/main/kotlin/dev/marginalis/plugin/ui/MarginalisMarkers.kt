package dev.marginalis.plugin.ui

import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.impl.DocumentMarkupModel
import com.intellij.openapi.editor.markup.HighlighterLayer
import com.intellij.openapi.editor.markup.HighlighterTargetArea
import com.intellij.openapi.editor.markup.LineMarkerRendererEx
import com.intellij.openapi.editor.markup.RangeHighlighter
import com.intellij.openapi.editor.markup.TextAttributes
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.util.TextRange
import com.intellij.ui.JBColor
import com.intellij.util.ui.JBUI
import dev.marginalis.core.AnchorPolicy
import dev.marginalis.core.CommentThread
import dev.marginalis.core.ThreadStatus
import dev.marginalis.plugin.store.MarginalisStore
import java.awt.Color
import java.awt.Graphics
import java.awt.Rectangle

/**
 * The one place markers are made — creation, rehydration and reopen all
 * attach through here so the segment and gutter-icon rules can't drift
 * apart between call sites. EDT only.
 */
object MarginalisMarkers {

    /** Painted just above the caret-row layer so search results and diagnostics still paint over it. */
    private val SPAN_TINT = TextAttributes().apply {
        backgroundColor = JBColor(Color(0xF3, 0xE4, 0xF6), Color(0x43, 0x32, 0x49))
    }

    fun attach(project: Project, thread: CommentThread, document: Document) {
        val hinted = thread.line ?: return
        val store = MarginalisStore.getInstance(project)
        store.removeMarker(thread)?.let { remove(project, it) }
        removeSelectionBlock(project, thread)
        val markup = DocumentMarkupModel.forDocument(document, project, true)
        var line = hinted.coerceIn(0, document.lineCount - 1)
        thread.line = line

        val segment = thread.segment
        val span = segment?.let {
            AnchorPolicy.findAnchor(
                lineCount = document.lineCount,
                lineTextAt = { candidate -> lineText(document, candidate) },
                nearLine = line,
                anchorText = thread.anchorText ?: "",
                segment = it,
            ) as? AnchorPolicy.Anchor.Span
        }
        val highlighter = if (span != null) {
            line = span.line
            thread.line = line
            val lineStart = document.getLineStartOffset(span.line)
            val spanEnd = lineStart + span.endExclusive
            if (segment.selection.isNotEmpty()) {
                val block = markup.addRangeHighlighter(
                    spanEnd,
                    selectionEnd(document, span.line, segment.selection),
                    HighlighterLayer.CARET_ROW + 1,
                    SPAN_TINT,
                    HighlighterTargetArea.EXACT_RANGE,
                )
                block.lineMarkerRenderer = SelectionGutterBar
                store.setSelectionBlock(thread, block)
            }
            markup.addRangeHighlighter(lineStart + span.start, spanEnd, HighlighterLayer.CARET_ROW + 1, SPAN_TINT, HighlighterTargetArea.EXACT_RANGE)
        } else {
            markup.addLineHighlighter(line, HighlighterLayer.LAST, null)
        }
        highlighter.gutterIconRenderer = ThreadGutterIconRenderer(project, listOf(thread))
        store.setMarker(thread, highlighter)
    }

    fun removeSelectionBlock(project: Project, thread: CommentThread) {
        MarginalisStore.getInstance(project).removeSelectionBlock(thread)?.let { remove(project, it) }
    }

    private fun remove(project: Project, highlighter: RangeHighlighter) {
        if (highlighter.isValid) DocumentMarkupModel.forDocument(highlighter.document, project, false)?.removeHighlighter(highlighter)
    }

    private fun selectionEnd(document: Document, firstLine: Int, selection: String): Int {
        val lastLine = minOf(firstLine + selection.count { it == '\n' }, document.lineCount - 1)
        val lastLineStart = document.getLineStartOffset(lastLine)
        return minOf(lastLineStart + selection.substringAfterLast('\n').length, document.getLineEndOffset(lastLine))
    }

    private object SelectionGutterBar : LineMarkerRendererEx {
        private val COLOR = JBColor(Color(0xB0, 0x7C, 0xC0), Color(0x9A, 0x6A, 0xAE))

        override fun paint(editor: Editor, g: Graphics, r: Rectangle) {
            g.color = COLOR
            g.fillRect(r.x, r.y, JBUI.scale(2), r.height)
        }

        override fun getPosition() = LineMarkerRendererEx.Position.LEFT
    }

    fun refreshIcons(project: Project, file: String) {
        refreshFileGlyph(project, file)
        val store = MarginalisStore.getInstance(project)
        val markers = store.threads.all()
            .filter { it.file == file && it.status !is ThreadStatus.Resolved }
            .mapNotNull { thread -> store.markerOf(thread)?.takeIf { it.isValid }?.let { thread to it } }
        for (group in markers.groupBy { (_, m) -> m.document.getLineNumber(m.startOffset) }.values) {
            val threads = group.sortedBy { (t, _) -> t.createdAt }
            threads.forEachIndexed { i, (_, marker) ->
                marker.gutterIconRenderer =
                    if (i == 0) ThreadGutterIconRenderer(project, threads.map { it.first }) else null
            }
        }
    }

    /**
     * Display only — deliberately kept out of the thread→marker registry so
     * nothing reads a line off it and nothing orphans when line 1 changes.
     */
    private fun refreshFileGlyph(project: Project, file: String) {
        val store = MarginalisStore.getInstance(project)
        store.removeFileGlyph(file)?.let { old ->
            if (old.isValid) {
                DocumentMarkupModel.forDocument(old.document, project, false)?.removeHighlighter(old)
            }
        }
        val threads = store.threads.all()
            .filter { it.file == file && it.isFileLevel && it.status is ThreadStatus.Open }
        if (threads.isEmpty()) return
        val vFile = project.guessProjectDir()?.findFileByRelativePath(file) ?: return
        val document = FileDocumentManager.getInstance().getDocument(vFile) ?: return
        val glyph = DocumentMarkupModel.forDocument(document, project, true)
            .addLineHighlighter(0, HighlighterLayer.LAST, null)
        glyph.gutterIconRenderer = ThreadGutterIconRenderer(project, threads)
        store.setFileGlyph(file, glyph)
    }

    private fun lineText(document: Document, line: Int): String =
        document.getText(TextRange(document.getLineStartOffset(line), document.getLineEndOffset(line)))
}

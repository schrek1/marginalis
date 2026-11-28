package dev.marginalis.core

/**
 * Content only, no offsets, by design: positions are recomputed from the quote
 * on every attach, so a segment can't go stale the way numbers do.
 */
data class Segment(
    val exact: String,
    /** Up to [AnchorPolicy.SEGMENT_CONTEXT] chars before the selection on its line. */
    val prefix: String = "",
    /** Up to [AnchorPolicy.SEGMENT_CONTEXT] chars after the selection on its line. */
    val suffix: String = "",
    /**
     * The whole selection when it spans several lines, empty when it stays on one.
     * It informs the reader; anchoring uses [exact], the selection's part on its first line.
     */
    val selection: String = "",
) {
    companion object {
        /**
         * The segment a selection of `text` from `start` to `end` makes, or null when its
         * first-line part is blank. Segments are line-scoped (re-found via their first line),
         * so [exact] stops at that line's end and the rest travels in [selection].
         */
        fun capture(text: CharSequence, start: Int, end: Int): Segment? {
            val lineStart = text.lastIndexOf('\n', start - 1) + 1
            val lineEnd = text.indexOf('\n', start).let { if (it < 0) text.length else it }
            val exactEnd = minOf(end, lineEnd)
            val exact = text.substring(start, exactEnd)
            if (exact.isBlank()) return null
            // A selection of whole lines ends on the next line's start; that line isn't part of it.
            val selected = text.substring(start, end).removeSuffix("\n")
            return Segment(
                exact = exact,
                prefix = text.substring(maxOf(lineStart, start - AnchorPolicy.SEGMENT_CONTEXT), start),
                suffix = text.substring(exactEnd, minOf(lineEnd, exactEnd + AnchorPolicy.SEGMENT_CONTEXT)),
                selection = if ('\n' in selected) selected else "",
            )
        }
    }
}

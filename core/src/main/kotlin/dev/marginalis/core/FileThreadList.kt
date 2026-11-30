package dev.marginalis.core

/** Every thread of one file, from all walkthroughs and loose comments: file-level first, then by line, resolved last. */
object FileThreadList {

    private val readingOrder: Comparator<CommentThread> = compareBy(
        { it.status is ThreadStatus.Resolved },
        { it.line ?: -1 },
        { it.createdAt },
    )

    fun of(threads: List<CommentThread>, file: String): List<CommentThread> =
        threads.filter { it.file == file }.sortedWith(readingOrder)

    /**
     * The nearest open thread below the 0-based [caretLine]; none at the end, there is no wrap.
     *
     * @param lineOf where a thread shows in the editor the caret is in (a diff shows a file at other lines); `null`
     *   when that editor does not show the thread
     */
    fun next(
        threads: List<CommentThread>,
        file: String,
        caretLine: Int,
        lineOf: (CommentThread) -> Int? = CommentThread::line,
    ): CommentThread? = openOnLines(threads, file, lineOf).firstOrNull { (_, line) -> line > caretLine }?.first

    /** The nearest open thread above the 0-based [caretLine]; none at the top, there is no wrap. See [next] for [lineOf]. */
    fun previous(
        threads: List<CommentThread>,
        file: String,
        caretLine: Int,
        lineOf: (CommentThread) -> Int? = CommentThread::line,
    ): CommentThread? = openOnLines(threads, file, lineOf).lastOrNull { (_, line) -> line < caretLine }?.first

    // A file-level thread has no line to step to: the list reaches it.
    private fun openOnLines(threads: List<CommentThread>, file: String, lineOf: (CommentThread) -> Int?): List<Pair<CommentThread, Int>> =
        of(threads, file)
            .filter { it.status !is ThreadStatus.Resolved && it.line != null }
            .mapNotNull { thread -> lineOf(thread)?.let { line -> thread to line } }
            .sortedBy { (_, line) -> line }
}

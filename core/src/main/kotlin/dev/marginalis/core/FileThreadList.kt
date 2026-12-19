package dev.marginalis.core

/** Every thread of one file, from all walkthroughs and loose comments: file-level first, then by line, orphaned and then resolved last. */
object FileThreadList {

    private val readingOrder: Comparator<CommentThread> = compareBy(
        { groupOf(it.status) },
        { it.line ?: -1 },
        { it.createdAt },
    )

    private fun groupOf(status: ThreadStatus): Int = when (status) {
        ThreadStatus.Open -> 0
        ThreadStatus.Orphaned -> 1
        is ThreadStatus.Resolved -> 2
    }

    fun of(threads: List<CommentThread>, file: String): List<CommentThread> =
        threads.filter { it.file == file }.sortedWith(readingOrder)

    /**
     * The nearest thread below the 0-based [caretLine] that is open, or orphaned when [includeOrphans]; none at the end, there is no wrap.
     *
     * @param lineOf where a thread shows in the editor the caret is in (a diff shows a file at other lines); `null`
     *   when that editor does not show the thread
     */
    fun next(
        threads: List<CommentThread>,
        file: String,
        caretLine: Int,
        lineOf: (CommentThread) -> Int? = CommentThread::line,
        includeOrphans: Boolean = false,
    ): CommentThread? = onLines(threads, file, lineOf, includeOrphans).firstOrNull { (_, line) -> line > caretLine }?.first

    /** The nearest thread above the 0-based [caretLine]; none at the top, there is no wrap. See [next]. */
    fun previous(
        threads: List<CommentThread>,
        file: String,
        caretLine: Int,
        lineOf: (CommentThread) -> Int? = CommentThread::line,
        includeOrphans: Boolean = false,
    ): CommentThread? = onLines(threads, file, lineOf, includeOrphans).lastOrNull { (_, line) -> line < caretLine }?.first

    // A file-level thread has no line to step to: the list reaches it.
    private fun onLines(
        threads: List<CommentThread>,
        file: String,
        lineOf: (CommentThread) -> Int?,
        includeOrphans: Boolean,
    ): List<Pair<CommentThread, Int>> =
        of(threads, file)
            .filter { it.line != null && (it.status is ThreadStatus.Open || includeOrphans && it.status is ThreadStatus.Orphaned) }
            .mapNotNull { thread -> lineOf(thread)?.let { line -> thread to line } }
            .sortedBy { (_, line) -> line }
}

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

    /** The nearest open thread below the 0-based [caretLine]; none at the end, there is no wrap. */
    fun next(threads: List<CommentThread>, file: String, caretLine: Int): CommentThread? =
        openOnLines(threads, file).firstOrNull { (it.line ?: -1) > caretLine }

    /** The nearest open thread above the 0-based [caretLine]; none at the top, there is no wrap. */
    fun previous(threads: List<CommentThread>, file: String, caretLine: Int): CommentThread? =
        openOnLines(threads, file).lastOrNull { (it.line ?: -1) < caretLine }

    // A file-level thread has no line to step to: the list reaches it.
    private fun openOnLines(threads: List<CommentThread>, file: String): List<CommentThread> =
        of(threads, file).filter { it.status !is ThreadStatus.Resolved && it.line != null }
}

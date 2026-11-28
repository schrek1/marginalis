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
}

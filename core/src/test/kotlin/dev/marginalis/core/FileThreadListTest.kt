package dev.marginalis.core

import kotlin.test.Test
import kotlin.test.assertEquals

class FileThreadListTest {

    private val user = Author.User("Muhammad")

    @Test
    fun `lists one file's threads file-level first, then by line, resolved last`() {
        // GIVEN - two walkthroughs, a loose comment and a resolved step in one file, plus a thread elsewhere
        val reviewStep = CommentThread(file = "a.py", line = 9, anchorText = "x", order = 4, walkthroughId = "review")
        val resolvedStep = CommentThread(file = "a.py", line = 1, anchorText = "x", order = 1, walkthroughId = "review")
            .also { it.resolve(user) }
        val tourStep = CommentThread(file = "a.py", line = 3, anchorText = "x", order = 2, walkthroughId = "tour")
        val looseComment = CommentThread(file = "a.py", line = 5, anchorText = "x")
        val aboutTheFile = CommentThread(file = "a.py", line = null, anchorText = null)
        val elsewhere = CommentThread(file = "b.py", line = 0, anchorText = "x")

        // WHEN - the file's threads are listed
        val listed = FileThreadList.of(listOf(reviewStep, resolvedStep, tourStep, looseComment, aboutTheFile, elsewhere), "a.py")

        // THEN - only that file's threads, in reading order with the resolved one at the end
        assertEquals(listOf(aboutTheFile, tourStep, looseComment, reviewStep, resolvedStep), listed)
    }
}

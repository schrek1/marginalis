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

    @Test
    fun `steps from the caret to the nearest open thread on a line, without wrapping`() {
        // GIVEN - open threads on lines 3, 5 and 9, a resolved one on line 7, one about the whole file
        val onLine3 = CommentThread(file = "a.py", line = 3, anchorText = "x", order = 1, walkthroughId = "tour")
        val onLine5 = CommentThread(file = "a.py", line = 5, anchorText = "x")
        val resolvedOnLine7 = CommentThread(file = "a.py", line = 7, anchorText = "x").also { it.resolve(user) }
        val onLine9 = CommentThread(file = "a.py", line = 9, anchorText = "x", order = 2, walkthroughId = "review")
        val aboutTheFile = CommentThread(file = "a.py", line = null, anchorText = null)
        val threads = listOf(onLine9, resolvedOnLine7, onLine5, aboutTheFile, onLine3)

        // WHEN - stepping both ways from a caret on line 5, between threads, and past both ends
        val fromLine5 = FileThreadList.previous(threads, "a.py", 5) to FileThreadList.next(threads, "a.py", 5)
        val fromLine6 = FileThreadList.previous(threads, "a.py", 6) to FileThreadList.next(threads, "a.py", 6)
        val pastTheEnds = FileThreadList.previous(threads, "a.py", 3) to FileThreadList.next(threads, "a.py", 9)

        // THEN - the neighbours by line, skipping the resolved and the file-level thread, nothing past either end
        assertEquals(onLine3 to onLine9, fromLine5)
        assertEquals(onLine5 to onLine9, fromLine6)
        assertEquals(null to null, pastTheEnds)
    }
}

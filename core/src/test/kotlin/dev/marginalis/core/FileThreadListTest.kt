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

    @Test
    fun `steps by the lines a diff shows the threads at, skipping threads the diff does not show`() {
        // GIVEN - threads on file lines 3, 5 and 9; the diff shows them 10 lines lower and has no line for line 5
        val onLine3 = CommentThread(file = "a.py", line = 3, anchorText = "x")
        val onLine5 = CommentThread(file = "a.py", line = 5, anchorText = "x")
        val onLine9 = CommentThread(file = "a.py", line = 9, anchorText = "x")
        val threads = listOf(onLine3, onLine5, onLine9)
        val diffLineOf = { thread: CommentThread -> if (thread === onLine5) null else thread.line?.plus(10) }

        // WHEN - stepping both ways from a diff caret on line 14, which is file line 4
        val fromDiffLine14 = FileThreadList.previous(threads, "a.py", 14, diffLineOf) to
            FileThreadList.next(threads, "a.py", 14, diffLineOf)

        // THEN - the neighbours by diff line, the thread missing from the diff skipped
        assertEquals(onLine3 to onLine9, fromDiffLine14)
    }

    @Test
    fun `lists orphaned threads as their own group after the open ones, before the resolved`() {
        // GIVEN - an open thread low in the file, an orphaned one above it, a resolved one at the top
        val openLow = CommentThread(file = "a.py", line = 20, anchorText = "x")
        val orphanedHigh = CommentThread(file = "a.py", line = 2, anchorText = "x").also { it.markOrphaned() }
        val resolvedTop = CommentThread(file = "a.py", line = 0, anchorText = "x").also { it.resolve(user) }

        // WHEN - the file's threads are listed
        val listed = FileThreadList.of(listOf(resolvedTop, orphanedHigh, openLow), "a.py")

        // THEN - open first, then orphaned, then resolved, whatever their lines
        assertEquals(listOf(openLow, orphanedHigh, resolvedTop), listed)
    }

    @Test
    fun `steps over orphaned threads unless asked to include them`() {
        // GIVEN - open threads on lines 3 and 9, an orphaned one last seen on line 5
        val onLine3 = CommentThread(file = "a.py", line = 3, anchorText = "x")
        val orphanedOnLine5 = CommentThread(file = "a.py", line = 5, anchorText = "x").also { it.markOrphaned() }
        val onLine9 = CommentThread(file = "a.py", line = 9, anchorText = "x")
        val threads = listOf(onLine3, orphanedOnLine5, onLine9)

        // WHEN - stepping forward from line 3, skipping orphans and including them
        val skipping = FileThreadList.next(threads, "a.py", 3)
        val including = FileThreadList.next(threads, "a.py", 3, includeOrphans = true)

        // THEN - the orphan is skipped by default and reached when included
        assertEquals(onLine9, skipping)
        assertEquals(orphanedOnLine5, including)
    }
}

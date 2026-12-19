package dev.marginalis.plugin.ui.toolwindow

import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.util.ui.UIUtil
import dev.marginalis.plugin.testing.MarginToolWindow.Companion.NO
import dev.marginalis.plugin.testing.MarginToolWindow.Companion.YES
import dev.marginalis.plugin.testing.Relays
import dev.marginalis.plugin.ui.ThreadInlayManager
import dev.marginalis.plugin.ui.ThreadPanel
import dev.marginalis.plugin.ui.tab.MarginFile
import dev.marginalis.plugin.ui.tab.ProjectTabState

class ToolWindowActionsTest : ToolWindowTestCase() {

    fun testTheTitleBarOffersTheEverydayActionsInOrder() {
        assertEquals(
            listOf(
                "First Step", "Previous Occurrence", "Next Occurrence", "Last Step",
                "Filter", "Submit round",
            ),
            window.toolbar(),
        )
    }

    fun testTheWindowMenuOffersTheRarelyUsedActionsInGroupsWithTheSweepingOnesFencedOff() {
        assertEquals(
            listOf(
                "Comment on Project", "Walkthrough Layout", "Expand", "Collapse", "Select Opened Thread",
                "---",
                "Make every open thread live", "Stop agents",
                "---",
                "Resolve All", "Delete All",
            ),
            window.gearMenu(),
        )
    }

    fun testTheFilterNarrowsEverySectionAndSaysWhenNothingMatches() {
        sample()
        agent.addOnLine(3, "severity" to "blocker", "body" to "blocking")
        val answered = agent.addOnLine(6, "intent" to "question", "body" to "a question")
        agent.addOnLine(9, "intent" to "finding", "body" to "a finding")
        agent.addOnLine(12, "order" to 1, "intent" to "guidance", "body" to "a guided step")
        user.reply(answered, "My answer.")

        assertEquals(
            mapOf(
                "All" to true, "Blockers Only" to false, "Awaiting You" to false, "Awaiting Agent" to false,
                "Findings" to false, "Guidance" to false, "Questions" to false, "FYI" to false,
            ),
            window.filters(),
        )

        window.filterBy("Blockers Only")
        assertEquals(listOf("Open  1  ·  1 blocker", "src  1", "Sample.kt ✉1", "✉ L3  blocking"), window.rows())
        assertEquals(mapOf("Blockers Only" to true), window.filters().filterValues { it })

        window.filterBy("Awaiting Agent")
        assertEquals(listOf("Open  1", "src  1", "Sample.kt ✈1", "✈ L6  a question"), window.rows())

        window.filterBy("Awaiting You")
        assertEquals(listOf("Walkthrough  1", "✉ (1/1)  Sample.kt L12  a guided step", "Open  2  ·  1 blocker"), window.rows().take(3))
        assertEquals(listOf("✉ L3  blocking", "✉ L9  a finding"), window.rows().drop(5))

        window.filterBy("Guidance")
        assertEquals(listOf("Walkthrough  1", "✉ (1/1)  Sample.kt L12  a guided step"), window.rows())

        window.filterBy("Findings")
        assertEquals("✉ L9  a finding", window.rows().last())

        window.filterBy("Questions")
        assertEquals("✈ L6  a question", window.rows().last())

        window.filterBy("FYI")
        assertEquals(emptyList<String>(), window.rows())
        assertEquals("No FYIs", window.emptyText())
        window.rebuiltBy { agent.addOnLine(15, "intent" to "fyi", "body" to "for your information") }
        assertEquals("✉ L15  for your information", window.rows().last())
        assertEquals(4, window.rows().size)

        window.filterBy("All")
        assertEquals("Open  4  ·  1 blocker", window.rows()[2])
    }

    fun testEachFilterHasItsOwnEmptyMessage() {
        val empty = mapOf(
            "All" to "No margin threads yet", "Blockers Only" to "No blockers", "Awaiting You" to "Nothing awaiting you",
            "Awaiting Agent" to "Nothing awaiting the agent", "Findings" to "No findings", "Guidance" to "No guidance",
            "Questions" to "No questions", "FYI" to "No FYIs",
        )

        empty.forEach { (filter, message) ->
            window.filterBy(filter)
            assertEquals(message, window.emptyText())
        }
    }

    fun testUnselectingTheActiveFilterKeepsIt() {
        window.filterBy("Blockers Only")

        window.unselectFilter("Blockers Only")

        assertEquals(mapOf("Blockers Only" to true), window.filters().filterValues { it })
    }

    fun testAFilterStaysOnWhileThreadsArrive() {
        sample()
        window.filterBy("Blockers Only")

        window.rebuiltBy { agent.addOnLine(3, "body" to "ordinary") }
        window.rebuiltBy { agent.addOnLine(6, "severity" to "blocker", "body" to "blocking") }

        assertEquals(listOf("Open  1  ·  1 blocker", "src  1", "Sample.kt ✉1", "✉ L6  blocking"), window.rows())
    }

    fun testResolveAllAsksFirstWarnsAboutBlockersAndResolvesForTheAgentToSee() {
        sample()
        val ordinary = agent.addOnLine(3, "body" to "ordinary")
        val blocker = agent.addOnLine(6, "severity" to "blocker", "body" to "blocking")
        val done = agent.addOnLine(9, "body" to "done")
        agent.post("comment_resolve", "thread_id" to done)

        val declined = window.press("Resolve All", answer = NO)
        assertEquals(
            "Resolve all 2 open thread(s)? 1 of them are blockers — resolve only if their outcomes genuinely landed. " +
                "Their gutter markers will be removed; the threads remain in the Resolved log.",
            declined,
        )
        assertEquals("open", status(ordinary))

        window.rebuiltBy { window.press("Resolve All", answer = YES) }

        assertEquals("resolved", status(ordinary))
        assertEquals("resolved", status(blocker))
        assertEquals(listOf("Resolved  3"), window.rows())
        assertFalse(window.isEnabled("Resolve All"))
    }

    fun testResolveAllWithoutBlockersAsksPlainly() {
        sample()
        agent.addOnLine(3, "body" to "ordinary")
        agent.add("body" to "project wide")

        val asked = window.press("Resolve All", answer = YES)

        assertEquals("Resolve all 2 open thread(s)? Their gutter markers will be removed; the threads remain in the Resolved log.", asked)
        assertEquals(listOf("resolved", "resolved"), agent.threads().map { it.string("status") })
    }

    fun testResolveAllCountsOrphansAsOpen() {
        sample()
        agent.addOnLine(20, "body" to "lost")
        eraseLine(20)
        agent.threads()

        assertTrue(window.isEnabled("Resolve All"))
        window.press("Resolve All", answer = YES)

        assertEquals("resolved", agent.threads().single().string("status"))
    }

    fun testDeleteAllAsksFirstAndEmptiesTheMarginForTheAgentToo() {
        sample()
        assertFalse(window.isEnabled("Delete All"))
        val kept = agent.addOnLine(3, "severity" to "blocker", "body" to "blocking")
        val done = agent.addOnLine(6, "body" to "done")
        agent.post("comment_resolve", "thread_id" to done)
        assertTrue(window.isEnabled("Delete All"))

        val declined = window.press("Delete All", answer = NO)
        assertEquals(
            "Delete all 2 margin thread(s), including the resolved log? 1 open blocker(s) are among them. This cannot be undone.",
            declined,
        )
        assertEquals("open", status(kept))

        window.rebuiltBy { window.press("Delete All", answer = YES) }

        assertEquals(emptyList<String>(), agent.ids())
        assertEquals(emptyList<String>(), window.rows())
        assertFalse(window.isEnabled("Delete All"))
    }

    fun testDeleteAllWarnsThatDeletedRelayedThreadsCanComeBack() {
        sample()
        val relayed = agent.add("file" to SAMPLE, "line" to 5, "anchor_text" to lineText(5), "body" to "From Mona.", "relayed" to Relays.reviewComment(101))
        agent.addOnLine(8, "body" to "ours")
        window.rebuiltBy { window.chooseFromContextMenu("From Mona.", "Delete…", answer = YES) }
        assertNull(status(relayed))

        val asked = window.rebuiltBy { window.press("Delete All", answer = YES) }

        assertEquals(
            "Delete all 1 margin thread(s), including the resolved log? This cannot be undone. " +
                "Relayed threads you deleted from the margin can then come back the next time an agent relays their PR.",
            asked,
        )
        val again = window.rebuiltBy {
            agent.post("comment_add", "file" to SAMPLE, "line" to 5, "anchor_text" to lineText(5), "body" to "From Mona.", "relayed" to Relays.reviewComment(101))
        }
        assertEquals(again.body, 200, again.status)
        assertEquals(listOf("✉ L5  From Mona."), window.rows().filter { it.contains("Mona") })
    }

    fun testCommentOnProjectOpensADraftInTheMarginTab() {
        sample()
        user.openFile(SAMPLE)

        window.press("Comment on Project")

        assertEquals(MarginFile.of(project), FileEditorManager.getInstance(project).selectedEditor?.file)
        assertNotNull(ProjectTabState.getInstance(project).draft)
        assertEquals(emptyList<String>(), agent.ids())
    }

    fun testAThreadsContextMenuNavigatesResolvesAndReopens() {
        sample()
        val id = agent.addOnLine(14, "body" to "Look here")

        assertEquals(listOf("Navigate", "Mark as Read", "Minimize", "Resolve", "Delete…"), window.contextMenu("Look here"))
        window.chooseFromContextMenu("Look here", "Navigate")
        assertEquals("Sample.kt", openFile())
        assertEquals(14, caretLine())

        window.rebuiltBy { window.chooseFromContextMenu("Look here", "Resolve") }
        assertEquals("resolved", status(id))
        window.toggleFolding("Resolved")
        window.toggleFolding("src", under = "Resolved")
        window.toggleFolding("Sample.kt", under = "Resolved")

        assertEquals(listOf("Navigate", "Mark as Read", "Minimize", "Reopen", "Delete…"), window.contextMenu("Look here"))
        window.rebuiltBy { window.chooseFromContextMenu("Look here", "Reopen") }
        assertEquals("open", status(id))
        assertEquals("Open  1", window.rows().first())
    }

    fun testAReadThreadIsMarkedUnreadFromItsContextMenuAndReadAgain() {
        // GIVEN - the user has read an fyi, so it waits on nobody
        sample()
        val id = agent.addOnLine(14, "intent" to "fyi", "body" to "Look here")
        user.read(id)
        assertEquals(listOf("Navigate", "Mark as Unread", "Minimize", "Resolve", "Delete…"), window.contextMenu("Look here"))

        // WHEN - the user marks it unread
        window.rebuiltBy { window.chooseFromContextMenu("Look here", "Mark as Unread") }

        // THEN - it is new and the user's move again, as when it arrived, and the entry now reads Mark as Read
        assertEquals(1, user.thread(id).unreadByUserCount())
        assertEquals("✉ L14  Look here", window.rows().last())
        assertEquals(listOf("Navigate", "Mark as Read", "Minimize", "Resolve", "Delete…"), window.contextMenu("Look here"))

        window.rebuiltBy { window.chooseFromContextMenu("Look here", "Mark as Read") }
        assertEquals(0, user.thread(id).unreadByUserCount())
    }

    fun testAThreadOfOnlyYourOwnWordsOffersNoReadMark() {
        sample()
        user.comment(SAMPLE, 14, "Note to self")

        assertEquals(listOf("Navigate", "Minimize", "Resolve", "Delete…"), window.contextMenu("Note to self"))
    }

    fun testWithSeveralThreadsSelectedTheReadMarkActsOnAllOfThem() {
        // GIVEN - two read threads selected together
        sample()
        val first = agent.addOnLine(3, "body" to "first")
        val second = agent.addOnLine(6, "body" to "second")
        user.read(first)
        user.read(second)
        window.select("first")
        window.selectAlso("second")

        // WHEN - the user marks the selection unread
        val offered = window.contextMenu("second")
        window.rebuiltBy { window.chooseFromContextMenu("second", "Mark as Unread") }

        // THEN - the menu spoke for both, and both are unread
        assertEquals(listOf("Mark as Unread", "Minimize", "Resolve 2 Open Thread(s)…", "Delete 2 Thread(s)…"), offered)
        assertEquals(listOf(1, 1), listOf(first, second).map { user.thread(it).unreadByUserCount() })
    }

    fun testWhenAnySelectedThreadIsUnreadTheEntryMarksThemAllRead() {
        // GIVEN - one read and one unread thread selected together
        sample()
        val read = agent.addOnLine(3, "body" to "first")
        val unread = agent.addOnLine(6, "body" to "second")
        user.read(read)
        window.select("first")
        window.selectAlso("second")

        // WHEN - the user marks the selection read
        window.rebuiltBy { window.chooseFromContextMenu("first", "Mark as Read") }

        // THEN - nothing in either is new any more
        assertEquals(listOf(0, 0), listOf(read, unread).map { user.thread(it).unreadByUserCount() })
    }

    fun testMinimizingANonContiguousSelectionClosesExactlyItsPanelsInEveryEditor() {
        // GIVEN - three thread panels open, the first and third selected around the second, the third also in a split
        sample()
        val first = agent.addOnLine(3, "body" to "first")
        val second = agent.addOnLine(6, "body" to "second")
        val third = agent.addOnLine(9, "body" to "third")
        user.open(first)
        val editor = user.editor()
        listOf(second, third).forEach { ThreadInlayManager.open(project, editor, user.thread(it)) }
        val other = EditorFactory.getInstance().createEditor(editor.document, project)
        try {
            ThreadInlayManager.open(project, other, user.thread(third))
            window.select("first")
            window.selectAlso("third")

            // WHEN - the user minimizes the selection from the tree
            window.chooseFromContextMenu("third", "Minimize")

            // THEN - only the skipped second panel stays, and the split lost its panel too
            assertEquals(listOf(second), ThreadInlayManager.openThreadIds(editor))
            assertEquals(emptyList<String>(), ThreadInlayManager.openThreadIds(other))
        } finally {
            ThreadInlayManager.disposeAll()
            EditorFactory.getInstance().releaseEditor(other)
        }
    }

    fun testMinimizingASelectionAcrossTwoFilesClosesThePanelsInBoth() {
        // GIVEN - an open panel in each of two files is selected, a second panel in the first file is not
        val alpha = sample("Alpha.kt")
        val beta = sample("Beta.kt")
        val inAlpha = agent.addOnLine(3, "body" to "alpha note", file = alpha)
        val kept = agent.addOnLine(9, "body" to "kept note", file = alpha)
        val inBeta = agent.addOnLine(3, "body" to "beta note", file = beta)
        val editors = EditorFactory.getInstance()
        val alphaEditor = editors.createEditor(documentOf(alpha), project)
        val betaEditor = editors.createEditor(documentOf(beta), project)
        try {
            listOf(inAlpha, kept).forEach { ThreadInlayManager.open(project, alphaEditor, user.thread(it)) }
            ThreadInlayManager.open(project, betaEditor, user.thread(inBeta))
            window.select("alpha note")
            window.selectAlso("beta note")

            // WHEN - the user minimizes the selection from the tree
            window.chooseFromContextMenu("beta note", "Minimize")

            // THEN - both files lost the selected panel, the unselected one stays
            assertEquals(listOf(kept), ThreadInlayManager.openThreadIds(alphaEditor))
            assertEquals(emptyList<String>(), ThreadInlayManager.openThreadIds(betaEditor))
        } finally {
            ThreadInlayManager.disposeAll()
            listOf(alphaEditor, betaEditor).forEach(editors::releaseEditor)
        }
    }

    private fun documentOf(path: String) =
        FileDocumentManager.getInstance().getDocument(myFixture.findFileInTempDir(path))!!

    fun testMinimizeIsOfferedWhenNoSelectedThreadIsOpen() {
        // GIVEN - only the third thread's panel is open, the first two are selected
        sample()
        agent.addOnLine(3, "body" to "first")
        agent.addOnLine(6, "body" to "second")
        user.open(agent.addOnLine(9, "body" to "third"))
        window.select("first")
        window.selectAlso("second")

        // WHEN - the user opens the selection's menu
        val enabled = window.isContextMenuItemEnabled("second", "Minimize")

        // THEN - Minimize can be chosen anyway
        assertTrue(enabled)
        ThreadInlayManager.disposeAll()
    }

    fun testMinimizingASelectionSkipsPanelsThatAreAlreadyClosed() {
        // GIVEN - the first panel is open, the second already closed, both selected; the third is open but not selected
        sample()
        val first = agent.addOnLine(3, "body" to "first")
        agent.addOnLine(6, "body" to "second")
        val third = agent.addOnLine(9, "body" to "third")
        user.open(first)
        val editor = user.editor()
        ThreadInlayManager.open(project, editor, user.thread(third))
        window.select("first")
        window.selectAlso("second")

        // WHEN - the user minimizes the selection
        window.chooseFromContextMenu("second", "Minimize")

        // THEN - the open selected panel closed, the unselected one stays
        assertEquals(listOf(third), ThreadInlayManager.openThreadIds(editor))
        ThreadInlayManager.disposeAll()
    }

    fun testRightClickingOutsideTheSelectionActsOnTheClickedThreadOnly() {
        sample()
        agent.addOnLine(3, "body" to "first")
        agent.addOnLine(6, "body" to "second")
        agent.addOnLine(9, "body" to "third")
        window.select("first")
        window.selectAlso("second")

        assertEquals(listOf("Navigate", "Mark as Read", "Minimize", "Resolve", "Delete…"), window.contextMenu("third"))
    }

    fun testRightClickingAFileRowInsideASelectionActsOnEveryThreadInTheSelection() {
        // GIVEN - the file row and both its threads are selected
        sample()
        agent.addOnLine(3, "body" to "first")
        agent.addOnLine(6, "body" to "second")
        window.select("Sample.kt")
        window.selectAlso("first")
        window.selectAlso("second")

        // WHEN - the user right-clicks the file row
        val offered = window.contextMenu("Sample.kt")

        // THEN - the menu speaks for the two threads once each, not for the file alone
        assertEquals(listOf("Mark as Read", "Minimize", "Resolve 2 Open Thread(s)…", "Delete 2 Thread(s)…"), offered)
    }

    fun testRightClickingTheEmptyPartOfASelectedRowOpensTheSelectionsMenu() {
        // GIVEN - the file row and both its threads are selected
        sample()
        agent.addOnLine(3, "body" to "first")
        agent.addOnLine(6, "body" to "second")
        window.select("Sample.kt")
        window.selectAlso("first")
        window.selectAlso("second")

        // WHEN - the user right-clicks a thread's row beyond its text
        val offered = window.contextMenuRightOfText("first")

        // THEN - the selection's menu opens as on the text itself
        assertEquals(listOf("Mark as Read", "Minimize", "Resolve 2 Open Thread(s)…", "Delete 2 Thread(s)…"), offered)
    }

    fun testMinimizingFromAFolderRowInsideASelectionClosesThePanelsOfTheWholeSelection() {
        // GIVEN - the src folder and a thread outside it are selected, each with an open panel; a third panel is not selected
        sample()
        sample("docs/Notes.kt")
        val inSrc = agent.addOnLine(3, "body" to "src note")
        val inDocs = agent.addOnLine(3, "body" to "docs note", file = "docs/Notes.kt")
        val unselected = agent.addOnLine(6, "body" to "kept note", file = "docs/Notes.kt")
        val editors = EditorFactory.getInstance()
        val srcEditor = editors.createEditor(documentOf(SAMPLE), project)
        val docsEditor = editors.createEditor(documentOf("docs/Notes.kt"), project)
        try {
            ThreadInlayManager.open(project, srcEditor, user.thread(inSrc))
            listOf(inDocs, unselected).forEach { ThreadInlayManager.open(project, docsEditor, user.thread(it)) }
            window.select("src  1")
            window.selectAlso("docs note")

            // WHEN - the user minimizes from the folder row
            window.chooseFromContextMenu("src  1", "Minimize")

            // THEN - the folder's panel and the selected docs panel closed, the unselected one stays
            assertEquals(emptyList<String>(), ThreadInlayManager.openThreadIds(srcEditor))
            assertEquals(listOf(unselected), ThreadInlayManager.openThreadIds(docsEditor))
        } finally {
            ThreadInlayManager.disposeAll()
            listOf(srcEditor, docsEditor).forEach(editors::releaseEditor)
        }
    }

    fun testRightClickingAWalkthroughHeaderInsideASelectionStillOffersResolveWalkthrough() {
        sample()
        agent.addOnLine(3, "order" to 1, "walkthrough" to "tour", "body" to "Step one")
        agent.addOnLine(6, "order" to 2, "walkthrough" to "tour", "body" to "Step two")
        window.select("Step one")
        window.selectAlso("Step two")
        window.selectAlso("tour  2")

        assertEquals(listOf("Minimize", "Resolve Walkthrough"), window.contextMenu("tour  2"))
    }

    fun testAMixedSelectionCountsOnlyOpenThreadsToResolveButAllToDelete() {
        sample()
        agent.addOnLine(3, "body" to "first")
        agent.post("comment_resolve", "thread_id" to agent.addOnLine(6, "body" to "done"))
        window.toggleFolding("Resolved")
        window.toggleFolding("src", under = "Resolved")
        window.toggleFolding("Sample.kt", under = "Resolved")
        window.select("first")
        window.selectAlso("done")

        assertEquals(listOf("Mark as Read", "Minimize", "Resolve 1 Open Thread(s)…", "Delete 2 Thread(s)…"), window.contextMenu("done"))
    }

    fun testASelectionOfOnlyYourOwnThreadsOffersNoReadMark() {
        sample()
        user.comment(SAMPLE, 3, "Note to self")
        user.comment(SAMPLE, 6, "Another note")
        window.select("Note to self")
        window.selectAlso("Another note")

        assertEquals(listOf("Minimize", "Resolve 2 Open Thread(s)…", "Delete 2 Thread(s)…"), window.contextMenu("Another note"))
    }

    fun testDeletingFromAThreadsContextMenuAsksFirst() {
        sample()
        val id = agent.addOnLine(14, "severity" to "blocker", "body" to "Look here")

        val declined = window.chooseFromContextMenu("Look here", "Delete…", answer = NO)
        assertEquals(
            "Delete 1 thread(s)? 1 open blocker(s) are among them. Unlike resolving, deletion keeps no record. This cannot be undone.",
            declined,
        )
        assertEquals("open", status(id))

        window.rebuiltBy { window.chooseFromContextMenu("Look here", "Delete…", answer = YES) }
        assertNull(status(id))
        assertEquals(emptyList<String>(), window.rows())
    }

    fun testDeletingARelayedThreadFromTheTreeWarnsItWillNotComeBack() {
        sample()
        agent.add("file" to SAMPLE, "line" to 5, "anchor_text" to lineText(5), "body" to "From Mona.", "relayed" to Relays.reviewComment(101))

        val asked = window.chooseFromContextMenu("From Mona.", "Delete…", answer = YES)

        assertTrue(asked, asked.endsWith("This cannot be undone. This removes it from the margin only (GitHub is untouched), and relaying the PR again won't bring it back."))
        val again = agent.post("comment_add", "file" to SAMPLE, "line" to 5, "anchor_text" to lineText(5), "body" to "From Mona.", "relayed" to Relays.reviewComment(101))
        assertEquals("deleted_relay", again["reason"]!!.asString)
    }

    fun testAFilesContextMenuCommentsOnTheFileAndActsOnAllItsThreads() {
        sample()
        val first = agent.addOnLine(3, "severity" to "blocker", "body" to "first")
        val second = agent.addOnLine(6, "body" to "second")
        val done = agent.addOnLine(9, "body" to "done")
        agent.post("comment_resolve", "thread_id" to done)

        assertEquals(listOf("Comment on File", "Mark as Read", "Minimize", "Resolve 2 Open Thread(s)…", "Delete 2 Thread(s)…"), window.contextMenu("Sample.kt"))

        window.chooseFromContextMenu("Sample.kt", "Comment on File")
        assertEquals("Sample.kt", openFile())
        val draft = UIUtil.findComponentsOfType(user.editor().contentComponent, ThreadPanel::class.java)
        assertEquals(1, draft.size)

        val declined = window.chooseFromContextMenu("Sample.kt", "Resolve 2 Open Thread(s)…", answer = NO)
        assertEquals("Resolve 2 open thread(s)? 1 of them are blockers — resolve only if their outcomes genuinely landed.", declined)
        assertEquals("open", status(first))

        window.rebuiltBy { window.chooseFromContextMenu("Sample.kt", "Resolve 2 Open Thread(s)…", answer = YES) }
        assertEquals("resolved", status(first))
        assertEquals("resolved", status(second))
        assertEquals(listOf("Resolved  3"), window.rows())
    }

    fun testResolvingAFilesThreadsWithoutBlockersAsksPlainly() {
        sample()
        agent.addOnLine(3, "body" to "first")
        agent.add("file" to SAMPLE, "body" to "whole file")

        val asked = window.chooseFromContextMenu("Sample.kt", "Resolve 2 Open Thread(s)…", answer = YES)

        assertEquals("Resolve 2 open thread(s)?", asked)
        assertEquals(listOf("resolved", "resolved"), agent.threads().map { it.string("status") })
    }

    fun testAFoldersContextMenuActsOnEveryThreadBeneathItButCannotComment() {
        sample()
        sample("src/deeper/Other.kt")
        agent.addOnLine(3, "body" to "first")
        agent.addOnLine(6, "body" to "second", file = "src/deeper/Other.kt")

        assertEquals(listOf("Mark as Read", "Minimize", "Resolve 2 Open Thread(s)…", "Delete 2 Thread(s)…"), window.contextMenu("src  2"))
        assertEquals(listOf("Mark as Read", "Minimize", "Resolve 1 Open Thread(s)…", "Delete 1 Thread(s)…"), window.contextMenu("deeper"))

        val asked = window.chooseFromContextMenu("src  2", "Delete 2 Thread(s)…", answer = YES)

        assertEquals("Delete 2 thread(s)? Unlike resolving, deletion keeps no record. This cannot be undone.", asked)
        assertEquals(emptyList<String>(), agent.ids())
    }

    fun testAFoldersContextMenuMinimizesEveryOpenPanelBeneathIt() {
        // GIVEN - open panels in two files under src, and one in a file outside it
        sample()
        sample("src/deeper/Other.kt")
        sample("docs/Notes.kt")
        val inSample = agent.addOnLine(3, "body" to "sample note")
        val inOther = agent.addOnLine(3, "body" to "other note", file = "src/deeper/Other.kt")
        val outside = agent.addOnLine(3, "body" to "outside note", file = "docs/Notes.kt")
        val editors = EditorFactory.getInstance()
        val opened = listOf(SAMPLE to inSample, "src/deeper/Other.kt" to inOther, "docs/Notes.kt" to outside)
            .map { (file, thread) -> editors.createEditor(documentOf(file), project).also { ThreadInlayManager.open(project, it, user.thread(thread)) } }
        try {
            // WHEN - the user minimizes from the src folder's row
            window.chooseFromContextMenu("src  2", "Minimize")

            // THEN - both panels under src are closed, the one outside it stays
            assertEquals(listOf(emptyList(), emptyList(), listOf(outside)), opened.map(ThreadInlayManager::openThreadIds))
        } finally {
            ThreadInlayManager.disposeAll()
            opened.forEach(editors::releaseEditor)
        }
    }

    fun testAResolvedFilesContextMenuOffersOnlyCommentingAndDeleting() {
        sample()
        val done = agent.addOnLine(9, "body" to "done")
        agent.post("comment_resolve", "thread_id" to done)
        window.toggleFolding("Resolved")
        window.toggleFolding("src", under = "Resolved")

        assertEquals(listOf("Comment on File", "Mark as Read", "Minimize", "Delete 1 Thread(s)…"), window.contextMenu("Sample.kt"))
    }

    fun testSectionAndProjectRowsOfferMinimize() {
        sample()
        agent.add("body" to "project wide")

        assertEquals(listOf("Minimize"), window.contextMenu("Open"))
        assertEquals(listOf("Minimize"), window.contextMenu("Project  1"))
        assertEquals(listOf("Navigate", "Mark as Read", "Minimize", "Resolve", "Delete…"), window.contextMenu("project wide"))
    }

    fun testTheTitleBarShowsWhoListensAndSubmitsTheRound() {
        sample()
        val id = agent.addOnLine(5, "body" to "Which one?")
        assertEquals(emptyList<String>(), window.presence())
        assertFalse(window.isEnabled("Submit round"))
        assertFalse(window.isEnabled("Stop agents"))

        val waiting = agent.startWait()
        assertEquals(1, window.presence().size)
        assertTrue(window.presence().single(), window.presence().single().contains("Claude"))
        assertTrue(window.isEnabled("Submit round"))
        assertTrue(window.isEnabled("Stop agents"))
        assertEquals(listOf("Stop Claude", null, "Stop all agents"), window.group("Stop agents").map { it.templatePresentation.text })

        user.reply(id, "This one.")
        window.press("Submit round")
        val wake = agent.await(waiting)

        assertEquals("hand_back", wake["reason"]!!.asString)
        assertEquals(listOf(id), wake.json.getAsJsonArray("awaiting").map { it.asJsonObject.id })
        assertFalse(window.isEnabled("Submit round"))
    }
}

package dev.marginalis.plugin.ui.diff

import com.intellij.diff.tools.util.DiffDataKeys
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.util.TextRange
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.TestActionEvent
import com.intellij.ui.EditorTextField
import com.intellij.util.ui.UIUtil
import dev.marginalis.plugin.testing.ReviewDiff
import dev.marginalis.plugin.testing.ReviewDiffs
import dev.marginalis.plugin.transport.HttpContractTestCase
import dev.marginalis.plugin.ui.ThreadPanel
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe

class CommentingInAReviewDiffTest : HttpContractTestCase() {

    private val diffs by lazy { ReviewDiffs(project, testRootDisposable) }

    private fun text(lines: List<String>) = lines.joinToString("\n") + "\n"

    private val base get() = text((1..60).map(::lineText))

    /** Line 5 removed, three lines added above line 10: line N of the working copy is row N+2 from line 10 on. */
    private val mergeRequest get() = text(
        (1..60).flatMap { line ->
            when (line) {
                5 -> emptyList()
                10 -> listOf("// added 1", "// added 2", "// added 3", lineText(line))
                else -> listOf(lineText(line))
            }
        },
    )

    fun testCommentingOnTheChangedSideOpensADraftInTheDiffAndAnchorsItInTheWorkingCopy() {
        sample()
        val diff = diffs.sideBySide(SAMPLE, base, mergeRequest)

        comment(diff, diff.editor, row = 22)
        val panel = panels(diff.editor).single()
        user.type(panel, "What does this do?")
        user.submit(panel)

        diff.panelRows() shouldBe listOf(22)
        val thread = agent.threads().single()
        thread.string("file") shouldBe SAMPLE
        thread["line"].asInt shouldBe 20
        thread.string("anchor_text") shouldBe lineText(20)
        user.gutterIcon(SAMPLE, 20)?.tooltipText.orEmpty().contains("What does this do?") shouldBe true
    }

    fun testASelectionInTheDiffBecomesTheThreadsSubject() {
        sample()
        val diff = diffs.sideBySide(SAMPLE, base, mergeRequest)

        comment(diff, diff.editor, row = 22, selecting = "line20")
        val panel = panels(diff.editor).single()
        user.type(panel, "Naming?")
        user.submit(panel)

        agent.threads().single().getAsJsonObject("segment").string("exact") shouldBe "line20"
    }

    fun testALineTheWorkingCopyDoesNotHaveStartsNoThread() {
        sample()
        val diff = diffs.sideBySide(SAMPLE, base, mergeRequest)

        comment(diff, diff.editor, row = 10)

        panels(diff.editor).shouldBeEmpty()
        agent.ids().shouldBeEmpty()
    }

    fun testCommentingOnARemovedLineQuotesItInADraftWhereTheChangedSideRemovedIt() {
        sample()
        val diff = diffs.sideBySide(SAMPLE, base, mergeRequest)

        comment(diff, diff.baseEditor, row = 5)

        diff.basePanels().shouldBeEmpty()
        diff.panelRows() shouldBe listOf(5)
        composerText(panels(diff.editor).single()) shouldBe "```\n${lineText(5)}\n```\n\n"
    }

    fun testCommentingInAUnifiedDiffOpensTheDraftUnderTheRowItAnchorsTo() {
        sample()
        val diff = diffs.unified(SAMPLE, base, mergeRequest)
        val row = (1..diff.editor.document.lineCount).first { diff.textOfRow(it) == lineText(20) }

        comment(diff, diff.editor, row)
        val panel = panels(diff.editor).single()
        user.type(panel, "Why?")
        user.submit(panel)

        diff.panelRows() shouldBe listOf(row)
        agent.threads().single()["line"].asInt shouldBe 20
    }

    fun testCommentingIsInTheDiffEditorsContextMenu() {
        val menu = ActionManager.getInstance().getAction("Diff.EditorPopupMenu") as DefaultActionGroup

        menu.childActionsOrStubs.toList() shouldContain ActionManager.getInstance().getAction("marginalis.addComment")
    }

    private fun comment(diff: ReviewDiff, on: EditorEx, row: Int, selecting: String? = null) {
        diff.putCaretOnRow(row, on)
        selecting?.let { selected ->
            val start = on.document.getLineStartOffset(row - 1) + rowText(on, row).indexOf(selected)
            on.selectionModel.setSelection(start, start + selected.length)
        }
        val action = ActionManager.getInstance().getAction("marginalis.addComment")
        val context = SimpleDataContext.builder()
            .add(CommonDataKeys.PROJECT, project)
            .add(CommonDataKeys.EDITOR, on)
            .add(DiffDataKeys.DIFF_VIEWER, diff.viewer)
            .build()
        val event = TestActionEvent.createTestEvent(action, context)
        action.update(event)
        event.presentation.isEnabledAndVisible shouldBe true
        action.actionPerformed(event)
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
    }

    private fun rowText(on: EditorEx, row: Int): String =
        on.document.getText(TextRange(on.document.getLineStartOffset(row - 1), on.document.getLineEndOffset(row - 1)))

    private fun panels(on: EditorEx): List<ThreadPanel> {
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        return UIUtil.findComponentsOfType(on.contentComponent, ThreadPanel::class.java)
    }

    private fun composerText(panel: ThreadPanel): String = (panel.composer as EditorTextField).text
}

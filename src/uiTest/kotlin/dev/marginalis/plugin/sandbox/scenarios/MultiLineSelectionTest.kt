package dev.marginalis.plugin.sandbox.scenarios

import com.google.gson.JsonObject
import dev.marginalis.plugin.sandbox.Agent
import dev.marginalis.plugin.sandbox.SandboxScenario
import dev.marginalis.plugin.sandbox.SandboxUi
import dev.marginalis.plugin.sandbox.readUntil
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * A thread started from a selection over several lines (MARG-282): the agent's `comment_list` carries the whole
 * selected block as `segment.selection`, the anchor stays on the first line, and the margin marks every line of
 * the block with a bar in the gutter.
 */
@Tag("core")
class MultiLineSelectionTest : SandboxScenario("multi_line_selection") {

    @BeforeAll
    fun showToolWindow() = SandboxUi.showToolWindow()

    @Test
    fun userCommentsOnABlock() = case("user_comments_on_a_block") {
        SandboxUi.openInEditor(REVIEW_TARGET)
        selectBlock()

        SandboxUi.runEditorAction(REVIEW_TARGET, ADD_COMMENT)
        val draft = SandboxUi.openDraftId()
        SandboxUi.userSubmitsDraft(draft, "Is total() worth a function?")
        val thread = readUntil("the agent lists the new thread", read = { listed(draft) }) { it != null }
            ?: error("the agent's comment_list has no thread $draft")
        val segment = thread.getAsJsonObject("segment")

        check("the thread anchors to the block's first line", thread.get("line")?.asInt == 5, thread)
        check("exact is the block's part on that line", segment?.get("exact")?.asString == FIRST_LINE, thread)
        check("the agent gets the whole selected block", segment?.get("selection")?.asString == BLOCK, thread)
        check("the margin marks every line of the block with a gutter bar", markedLines(draft) == "4-5:bar", markedLines(draft))
    }

    /** From the start of `def total` to the end of `return sum(values)`, as a reviewer drags it. */
    private fun selectBlock() {
        SandboxUi.js(
            SandboxUi.EDITORS + """
            var editor = textEditorOf('$REVIEW_TARGET');
            var document = editor.getDocument();
            var start = read(function () { return document.getLineStartOffset(4); });
            var end = read(function () { return document.getLineEndOffset(5); });
            asUser(function () {
                editor.getCaretModel().moveToOffset(end);
                editor.getSelectionModel().setSelection(start, end);
            });
            String(true)
            """,
        )
    }

    /** The 0-based lines the thread's marker covers, and whether it paints a gutter bar: `first-last:bar|none`. */
    private fun markedLines(threadId: String): String =
        SandboxUi.js(
            """
            var marker = store.markerOf(store.getThreads().byId('$threadId'));
            var document = marker.getDocument();
            (read(function () { return document.getLineNumber(marker.getStartOffset()); }) | 0) + '-' +
                (read(function () { return document.getLineNumber(marker.getEndOffset()); }) | 0) + ':' +
                (marker.getLineMarkerRenderer() != null ? 'bar' : 'none')
            """,
        )

    private fun listed(threadId: String): JsonObject? =
        Agent.apiGet("comment_list", mapOf("file" to REVIEW_TARGET)).getAsJsonArray("threads")
            .map { it.asJsonObject }
            .firstOrNull { it.get("thread_id").asString == threadId }

    private companion object {
        const val REVIEW_TARGET = "src/review_target.py"
        const val ADD_COMMENT = "marginalis.addComment"
        const val FIRST_LINE = "def total(values: list[int]) -> int:"
        const val BLOCK = "$FIRST_LINE\n    return sum(values)"
    }
}

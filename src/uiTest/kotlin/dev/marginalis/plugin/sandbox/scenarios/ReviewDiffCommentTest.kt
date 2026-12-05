package dev.marginalis.plugin.sandbox.scenarios

import com.google.gson.JsonObject
import dev.marginalis.plugin.sandbox.Agent
import dev.marginalis.plugin.sandbox.Sandbox
import dev.marginalis.plugin.sandbox.SandboxScenario
import dev.marginalis.plugin.sandbox.SandboxUi
import dev.marginalis.plugin.sandbox.SandboxUi.lit
import dev.marginalis.plugin.sandbox.readUntil
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.io.path.readText

/**
 * MARG-310: Add Marginalis Comment in a merge-request review diff, whose editors both show revision copies (as an MR
 * viewer builds them, branch checked out or not). The action runs with the diff editor's own data context, as the
 * shortcut does.
 */
class ReviewDiffCommentTest : SandboxScenario("review_diff_comment") {

    @BeforeEach
    fun openTheReview() {
        SandboxUi.closeAllEditors()
        SandboxUi.openReviewDiff(FILE, BASE, CHANGED)
        readUntil("the review diff on screen", read = { diffEditorReady(CHANGED) && diffEditorReady(BASE) }) { it }
    }

    @Test
    fun commentOnTheChangedSide() = case("changed_side") {
        commentIn(CHANGED, line = SUM_LINE_IN_CHANGED)
        val draft = SandboxUi.openDraftId()
        check("the draft opens in the review diff", draft in SandboxUi.threadIdsOpenInDiff(CHANGED), SandboxUi.threadIdsOpenInDiff(CHANGED))
        shot("draft_in_the_diff")
        SandboxUi.userSubmitsDraft(draft, "Why not reduce()?")
        val thread = readUntil("the agent lists the new thread", read = { listed(draft) }) { it != null }
        check("the thread anchors to that line of the working copy", thread?.get("line")?.asInt == 6, thread)
        check("its anchor text is the selected line", thread?.get("anchor_text")?.asString == "    return sum(values)", thread)
    }

    @Test
    fun commentOnARemovedLine() = case("removed_line") {
        commentIn(BASE, line = LEGACY_LINE_IN_BASE)
        val draft = SandboxUi.openDraftId()
        check("the draft opens on the changed side, where the line was removed", draft in SandboxUi.threadIdsOpenInDiff(CHANGED), draft)
        val composed = composerText(draft)
        check("the draft quotes the removed line", composed.startsWith("```\ndef legacy_helper() -> None:\n```"), composed)
        shot("removed_line_quoted")
    }

    @Test
    fun commentOnALineTheWorkingCopyLacks() = case("line_not_in_working_copy") {
        commentIn(CHANGED, line = 0)
        Thread.sleep(1_000)
        val open = SandboxUi.threadIdsOpenInDiff(CHANGED)
        check("no draft opens for a line the working copy does not have", open.isEmpty(), open)
    }

    /** Puts the caret on 0-based `line` of the diff editor showing `text` and runs the action with that editor's context. */
    private fun commentIn(text: String, line: Int) {
        val token = SandboxUi.js(
            SandboxUi.EDITORS + """
            var editor = diffEditorShowing(${lit(text)});
            var offset = read(function () { return editor.getDocument().getLineStartOffset($line); });
            asUser(function () { editor.getCaretModel().moveToOffset(offset); });
            var action = com.intellij.openapi.actionSystem.ActionManager.getInstance().getAction('marginalis.addComment');
            var context = com.intellij.ide.DataManager.getInstance().getDataContext(editor.getContentComponent());
            var event = com.intellij.openapi.actionSystem.AnActionEvent.createEvent(
                action, context, action.getTemplatePresentation().clone(),
                'EditorPopup', com.intellij.openapi.actionSystem.ActionUiKind.POPUP, null);
            action.update(event);
            if (!event.getPresentation().isEnabledAndVisible()) throw 'Add Marginalis Comment is off in the diff editor';
            String(performLater(action, event))
            """,
        )
        SandboxUi.awaitActionRan("marginalis.addComment", token)
    }

    private fun diffEditorReady(text: String): Boolean =
        SandboxUi.js(SandboxUi.EDITORS + "String(diffEditorShowing(${lit(text)}) != null)") == "true"

    private fun composerText(threadId: String): String =
        SandboxUi.js(
            SandboxUi.FIND + """
            var area = find(component, function (c) { return c instanceof com.intellij.ui.EditorTextField; });
            String(area == null ? '' : area.getText())
            """,
            SandboxUi.threadPanel(threadId),
        )

    private fun listed(threadId: String): JsonObject? =
        Agent.apiGet("comment_list", mapOf("file" to FILE)).getAsJsonArray("threads")
            .map { it.asJsonObject }
            .firstOrNull { it.get("thread_id").asString == threadId }

    private companion object {
        const val FILE = "src/review_target.py"
        val BASE = Sandbox.harness.resolve("project-template").resolve(FILE).readText().replace("\r\n", "\n")

        /** The merge request's version: an import added on top, legacy_helper removed. */
        val CHANGED = "import csv\n\n\n" + BASE.substringBefore("def legacy_helper").trimEnd() + "\n"

        const val SUM_LINE_IN_CHANGED = 8
        const val LEGACY_LINE_IN_BASE = 8
    }
}

package dev.marginalis.plugin.sandbox.scenarios

import dev.marginalis.plugin.sandbox.Agent
import dev.marginalis.plugin.sandbox.ReviewDiffUi
import dev.marginalis.plugin.sandbox.SandboxScenario
import dev.marginalis.plugin.sandbox.SandboxUi
import dev.marginalis.plugin.sandbox.UnifiedDiffUi
import dev.marginalis.plugin.sandbox.readUntil
import dev.marginalis.plugin.sandbox.safe
import dev.marginalis.plugin.sandbox.scenarios.ReviewDiffWalkthroughTest.Companion.GREETING
import dev.marginalis.plugin.sandbox.scenarios.ReviewDiffWalkthroughTest.Companion.GREETING_AFTER
import dev.marginalis.plugin.sandbox.scenarios.ReviewDiffWalkthroughTest.Companion.REVIEW_FILES
import dev.marginalis.plugin.sandbox.scenarios.ReviewDiffWalkthroughTest.Companion.SHOWS_TARGET
import dev.marginalis.plugin.sandbox.scenarios.ReviewDiffWalkthroughTest.Companion.TARGET
import dev.marginalis.plugin.sandbox.scenarios.ReviewDiffWalkthroughTest.Companion.TARGET_AFTER
import dev.marginalis.plugin.sandbox.scenarios.ReviewDiffWalkthroughTest.Companion.templateText
import dev.marginalis.plugin.sandbox.waitUntil
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test

/**
 * The tab row's thread pill on a diff tab (MARG-301): it counts the threads of the file the diff shows, and its
 * Previous / Next arrows and its list open a thread inside the diff, at the line the diff shows it on. Covered on a
 * review diff of revision copies (side by side, two files), a Local Changes diff side by side and a revision diff in
 * Unified view.
 */
class FileThreadsPillInDiffTest : SandboxScenario("file_threads_pill_in_diff") {

    private lateinit var onParse: String
    private lateinit var onTotal: String
    private lateinit var onLegacyHelper: String

    @Test
    @Order(1)
    fun build() = case("build") {
        // The review's copy of review_target.py moves every line down by three and removes legacy_helper.
        onParse = Agent.agentAddsLineThread(TARGET, 2, "Why split on commas only?")
        onTotal = Agent.agentAddsLineThread(TARGET, 6, "An empty list sums to 0, fine.")
        onLegacyHelper = Agent.agentAddsLineThread(TARGET, 9, "Who still calls this?")
        Agent.agentAddsLineThread(GREETING, 6, "Keep the wording.")
        SandboxUi.closeAllEditors()
        ReviewDiffUi.openReviewDiffWithFiles(REVIEW_FILES, shown = SHOWS_TARGET)
        val shown = waitUntil("the review diff shows review_target.py") { ReviewDiffUi.diffShows(TARGET_AFTER) }
        check("harness: the review diff shows review_target.py", shown)
    }

    @Test
    @Order(2)
    fun aReviewDiffShowsThePillWithTheFileCount() = case("a_review_diff_shows_the_pill_with_the_file_count") {
        val shown = readUntil("the pill on the diff tab", read = { SandboxUi.fileThreadsButtonText() }) { it == "3 open margin threads in this file" }
        shot("1-review-diff-pill")
        check("the diff tab's pill counts the three threads of review_target.py", shown == "3 open margin threads in this file", shown)
    }

    @Test
    @Order(3)
    fun theArrowsStepThroughTheThreadsInsideTheDiff() = case("the_arrows_step_through_the_threads_inside_the_diff") {
        ReviewDiffUi.putDiffCaret(TARGET_AFTER, 0)
        stepAndExpectInReviewDiff(forward = true, onParse, line = 4)
        stepAndExpectInReviewDiff(forward = true, onTotal, line = 8)
        val atTotal = readUntil("Next disabled at the last thread the diff shows", read = { SandboxUi.tabRowButtons() }) {
            it.lastOrNull()?.enabled == false
        }
        check(
            "Next is disabled at the last thread the diff shows: the review removed legacy_helper's line",
            atTotal.map { it.enabled } == listOf(true, true, false),
            atTotal,
        )
        stepAndExpectInReviewDiff(forward = false, onParse, line = 4)
    }

    @Test
    @Order(4)
    fun choosingARowOpensTheThreadInsideTheDiff() = case("choosing_a_row_opens_the_thread_inside_the_diff") {
        SandboxUi.clickFileThreadsButton()
        val popup = readUntil("the file threads popup", read = { SandboxUi.fileThreadsPopup() }) { it != null }
        check(
            "the list holds the file's threads, legacy_helper's too",
            popup?.rows?.map { it.thread } == listOf(onParse, onTotal, onLegacyHelper),
            popup?.rows?.map { it.text },
        )
        SandboxUi.chooseFileThreadsRow(onTotal)
        expectInReviewDiff("the chosen row", onTotal, line = 8)
    }

    @Test
    @Order(5)
    fun switchingFilesUpdatesThePill() = case("switching_files_updates_the_pill") {
        ReviewDiffUi.showNextFile()
        val switched = waitUntil("the review diff shows greeting.py") { ReviewDiffUi.diffShows(GREETING_AFTER) }
        check("harness: the review diff moved to greeting.py", switched)
        val shown = readUntil("the pill after the switch", read = { SandboxUi.fileThreadsButtonText() }) { it == "1 open margin thread in this file" }
        shot("2-switched-file")
        check("the pill counts greeting.py's one thread", shown == "1 open margin thread in this file", shown)
    }

    @Test
    @Order(6)
    fun aLocalChangesDiffShowsThePillAndStepsInIt() = case("a_local_changes_diff_shows_the_pill_and_steps_in_it") {
        val fileText = templateText(TARGET)
        SandboxUi.closeAllEditors()
        ReviewDiffUi.openLocalSideBySideDiff(TARGET, TARGET_AFTER)
        waitUntil("the local diff shows review_target.py") { ReviewDiffUi.diffShows(fileText) }
        val shown = readUntil("the pill on the local diff", read = { SandboxUi.fileThreadsButtonText() }) { it == "3 open margin threads in this file" }
        check("the local diff's pill counts review_target.py's threads", shown == "3 open margin threads in this file", shown)
        ReviewDiffUi.putDiffCaret(fileText, 0)
        SandboxUi.clickFileThreadStep(forward = true)
        val opened = waitUntil("Next opening the parse thread in the local diff") { onParse in SandboxUi.threadIdsOpenInDiff(fileText) }
        shot("3-local-diff-next")
        val caret = safe { readUntil("the caret on the thread's line", read = { ReviewDiffUi.diffCaretLine(fileText) }) { it == 1 } }
        check("Next opens the thread in the local diff, the caret on its line", opened && caret == 1, "opened $opened, caret $caret")
        check("the local diff stays in front", SandboxUi.selectedEditorKind() == "DIFF", SandboxUi.selectedEditorKind())
    }

    @Test
    @Order(7)
    fun aUnifiedDiffShowsThePillAndStepsInIt() = case("a_unified_diff_shows_the_pill_and_steps_in_it") {
        SandboxUi.closeAllEditors()
        UnifiedDiffUi.openRevisionDiff(TARGET, templateText(TARGET), TARGET_AFTER)
        val shown = readUntil("the pill on the unified diff", read = { SandboxUi.fileThreadsButtonText() }) { it == "3 open margin threads in this file" }
        check("the unified diff's pill counts review_target.py's threads", shown == "3 open margin threads in this file", shown)
        UnifiedDiffUi.putCaret(0)
        SandboxUi.clickFileThreadStep(forward = true)
        val opened = waitUntil("Next opening the parse thread in the unified diff") { onParse in UnifiedDiffUi.threadIdsOpen() }
        shot("4-unified-diff-next")
        val line = safe { readUntil("the caret on the thread's line", read = { UnifiedDiffUi.caretLineText() }) { it == PARSE_BODY } }
        check("Next opens the thread in the unified diff, the caret on its line", opened && line == PARSE_BODY, "opened $opened, caret on $line")
        check("the unified diff stays in front", SandboxUi.selectedEditorKind() == "DIFF", SandboxUi.selectedEditorKind())
    }

    private fun stepAndExpectInReviewDiff(forward: Boolean, thread: String, line: Int) {
        SandboxUi.clickFileThreadStep(forward)
        expectInReviewDiff(if (forward) "Next" else "Previous", thread, line)
    }

    private fun expectInReviewDiff(what: String, thread: String, line: Int) {
        val opened = waitUntil("$what opening $thread in the review diff") { thread in SandboxUi.threadIdsOpenInDiff(TARGET_AFTER) }
        val caret = safe { readUntil("the caret on diff line $line", read = { ReviewDiffUi.diffCaretLine(TARGET_AFTER) }) { it == line } }
        check("$what opens $thread inside the diff, the caret on its diff line $line", opened && caret == line, "opened $opened, caret $caret")
        val kind = SandboxUi.selectedEditorKind()
        check("$what keeps the diff in front, no file tab opens", kind == "DIFF", kind)
    }

    private companion object {
        const val PARSE_BODY = "    return text.split(\",\")"
    }
}

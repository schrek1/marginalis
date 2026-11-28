package dev.marginalis.plugin.sandbox.scenarios

import dev.marginalis.plugin.sandbox.Agent
import dev.marginalis.plugin.sandbox.ReviewDiffUi
import dev.marginalis.plugin.sandbox.SandboxScenario
import dev.marginalis.plugin.sandbox.SandboxUi
import dev.marginalis.plugin.sandbox.readUntil
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test

/**
 * The editor tab row's Marginalis button (MARG-283): shown only for a file with threads, it lists every thread of the
 * file across walkthroughs, loose comments and resolved steps, and choosing a row opens that thread at its line.
 */
class FileThreadsInTabRowTest : SandboxScenario("file_threads_in_tab_row") {

    private lateinit var resolvedStep: String
    private lateinit var looseComment: String
    private lateinit var reviewStep: String
    private lateinit var tourStep: String

    @Test
    @Order(1)
    fun build() = case("build") {
        resolvedStep = Agent.agentAddsStep(TARGET, 1, "Step 1: parse is fine now.", 1, "review")
        looseComment = Agent.agentAddsLineThread(TARGET, 5, "Why an int and not a float?")
        reviewStep = Agent.agentAddsStep(TARGET, 6, "Step 2: total sums the values.", 2, "review")
        // Resolved only once its walkthrough has another step: a walkthrough with no open step is over.
        Agent.resolveThread(resolvedStep)
        tourStep = Agent.agentAddsStep(TARGET, 9, "Step 1: the legacy helper stays.", 1, "tour")
        SandboxUi.closeAllEditors()
    }

    @Test
    @Order(2)
    fun aFileWithoutThreadsShowsNoButton() = case("a_file_without_threads_shows_no_button") {
        SandboxUi.openInEditor(GREETING)
        // The toolbar updates on its own timer: give it time to show a button that must not appear.
        Thread.sleep(1_500)
        val shown = SandboxUi.fileThreadsButtonText()
        check("the tab row shows no Marginalis button for a file without threads", shown == null, shown)
    }

    @Test
    @Order(3)
    fun aFileWithThreadsShowsTheButtonWithItsCount() = case("a_file_with_threads_shows_the_button_with_its_count") {
        SandboxUi.openInEditor(TARGET)
        val shown = readUntil("the tab row's Marginalis button", read = { SandboxUi.fileThreadsButtonText() }) { it != null }
        check("the tab row shows the Marginalis button, counting all four threads", shown == "4 margin threads in this file", shown)
    }

    @Test
    @Order(4)
    fun thePopupListsEveryThreadInLineOrderResolvedLast() = case("the_popup_lists_every_thread_in_line_order_resolved_last") {
        SandboxUi.clickFileThreadsButton()
        val popup = readUntil("the file threads popup", read = { SandboxUi.fileThreadsPopup() }) { it != null }
        SandboxUi.screenshotFrame(shots.resolve("1-popup.png"))
        val rows = popup?.rows.orEmpty()
        check(
            "rows go by line, both walkthroughs and the loose comment, the resolved step last",
            rows.map { it.thread } == listOf(looseComment, reviewStep, tourStep, resolvedStep),
            rows.map { it.text },
        )
        check("a loose comment says Comment", rows.firstOrNull()?.text?.startsWith("L5  Comment") == true, rows.firstOrNull())
        check("a step names its walkthrough and number", rows.getOrNull(1)?.text?.startsWith("L6  review #2") == true, rows.getOrNull(1))
        check("only the resolved step is greyed out", rows.map { it.greyed } == listOf(false, false, false, true), rows)
        check("the popup opens under the button", popup?.belowButton in 0..40, popup?.belowButton)
    }

    @Test
    @Order(5)
    fun choosingARowOpensThatThreadAtItsLine() = case("choosing_a_row_opens_that_thread_at_its_line") {
        SandboxUi.chooseFileThreadsRow(tourStep)
        val open = readUntil("the chosen step open in the editor", read = { ReviewDiffUi.threadIdsOpenInFileTab(TARGET) }) { tourStep in it }
        SandboxUi.screenshotFrame(shots.resolve("2-chosen.png"))
        check("the chosen thread opens in the editor", tourStep in open, open)
        val line = SandboxUi.caretLine(TARGET)
        check("the caret sits on the thread's line", line == 8, line)
        check("the popup closed", SandboxUi.fileThreadsPopup() == null)
    }

    private companion object {
        const val TARGET = "src/review_target.py"
        const val GREETING = "src/greeting.py"
    }
}

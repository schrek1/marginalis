package dev.marginalis.plugin.sandbox.scenarios

import dev.marginalis.plugin.sandbox.Agent
import dev.marginalis.plugin.sandbox.SandboxScenario
import dev.marginalis.plugin.sandbox.SandboxUi
import dev.marginalis.plugin.sandbox.readUntil
import org.junit.jupiter.api.Test

/**
 * A walkthrough step you return to shows its messages as you left them (MARG-255).
 *
 * With the default "Leaving a step" the step you leave closes, so the step you return to opens in a new panel. That
 * panel restores what you opened, folded or revealed in the thread; a step you never touched still folds by the rule.
 */
class WalkthroughStepsKeepFoldsTest : SandboxScenario("walkthrough_steps_keep_folds") {

    @Test
    fun aMessageYouUnfoldedStaysUnfoldedWhenYouComeBack() = case("unfold_next_next_previous") {
        SandboxUi.showToolWindow()
        SandboxUi.openInEditor(FILE)
        val one = step(line = 2, order = 1, messages = 1)
        val three = step(line = 6, order = 2, messages = 3)
        val five = step(line = 9, order = 3, messages = 5)
        listOf(one, three, five).forEach(SandboxUi::userReads)

        SandboxUi.openThreadInEditor(one, FILE)
        openUntil(one, listOf(1))
        SandboxUi.pressPanelAction(one, "Next Step")
        val arrived = openUntil(three, listOf(2, 3))
        check("a read step you never touched folds by the rule", arrived == listOf(2, 3), arrived)

        SandboxUi.toggleMessage(three, "Point 1.")
        openUntil(three, listOf(1, 2, 3))
        shot("1-unfolded")
        SandboxUi.pressPanelAction(three, "Next Step")
        openUntil(five, listOf(4, 5))
        SandboxUi.pressPanelAction(five, "Previous Step")

        val back = openUntil(three, listOf(1, 2, 3))
        shot("2-back-on-the-step")
        check("Next, Next, Previous: the message you unfolded is still unfolded", back == listOf(1, 2, 3), back)
    }

    private fun step(line: Int, order: Int, messages: Int): String {
        val id = Agent.agentAddsStep(FILE, line, body(1), order, WALKTHROUGH)
        (2..messages).forEach { Agent.agentReplies(id, body(it)) }
        return id
    }

    /** The numbers of the thread's open messages: an open message shows its detail line, a folded one only its opening. */
    private fun open(threadId: String): List<Int> =
        SandboxUi.panelView(threadId).texts.mapNotNull { text -> DETAIL.find(text)?.groupValues?.get(1)?.toInt() }

    private fun openUntil(threadId: String, expected: List<Int>): List<Int> =
        readUntil("the thread shows messages $expected open", read = { open(threadId) }) { it == expected }

    private companion object {
        const val FILE = "src/review_target.py"
        const val WALKTHROUGH = "folds"
        val DETAIL = Regex("""Detail (\d+)\.""")

        fun body(n: Int) = "Point $n.\n\nDetail $n."
    }
}

package dev.marginalis.plugin.sandbox.scenarios

import dev.marginalis.plugin.sandbox.Agent
import dev.marginalis.plugin.sandbox.SandboxScenario
import dev.marginalis.plugin.sandbox.SandboxUi
import dev.marginalis.plugin.sandbox.readUntil
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test

/**
 * A thread near the end of a short file can be read and answered to its end (MARG-286), even with a toolbar floating
 * over the editor's bottom edge (the Git one in a real IDE): scrolled down as far as it goes, the panel's bottom with
 * the reply box rises into the upper half of the view, clear of that toolbar. Once the panel closes, the editor
 * scrolls only as far as it did before.
 */
class PanelReachableAtFileEndTest : SandboxScenario("panel_reachable_at_file_end") {

    private lateinit var thread: String

    @Test
    @Order(1)
    fun replyBoxClearsEditorBottomEdge() = case("reply_box_clears_bottom_edge") {
        SandboxUi.showToolWindow()
        SandboxUi.openInEditor(FILE)
        thread = Agent.agentAddsLineThread(FILE, 27, "Why count by hand here?")
        SandboxUi.openThreadInEditor(thread, FILE)
        Agent.agentReplies(thread, LONG_REPLY)
        readUntil("the reply laid out in its panel", read = { SandboxUi.panelView(thread) }) { view ->
            view.valid && view.showing && view.height >= view.preferredHeight && view.texts.size == 2
        }

        SandboxUi.scrollEditorToBottom(FILE)
        val view = readUntil("the panel's bottom in the upper half of the view", read = { SandboxUi.panelInView(FILE, thread) }) { clear(it) }
        shot("scrolled-to-the-end")
        check("scrolled down as far as it goes, the reply box rises clear of the editor's bottom edge", clear(view), view)
    }

    @Test
    @Order(2)
    fun closingThePanelGivesTheRoomBack() = case("room_given_back") {
        val roomWhileOpen = SandboxUi.editorShowsPageAtBottom(FILE)
        SandboxUi.pressPanelAction(thread, "Close")
        val roomAfterClose = readUntil("the page below the file gone", read = { SandboxUi.editorShowsPageAtBottom(FILE) }) { !it }
        check("the editor scrolls only as far as before once the panel closes", roomWhileOpen && !roomAfterClose, "open $roomWhileOpen, closed $roomAfterClose")
    }

    private fun clear(view: SandboxUi.PanelInView) =
        view.replyLinkBottom <= view.panelBottom && view.panelBottom <= view.viewHeight / 2

    private companion object {
        const val FILE = "src/order_status.py"

        // Paragraphs that wrap in the panel, together taller than the sandbox's editor view.
        val LONG_REPLY = (1..24).joinToString("\n\n") { n ->
            "Point $n. A Counter from collections does the same in one line and reads as what it is: counting labels. " +
                "The loop here rebuilds it by hand, so a reader has to check the get-with-default and the increment " +
                "before trusting the totals, and a later change to the labels can quietly drop a status from the count."
        }
    }
}

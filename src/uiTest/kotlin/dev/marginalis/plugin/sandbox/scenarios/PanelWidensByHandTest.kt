package dev.marginalis.plugin.sandbox.scenarios

import dev.marginalis.plugin.sandbox.Agent
import dev.marginalis.plugin.sandbox.SandboxScenario
import dev.marginalis.plugin.sandbox.SandboxUi
import dev.marginalis.plugin.sandbox.readUntil
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test

/**
 * A thread panel in the editor widens by dragging its right edge (MARG-317), anywhere along a strip at least 16 px wide
 * (the drags here press at its inner end): past its default width, up to the editor's
 * visible width minus the room kept on the right, so the editor never scrolls sideways. The thread keeps the width when
 * its panel is closed and opened again; other threads open at the default width.
 */
class PanelWidensByHandTest : SandboxScenario("panel_widens_by_hand") {

    private lateinit var thread: String
    private var draggedWidth = 0

    @Test
    @Order(1)
    fun defaultWidth() = case("default_width") {
        SandboxUi.openInEditor(FILE)
        thread = Agent.agentAddsLineThread(FILE, 13, LONG_MESSAGE)
        SandboxUi.openThreadInEditor(thread, FILE)
        val width = laidOut(thread) { it.panelWidth > 0 }
        shot("1-default-width")
        check("setup: the editor has room to widen the panel past its default", width.visibleWidth - MARGIN > CAP + DRAG, width)
        check("the panel opens at its default width", width.panelWidth == defaultFor(width), width)
        check(
            "a strip at least 16 px wide along the panel's whole right edge takes the drag",
            width.gripWidth >= MIN_GRIP && width.gripGapToEdge in 0..1 && width.gripFullHeight,
            width,
        )
    }

    @Test
    @Order(2)
    fun draggedWider() = case("dragged_wider") {
        val before = laidOut(thread) { it.panelWidth > 0 }
        SandboxUi.dragPanelRightEdge(thread, by = DRAG)
        val after = laidOut(thread) { it.panelWidth == before.panelWidth + DRAG && it.widestMessage > before.widestMessage }
        draggedWidth = after.panelWidth
        shot("2-dragged-wider")
        check("dragging the right edge widens the panel past its default width", after.panelWidth == before.panelWidth + DRAG, after)
        check("the message reflows to the new width", after.widestMessage > before.widestMessage, "before $before, after $after")
        check("the editor does not scroll sideways", !after.editorScrollsSideways, after)
    }

    @Test
    @Order(3)
    fun keptOnReopen() = case("kept_on_reopen") {
        SandboxUi.pressPanelAction(thread, "Close")
        SandboxUi.openThreadInEditor(thread, FILE)
        val width = laidOut(thread) { it.panelWidth > 0 }
        check("the thread keeps its width when opened again", width.panelWidth == draggedWidth, width)
    }

    @Test
    @Order(4)
    fun stopsAtEditorEdge() = case("stops_at_editor_edge") {
        SandboxUi.dragPanelRightEdge(thread, by = 3 * WIDE_DRAG)
        val width = laidOut(thread) { it.panelWidth == it.visibleWidth - MARGIN }
        shot("3-at-the-editor-edge")
        check("the panel widens no further than the editor's visible width less the room on the right", width.panelWidth == width.visibleWidth - MARGIN, width)
        check("the panel ends inside the editor's view", width.panelRight <= width.visibleWidth, width)
        check("the editor does not scroll sideways", !width.editorScrollsSideways, width)
    }

    @Test
    @Order(5)
    fun otherThreadsKeepTheDefault() = case("other_threads_keep_the_default") {
        val other = Agent.agentAddsLineThread(FILE, 25, "Should this sort the labels?")
        SandboxUi.openThreadInEditor(other, FILE)
        val width = laidOut(other) { it.panelWidth > 0 }
        check("another thread opens at the default width", width.panelWidth == defaultFor(width), width)
    }

    private fun defaultFor(width: SandboxUi.PanelWidth) = (width.visibleWidth - MARGIN).coerceIn(NARROWEST, CAP)

    private fun laidOut(threadId: String, done: (SandboxUi.PanelWidth) -> Boolean): SandboxUi.PanelWidth =
        readUntil("the panel laid out in the editor", read = { SandboxUi.panelWidthInEditor(FILE, threadId) }, done = done)

    private companion object {
        const val FILE = "src/order_status.py"
        const val MARGIN = 120
        const val NARROWEST = 360
        const val CAP = 800
        const val DRAG = 300
        const val WIDE_DRAG = 1000
        const val MIN_GRIP = 16

        val LONG_MESSAGE = (1..6).joinToString(" ") {
            "The label order here decides what the shop's order list shows first, so a paid order that was also " +
                "cancelled reads as paid."
        }
    }
}

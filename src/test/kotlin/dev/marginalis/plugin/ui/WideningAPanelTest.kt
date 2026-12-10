package dev.marginalis.plugin.ui

import com.intellij.testFramework.EditorTestUtil
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.util.ui.UIUtil
import dev.marginalis.plugin.testing.RenderedBody
import dev.marginalis.plugin.transport.HttpContractTestCase
import io.kotest.assertions.withClue
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.shouldBe
import java.awt.event.InputEvent
import java.awt.event.MouseEvent
import javax.swing.JComponent

class WideningAPanelTest : HttpContractTestCase() {

    fun testAPanelDraggedWiderStaysWiderWhenOpenedAgain() {
        sample()
        val id = agent.addOnLine(5)
        val panel = openInEditorWide(id, visibleWidth = 1600)

        dragRightEdge(panel, by = 300)
        val reopened = openInEditorWide(id, visibleWidth = 1600)

        reopened.preferredSize.width shouldBe 1100
    }

    fun testDraggingOnePanelLeavesTheOtherThreadsAtTheirDefaultWidth() {
        sample()
        val widened = agent.addOnLine(5)
        val other = agent.addOnLine(9)
        dragRightEdge(openInEditorWide(widened, visibleWidth = 1600), by = 300)

        val otherPanel = openInEditorWide(other, visibleWidth = 1600)

        otherPanel.preferredSize.width shouldBe 800
    }

    fun testAMessageReflowsToTheWidthTheUserDraggedTo() {
        sample()
        val id = agent.addOnLine(5, "body" to "A long message. ".repeat(60))
        val panel = openInEditorWide(id, visibleWidth = 1600)
        val proseHeightBefore = RenderedBody.of(panel).prose.single().preferredSize.height

        dragRightEdge(panel, by = 300)

        RenderedBody.of(panel).prose.single().preferredSize.height shouldBeLessThan proseHeightBefore
    }

    private fun openInEditorWide(threadId: String, visibleWidth: Int): ThreadPanel {
        val panel = user.open(threadId)
        EditorTestUtil.setEditorVisibleSizeInPixels(user.editor(), visibleWidth, 800)
        PlatformTestUtil.dispatchAllEventsInIdeEventQueue()
        panel.size = panel.preferredSize
        return panel
    }

    fun testTheGrabZoneRunsAlongTheRightEdgeAndIsWideEnoughToHit() {
        sample()
        val panel = openInEditorWide(agent.addOnLine(5), visibleWidth = 1600)

        val grip = gripOf(panel)

        withClue("the grip is ${grip.width} px wide, ending at ${grip.x + grip.width} in a panel ${panel.width} wide") {
            (grip.width >= 16) shouldBe true
            (panel.width - (grip.x + grip.width) <= 1) shouldBe true
            grip.height shouldBe panel.height - panel.insets.top - panel.insets.bottom
        }
    }

    private fun gripOf(panel: ThreadPanel): JComponent {
        panel.doLayout()
        return UIUtil.uiTraverser(panel).filter(JComponent::class.java).single { it.name == ThreadPanel.GRIP_NAME }
    }

    /** Presses at the grip's inner end, the farthest from the edge it still takes, and drags right by [by]. */
    private fun dragRightEdge(panel: ThreadPanel, by: Int) {
        val grip = gripOf(panel)
        fun mouse(id: Int, x: Int) =
            grip.dispatchEvent(MouseEvent(grip, id, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, x, 10, x, 10, 1, false, MouseEvent.BUTTON1))
        mouse(MouseEvent.MOUSE_PRESSED, 0)
        mouse(MouseEvent.MOUSE_DRAGGED, by)
        mouse(MouseEvent.MOUSE_RELEASED, by)
    }
}

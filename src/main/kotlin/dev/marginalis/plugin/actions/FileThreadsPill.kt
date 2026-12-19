package dev.marginalis.plugin.actions

import com.intellij.openapi.actionSystem.ActionGroup
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.Constraints
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.Presentation
import com.intellij.openapi.actionSystem.ex.CustomComponentAction
import com.intellij.ui.JBColor
import com.intellij.util.ui.GraphicsUtil
import com.intellij.util.ui.JBUI
import dev.marginalis.plugin.settings.MarginalisSettings
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.RoundRectangle2D
import javax.swing.Icon
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JPanel

/** The tab row's one Marginalis control: the file's thread list and its Previous / Next arrows inside one pill. */
class FileThreadsTabRowAction : AnAction(), CustomComponentAction {

    // A diff tab's file is read from its viewer, which lives on the EDT.
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible =
            MarginalisSettings.getInstance().state.showThreadsInTabRow && TabFile.of(e)?.threadsCountedInTabRow.orEmpty().isNotEmpty()
    }

    override fun actionPerformed(e: AnActionEvent) = Unit

    override fun createCustomComponent(presentation: Presentation, place: String): JComponent {
        val group = ActionManager.getInstance().getAction("marginalis.fileThreadsPill") as ActionGroup
        val toolbar = ActionManager.getInstance().createActionToolbar(PLACE, group, true)
        toolbar.component.isOpaque = false
        toolbar.component.border = JBUI.Borders.empty()
        return FileThreadsPill(toolbar.component).also { toolbar.targetComponent = it }
    }

    internal companion object {
        const val PLACE = "MarginalisFileThreadsPill"
        private const val ID = "marginalis.fileThreadsTabRow"
        private const val TAB_ROW_GROUP = "EditorTabsToolbarActions"

        /** Puts the pill into the tab row's toolbar; IDEs older than 2026 have no such toolbar, so nothing is added there. */
        fun attachToTabRow() {
            val manager = ActionManager.getInstance()
            val group = manager.getAction(TAB_ROW_GROUP) as? DefaultActionGroup ?: return
            val pill = manager.getAction(ID) ?: return
            if (!group.containsAction(pill)) group.add(pill, Constraints.FIRST)
        }

        fun detachFromTabRow() {
            val manager = ActionManager.getInstance()
            val group = manager.getAction(TAB_ROW_GROUP) as? DefaultActionGroup ?: return
            manager.getAction(ID)?.let(group::remove)
        }
    }
}

private class FileThreadsPill(content: JComponent) : JPanel(BorderLayout()) {
    init {
        isOpaque = false
        border = JBUI.Borders.empty(1, 4)
        add(content)
    }

    override fun paintComponent(g: Graphics) {
        val g2 = g.create() as Graphics2D
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            val arc = (height - 1).toFloat()
            val shape = RoundRectangle2D.Float(0.5f, 0.5f, width - 1f, height - 1f, arc, arc)
            g2.color = BACKGROUND
            g2.fill(shape)
            g2.color = OUTLINE
            g2.draw(shape)
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        val BACKGROUND = JBColor(0xEBECF0, 0x393B40)
        val OUTLINE = JBColor(0xC9CCD6, 0x5A5D63)
    }
}

/** The brand icon followed by the file's thread count, so the pill's first segment reads "icon 4". */
internal data class CountIcon(private val base: Icon, private val count: Int) : Icon {
    private val text = count.toString()
    private val font = JBUI.Fonts.label()
    private val textWidth = MEASURING_LABEL.getFontMetrics(font).stringWidth(text)

    override fun getIconWidth(): Int = base.iconWidth + JBUI.scale(GAP) + textWidth

    override fun getIconHeight(): Int = base.iconHeight

    override fun paintIcon(c: Component?, g: Graphics, x: Int, y: Int) {
        base.paintIcon(c, g, x, y)
        val g2 = g.create() as Graphics2D
        try {
            GraphicsUtil.setupAntialiasing(g2)
            g2.font = font
            g2.color = JBUI.CurrentTheme.Label.foreground()
            val metrics = g2.fontMetrics
            g2.drawString(text, x + base.iconWidth + JBUI.scale(GAP), y + (iconHeight - metrics.height) / 2 + metrics.ascent)
        } finally {
            g2.dispose()
        }
    }

    private companion object {
        const val GAP = 3
        val MEASURING_LABEL = JLabel()
    }
}

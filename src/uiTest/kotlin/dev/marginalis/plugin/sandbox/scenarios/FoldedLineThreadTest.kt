package dev.marginalis.plugin.sandbox.scenarios

import dev.marginalis.plugin.sandbox.Agent
import dev.marginalis.plugin.sandbox.SandboxScenario
import dev.marginalis.plugin.sandbox.SandboxUi
import dev.marginalis.plugin.sandbox.readUntil
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import java.time.Duration

/**
 * A thread on a line that a collapsed code fold joins with the next one (a folding plugin showing a short `if` on one
 * line) opens its panel under that joined line from its gutter icon, and the fold stays collapsed. Navigating to such a
 * thread unfolds its line, as the platform does for any navigation, and shows the panel too.
 */
class FoldedLineThreadTest : SandboxScenario("folded_line_thread") {

    @Test
    @Order(1)
    fun gutterIconOpensPanelWhenFoldCoversLineEnd() = case("gutter_fold_covers_line_end") {
        SandboxUi.openInEditor(FILE)
        val thread = Agent.agentAddsLineThread(FILE, 13, "Paid wins over cancelled?")
        SandboxUi.foldIntoNextLine(FILE, 13, fromEnd = 1, placeholder = " -> ")

        SandboxUi.clickGutterIcon(thread, FILE)

        val panel = readUntil("the panel on screen", Duration.ofSeconds(10), read = { SandboxUi.panelOnScreen(thread, FILE) }) { onScreen(it) }
        shot("gutter-fold-covers-line-end")
        check("the gutter icon opens the panel of a thread whose line end is folded away", onScreen(panel), panel)
        checkFoldsStayCollapsed()
    }

    @Test
    @Order(2)
    fun gutterIconOpensPanelWhenFoldStartsAtLineEnd() = case("gutter_fold_starts_at_line_end") {
        val thread = Agent.agentAddsLineThread(FILE, 15, "Cancelled after expiry?")
        SandboxUi.foldIntoNextLine(FILE, 15, fromEnd = 0, placeholder = " ")

        SandboxUi.clickGutterIcon(thread, FILE)

        val panel = readUntil("the panel on screen", Duration.ofSeconds(10), read = { SandboxUi.panelOnScreen(thread, FILE) }) { onScreen(it) }
        shot("gutter-fold-starts-at-line-end")
        check("the gutter icon opens the panel of a thread whose line break is folded away", onScreen(panel), panel)
        checkFoldsStayCollapsed()
    }

    @Test
    @Order(3)
    fun navigatingOpensPanelWhenFoldCoversLineEnd() = case("navigate_fold_covers_line_end") {
        val thread = Agent.agentAddsLineThread(FILE, 17, "Expired only when unpaid?")
        SandboxUi.foldIntoNextLine(FILE, 17, fromEnd = 1, placeholder = " -> ")

        SandboxUi.navigateToThread(thread)

        val panel = readUntil("the panel on screen", Duration.ofSeconds(10), read = { SandboxUi.panelOnScreen(thread, FILE) }) { onScreen(it) }
        shot("navigate-fold-covers-line-end")
        check("navigating to a thread whose line end is folded away shows its panel", onScreen(panel), panel)
    }

    private fun checkFoldsStayCollapsed() {
        val folds = SandboxUi.foldRegions(FILE)
        check("opening the panel leaves the folds collapsed", folds.isNotEmpty() && folds.all { it.endsWith(":false") }, folds)
    }

    private fun onScreen(panel: SandboxUi.PanelOnScreen) = panel.open && panel.inlayVisible && panel.showing && panel.height > 0

    private companion object {
        const val FILE = "src/order_status.py"
    }
}

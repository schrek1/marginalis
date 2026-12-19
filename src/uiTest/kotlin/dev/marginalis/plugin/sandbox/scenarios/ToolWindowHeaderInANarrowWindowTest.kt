package dev.marginalis.plugin.sandbox.scenarios

import com.google.gson.JsonParser
import dev.marginalis.plugin.sandbox.SandboxScenario
import dev.marginalis.plugin.sandbox.SandboxUi
import dev.marginalis.plugin.sandbox.readUntil
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test

/**
 * A narrow Marginalis tool window keeps its title and every header button (MARG-246).
 *
 * The platform lays the header's toolbar out without wrapping and without an overflow, so a toolbar wider than the
 * header is clipped at the left. The header is read as the platform sized it: its width, the title's and each
 * toolbar's preferred width, and the window's ⋮ menu.
 */
class ToolWindowHeaderInANarrowWindowTest : SandboxScenario("tool_window_header_in_a_narrow_window") {

    @Test
    @Order(1)
    fun narrowWindow() = case("narrow_window") {
        SandboxUi.showToolWindow()
        val header = readUntil("the header at ${NARROW_WINDOW}px", read = {
            narrowTo(NARROW_WINDOW)
            readHeader()
        }) { it != null && it.windowWidth in 1..NARROW_WINDOW && "Filter" in it.buttons } ?: error("the header was never laid out")
        shot("1-narrow")
        check("setup: the tool window is narrow", header.windowWidth <= NARROW_WINDOW, header)
        check("the title and every header button fit in the header", header.titleWidth > 0 && header.titleWidth + header.toolbarsWidth <= header.windowWidth, header)
        check("the step arrows stay in the header", STEP_ARROWS.all { arrow -> header.buttons.any { it.startsWith(arrow) } }, header)
        check("the rarely used actions moved into the ⋮ menu", header.menu.containsAll(MOVED) && MOVED.none { it in header.buttons }, header)
    }

    private data class Header(
        val windowWidth: Int,
        val titleWidth: Int,
        val toolbarsWidth: Int,
        val buttons: List<String>,
        val menu: List<String>,
        val labels: List<String>,
    )

    private fun narrowTo(width: Int) {
        SandboxUi.js(
            """
            var window = com.intellij.openapi.wm.ToolWindowManager.getInstance(project).getToolWindow('Marginalis');
            window.stretchWidth($width - window.getComponent().getWidth());
            String(true)
            """,
        )
    }

    // The header is as wide as the window; its toolbars (ours, then ⋮ and —) count as shown, as on hover.
    private fun readHeader(): Header? {
        val raw = SandboxUi.js(
            """
            var window = com.intellij.openapi.wm.ToolWindowManager.getInstance(project).getToolWindow('Marginalis');
            var root = window.getComponent();
            while (root.getParent() != null && root.getClass().getName().indexOf('InternalDecorator') < 0) root = root.getParent();
            function under(c, test, out) {
                if (test(c)) { out.push(c); return out; }
                var children = c.getComponents ? c.getComponents() : [];
                for (var i = 0; i < children.length; i++) under(children[i], test, out);
                return out;
            }
            var header = under(root, function (c) { return c.getClass().getName().indexOf('ToolWindowHeader') >= 0; }, [])[0];
            if (header == null) { 'null' } else {
                var toolbars = under(header, function (c) { return c instanceof com.intellij.openapi.actionSystem.impl.ActionToolbarImpl; }, []);
                var toolbarsWidth = 0;
                var buttons = [];
                for (var t = 0; t < toolbars.length; t++) {
                    toolbarsWidth += toolbars[t].getPreferredSize().width;
                    under(toolbars[t], function (c) { return c instanceof com.intellij.openapi.actionSystem.impl.ActionButton; }, [])
                        .forEach(function (b) { buttons.push(String(b.getPresentation().getText())); });
                }
                var labels = under(root, function (c) { return c instanceof javax.swing.JLabel; }, []);
                var titles = labels.filter(function (l) { return String(l.getText()).trim() == 'Marginalis'; });
                var field = window.getClass().getDeclaredField('additionalGearActions');
                field.setAccessible(true);
                var menu = [];
                var gear = field.get(window);
                var items = gear == null ? [] : gear.getChildActionsOrStubs();
                for (var i = 0; i < items.length; i++) {
                    if (items[i].getTemplatePresentation().getText() != null) menu.push(String(items[i].getTemplatePresentation().getText()));
                }
                JSON.stringify({
                    windowWidth: window.getComponent().getWidth(), titleWidth: titles.length == 0 ? -1 : titles[0].getPreferredSize().width,
                    labels: labels.map(function (l) { return String(l.getClass().getSimpleName()) + ':' + String(l.getText()); }),
                    toolbarsWidth: toolbarsWidth, buttons: buttons, menu: menu
                })
            }
            """,
        )
        if (raw == "null") return null
        val json = JsonParser.parseString(raw).asJsonObject
        return Header(
            windowWidth = json.get("windowWidth").asInt,
            titleWidth = json.get("titleWidth").asInt,
            toolbarsWidth = json.get("toolbarsWidth").asInt,
            buttons = json.getAsJsonArray("buttons").map { it.asString },
            menu = json.getAsJsonArray("menu").map { it.asString },
            labels = json.getAsJsonArray("labels").map { it.asString },
        )
    }

    private companion object {
        const val NARROW_WINDOW = 320
        val STEP_ARROWS = listOf("First Step", "Previous", "Next", "Last Step")
        val MOVED = listOf("Comment on Project", "Walkthrough Layout", "Expand", "Collapse", "Select Opened Thread", "Make every open thread live", "Stop agents", "Resolve All", "Delete All")
    }
}

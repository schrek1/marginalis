package dev.marginalis.plugin.sandbox

import com.google.gson.JsonParser
import dev.marginalis.plugin.sandbox.SandboxUi.FIND
import dev.marginalis.plugin.sandbox.SandboxUi.js
import dev.marginalis.plugin.sandbox.SandboxUi.lit
import dev.marginalis.plugin.sandbox.SandboxUi.obj
import java.nio.file.Path
import java.time.Duration
import java.util.Locale

/**
 * The Marginalis tool window as the user sees it: its header buttons and its tree (a port of the tool window part of
 * `sandbox/sandbox_ui.py`, same JavaScript). Tree steps select nodes as a click would, without editor navigation.
 */
object ToolWindowUi {

    private val HEADER_WAIT: Duration = Duration.ofSeconds(60)
    private const val NO_HEADER_BUTTON = "no tool window button"

    /** A section prefix that matches the first walkthrough's section, whatever the walkthrough is named. */
    const val ANY_WALKTHROUGH = "<any walkthrough>"

    const val TREE = """
function marginalisTree() {
    var window = com.intellij.openapi.wm.ToolWindowManager.getInstance(project).getToolWindow('Marginalis');
    var stack = [window.getComponent()];
    while (stack.length > 0) {
        var c = stack.pop();
        if (c instanceof javax.swing.JTree) return c;
        var children = c.getComponents ? c.getComponents() : [];
        for (var i = 0; i < children.length; i++) stack.push(children[i]);
    }
    throw 'no tree in the Marginalis tool window';
}
function threadOfNode(node) {
    var data = node == null ? null : node.getUserObject();
    if (data == null || data.getClass().getSimpleName() != 'ThreadNode') return null;
    return data.getThread();
}
function sectionTitle(node) { return String(node.getUserObject().getTitle()); }
function inSection(node, prefix) {
    if (prefix == '$ANY_WALKTHROUGH') return node.getUserObject().isWalkthrough();
    return sectionTitle(node).indexOf(prefix) == 0;
}
"""

    private const val THREAD_ROWS = """
function threadPath(tree, id) {
    var nodes = tree.getModel().getRoot().preorderEnumeration();
    while (nodes.hasMoreElements()) {
        var node = nodes.nextElement();
        var thread = threadOfNode(node);
        if (thread != null && String(thread.getId()) == id) return new javax.swing.tree.TreePath(node.getPath());
    }
    throw 'no row for thread ' + id + ' in the tree';
}
function openContextMenu(id) {
    var tree = marginalisTree();
    var path = threadPath(tree, id);
    tree.scrollPathToVisible(path);
    var bounds = tree.getPathBounds(path);
    var handler = null;
    var listeners = tree.getMouseListeners();
    for (var i = 0; i < listeners.length; i++) if (listeners[i] instanceof com.intellij.ui.PopupHandler) handler = listeners[i];
    if (handler == null) throw 'the tree has no context menu handler';
    handler.invokePopup(tree, bounds.x + 10, bounds.y + bounds.height / 2);
    var open = javax.swing.MenuSelectionManager.defaultManager().getSelectedPath();
    if (open.length == 0 || !(open[0] instanceof javax.swing.JPopupMenu)) throw 'no context menu opened on thread ' + id;
    return open[0];
}
"""

    private const val HEADER = """
var window = com.intellij.openapi.wm.ToolWindowManager.getInstance(project).getToolWindow('Marginalis');
// A restart can restore the tool window hidden; its header is built only once it shows.
if (!window.isVisible()) window.show(null);
var root = window.getComponent();
while (root.getParent() != null && root.getClass().getName().indexOf('InternalDecorator') < 0) root = root.getParent();
"""

    /** The actions of the window's ⋮ menu (MARG-246), found by class; `context` is the tool window's data context. */
    private const val MENU = """
var window = com.intellij.openapi.wm.ToolWindowManager.getInstance(project).getToolWindow('Marginalis');
if (!window.isVisible()) window.show(null);
var context = com.intellij.ide.DataManager.getInstance().getDataContext(window.getComponent());
function menuAction(simpleName) {
    var field = window.getClass().getDeclaredField('additionalGearActions');
    field.setAccessible(true);
    var group = field.get(window);
    if (group == null) throw '$NO_HEADER_BUTTON ' + simpleName;
    var children = group.getChildActionsOrStubs();
    for (var i = 0; i < children.length; i++) if (String(children[i].getClass().getSimpleName()) == simpleName) return children[i];
    throw 'no ' + simpleName + ' in the tool window menu';
}
// The first menu action that shows one of `names` once updated (Expand and Collapse rename themselves), with its event.
function menuActionShowing(names) {
    var field = window.getClass().getDeclaredField('additionalGearActions');
    field.setAccessible(true);
    var group = field.get(window);
    if (group == null) return null;
    var children = group.getChildActionsOrStubs();
    for (var n = 0; n < names.length; n++) {
        for (var i = 0; i < children.length; i++) {
            var event = com.intellij.openapi.actionSystem.AnActionEvent.createEvent(
                children[i], context, children[i].getTemplatePresentation().clone(),
                'MarginalisSandbox', com.intellij.openapi.actionSystem.ActionUiKind.NONE, null);
            children[i].update(event);
            if (event.getPresentation().getText() == names[n]) return [children[i], event];
        }
    }
    return null;
}
"""

    // --- header -------------------------------------------------------------------------------------------------

    /**
     * Presses the first of `names` the tool window header shows (the occurrence actions and Expand/Collapse rename
     * themselves). The new UI paints header buttons only on hover, so they are absent from the robot's hierarchy and
     * the button's own action runs instead, with the button's data context.
     *
     * All names are looked up at once: a header still being built is retried, a name the header does not use is not.
     */
    fun pressToolWindowAction(vararg names: String) {
        var token = ""
        retryWhileHeaderIsBuilt("none of ${names.toList()} is in the tool window header") {
            token = js(
                FIND + HEADER + MENU + """
                var names = ${lit(names)};
                var button = null;
                for (var n = 0; n < names.length && button == null; n++) {
                    button = find(root, function (c) {
                        return c instanceof com.intellij.openapi.actionSystem.impl.ActionButton
                            && c.getPresentation().getText() == names[n];
                    });
                }
                var action, event;
                if (button != null) {
                    action = button.getAction();
                    event = com.intellij.openapi.actionSystem.AnActionEvent.createEvent(
                        action, com.intellij.ide.DataManager.getInstance().getDataContext(button), button.getPresentation().clone(),
                        'MarginalisSandbox', com.intellij.openapi.actionSystem.ActionUiKind.NONE, null);
                } else {
                    var found = menuActionShowing(names);
                    if (found == null) throw '$NO_HEADER_BUTTON ' + names.join(' / ');
                    action = found[0];
                    event = found[1];
                }
                String(performLater(action, event))
                """,
            )
        }
        SandboxUi.awaitActionRan(names.first(), token)
    }

    /** The tool window header's buttons, by the text each shows; read once the header has its Filter button. */
    fun headerButtons(): List<String> = readUntil(
        "the tool window header built",
        read = {
            SandboxUi.stringList(
                js(
                    FIND + HEADER + """
                    var texts = [];
                    find(root, function (c) {
                        if (c instanceof com.intellij.openapi.actionSystem.impl.ActionButton) texts.push(String(c.getPresentation().getText()));
                        return false;
                    });
                    JSON.stringify(texts)
                    """,
                ),
            )
        },
    ) { "Filter" in it }

    /** Whether the header button `name` is enabled, as its action's own update reports it to the user. */
    fun isToolWindowActionEnabled(name: String): Boolean {
        var enabled = false
        retryWhileHeaderIsBuilt("no $name button in the tool window header") {
            enabled = js(
                FIND + HEADER + """
                var button = find(root, function (c) {
                    return c instanceof com.intellij.openapi.actionSystem.impl.ActionButton
                        && c.getPresentation().getText() == ${lit(name)};
                });
                if (button == null) throw '$NO_HEADER_BUTTON ' + ${lit(name)};
                var action = button.getAction();
                var event = com.intellij.openapi.actionSystem.AnActionEvent.createEvent(
                    action, com.intellij.ide.DataManager.getInstance().getDataContext(button), button.getPresentation().clone(),
                    'MarginalisSandbox', com.intellij.openapi.actionSystem.ActionUiKind.NONE, null);
                action.update(event);
                String(event.getPresentation().isEnabled())
                """,
            ) == "true"
        }
        return enabled
    }

    /**
     * Presses the ⋮ menu's "Make every open thread live" toggle once its own update enables it (turning it on needs a
     * listening agent).
     */
    fun toggleProjectLive() {
        val begun = System.nanoTime()
        var headerAnsweredAfter: Double? = null
        val enabled = readUntil("the project's live toggle is enabled", read = {
            val state = projectLiveToggle(press = false)
            headerAnsweredAfter = headerAnsweredAfter ?: ((System.nanoTime() - begun) / 1e9)
            state == "enabled"
        }) { it }
        check(enabled) {
            "the project's live toggle stayed disabled: no agent is listening" +
                " (the header first answered after %.1f s)".format(Locale.ROOT, headerAnsweredAfter)
        }
        SandboxUi.awaitActionRan("Make every open thread live", projectLiveToggle(press = true))
    }

    fun isProjectLiveToggleEnabled(): Boolean = projectLiveToggle(press = false) == "enabled"

    private fun projectLiveToggle(press: Boolean): String {
        var outcome = ""
        retryWhileHeaderIsBuilt("no live toggle in the tool window menu") {
            outcome = js(
                MENU + """
                var action = menuAction('ProjectLiveAction');
                var event = com.intellij.openapi.actionSystem.AnActionEvent.createEvent(
                    action, context, action.getTemplatePresentation().clone(),
                    'MarginalisSandbox', com.intellij.openapi.actionSystem.ActionUiKind.NONE, null);
                action.update(event);
                ${if (press) "String(performLater(action, event))" else "String(event.getPresentation().isEnabled() ? 'enabled' : 'disabled')"}
                """,
            )
        }
        return outcome
    }

    /**
     * Picks an entry of the ⋮ menu's Walkthrough Layout submenu through its own action group; `selected = false`
     * clears a ticked toggle, as a click on it does.
     */
    fun chooseWalkthroughLayout(label: String, selected: Boolean = true) {
        val escaped = lit(label)
        retryWhileHeaderIsBuilt("no Walkthrough Layout in the tool window menu") {
            js(
                MENU + """
                var children = menuAction('WalkthroughLayoutMenuAction').getChildActionsOrStubs();
                var picked = null;
                for (var i = 0; i < children.length; i++) if (children[i].getTemplatePresentation().getText() == $escaped) picked = children[i];
                if (picked == null) throw 'no Walkthrough Layout entry ' + $escaped;
                var event = com.intellij.openapi.actionSystem.AnActionEvent.createEvent(
                    picked, context, picked.getTemplatePresentation().clone(), 'MarginalisSandbox',
                    com.intellij.openapi.actionSystem.ActionUiKind.NONE, null);
                picked.setSelected(event, $selected);
                String(true)
                """,
            )
        }
    }

    // Right after a start the header is built a while after the tool window shows; with several sandboxes busy at
    // once that took longer than 15 s. Only a missing header button means "not yet": any other error is the step's.
    private fun retryWhileHeaderIsBuilt(what: String, press: () -> Unit) {
        awaitUntil(what, HEADER_WAIT, Duration.ofSeconds(1), retryOn = { it.message?.contains(NO_HEADER_BUTTON) == true }) {
            press()
            true
        }
    }

    fun walkthroughLayout(): String = js("String(service('dev.marginalis.plugin.store.ProjectWalkthroughLayout').getLayout().name())")

    // --- tree ---------------------------------------------------------------------------------------------------

    data class SectionState(val expanded: Boolean, val full: Boolean, val folded: Boolean)

    /**
     * Per section title: whether its node is expanded, whether everything under it is (`full`), and whether nothing
     * below the section node is (`folded`). JTree reports a node under a collapsed parent as collapsed whatever its
     * own state, so check `folded` with the section itself open ([openSectionOnly]).
     */
    fun sectionsState(): Map<String, SectionState> {
        val raw = obj(
            js(
                TREE + """
                var tree = marginalisTree();
                var root = tree.getModel().getRoot();
                var result = {};
                for (var i = 0; i < root.getChildCount(); i++) {
                    var section = root.getChildAt(i);
                    var full = true;
                    var folded = true;
                    var nodes = section.preorderEnumeration();
                    while (nodes.hasMoreElements()) {
                        var node = nodes.nextElement();
                        if (node.isLeaf()) continue;
                        var open = tree.isExpanded(new javax.swing.tree.TreePath(node.getPath()));
                        if (!open) full = false;
                        if (open && node != section) folded = false;
                    }
                    result[sectionTitle(section)] = {
                        expanded: tree.isExpanded(new javax.swing.tree.TreePath(section.getPath())),
                        full: full,
                        folded: folded
                    };
                }
                String(JSON.stringify(result))
                """,
            ),
        )
        return raw.keySet().associateWith { title ->
            raw.getAsJsonObject(title).let { SectionState(it.get("expanded").asBoolean, it.get("full").asBoolean, it.get("folded").asBoolean) }
        }
    }

    /** Opens just the section node, as a click on its arrow would. */
    fun openSectionOnly(sectionPrefix: String) {
        js(
            TREE + """
            var tree = marginalisTree();
            var root = tree.getModel().getRoot();
            for (var i = 0; i < root.getChildCount(); i++) {
                var section = root.getChildAt(i);
                if (inSection(section, ${lit(sectionPrefix)})) {
                    tree.expandPath(new javax.swing.tree.TreePath(section.getPath()));
                    break;
                }
            }
            String(true)
            """,
        )
    }

    private fun dirNode(sectionPrefix: String, dirName: String) = TREE + """
        var tree = marginalisTree();
        var root = tree.getModel().getRoot();
        var dir = null;
        for (var i = 0; i < root.getChildCount() && dir == null; i++) {
            var section = root.getChildAt(i);
            if (!inSection(section, ${lit(sectionPrefix)})) continue;
            var nodes = section.preorderEnumeration();
            while (nodes.hasMoreElements()) {
                var node = nodes.nextElement();
                var data = node.getUserObject();
                if (data.getClass().getSimpleName() == 'DirNode' && String(data.getName()) == ${lit(dirName)}) { dir = node; break; }
            }
        }
        if (dir == null) throw 'no folder ' + ${lit(dirName)};
        var dirPath = new javax.swing.tree.TreePath(dir.getPath());
        """

    /** Folds a folder node as a click on its arrow would. */
    fun foldDir(sectionPrefix: String, dirName: String) {
        js(dirNode(sectionPrefix, dirName) + "tree.collapsePath(dirPath); String(true)")
    }

    fun dirExpanded(sectionPrefix: String, dirName: String): Boolean =
        js(dirNode(sectionPrefix, dirName) + "String(tree.isExpanded(dirPath))") == "true"

    /** Selects the section node, as a click on its title would. */
    fun selectSection(sectionPrefix: String) {
        js(
            TREE + """
            var tree = marginalisTree();
            var root = tree.getModel().getRoot();
            var found = null;
            for (var i = 0; i < root.getChildCount() && found == null; i++) {
                if (inSection(root.getChildAt(i), ${lit(sectionPrefix)})) found = root.getChildAt(i);
            }
            if (found == null) throw 'no section starting with ' + ${lit(sectionPrefix)};
            tree.setSelectionPath(new javax.swing.tree.TreePath(found.getPath()));
            String(true)
            """,
        )
    }

    fun selectDir(sectionPrefix: String, dirName: String) {
        js(dirNode(sectionPrefix, dirName) + "tree.setSelectionPath(dirPath); String(true)")
    }

    /**
     * Reports a change on some thread, as an agent reply or a step marked read would. The tool window rebuilds its
     * tree on any thread change, so this makes that rebuild happen on cue instead of depending on focus.
     */
    fun pokeAThread() {
        js(
            """
            var threads = store.getThreads().all();
            store.getThreads().notifyChanged(threads.get(threads.size() - 1));
            String(true)
            """,
        )
    }

    /** Step numbers of the thread nodes of the first section whose title starts with `sectionPrefix`, in tree order. */
    fun treeSteps(sectionPrefix: String = ANY_WALKTHROUGH): List<Int> = intList(
        js(
            TREE + """
            var root = marginalisTree().getModel().getRoot();
            var orders = [];
            for (var i = 0; i < root.getChildCount(); i++) {
                var section = root.getChildAt(i);
                if (!inSection(section, ${lit(sectionPrefix)})) continue;
                var nodes = section.preorderEnumeration();
                while (nodes.hasMoreElements()) {
                    var thread = threadOfNode(nodes.nextElement());
                    if (thread != null) orders.push(thread.getOrder() == null ? -1 : thread.getOrder().intValue());
                }
                break;
            }
            String(JSON.stringify(orders))
            """,
        ),
    )

    /** Per walkthrough section title: the prefix each step shows in the tree, e.g. `(1/5)`, in tree order. */
    /** The ids of every thread the tool window's tree holds, folded sections included, each once. */
    fun treeThreadIds(): Set<String> =
        JsonParser.parseString(
            js(
                TREE + """
                var nodes = marginalisTree().getModel().getRoot().preorderEnumeration();
                var ids = {};
                while (nodes.hasMoreElements()) {
                    var thread = threadOfNode(nodes.nextElement());
                    if (thread != null) ids[String(thread.getId())] = true;
                }
                String(JSON.stringify(Object.keys(ids)))
                """,
            ),
        ).asJsonArray.map { it.asString }.toSet()

    fun stepPrefixes(): Map<String, List<String>> {
        val raw = obj(
            js(
                TREE + """
                var root = marginalisTree().getModel().getRoot();
                var result = {};
                for (var i = 0; i < root.getChildCount(); i++) {
                    var section = root.getChildAt(i);
                    var title = sectionTitle(section);
                    if (!section.getUserObject().isWalkthrough()) continue;
                    var prefixes = [];
                    var nodes = section.preorderEnumeration();
                    while (nodes.hasMoreElements()) {
                        var data = nodes.nextElement().getUserObject();
                        if (data.getClass().getSimpleName() == 'ThreadNode') prefixes.push(String(data.getWalkthroughPrefix()));
                    }
                    result[title] = prefixes;
                }
                String(JSON.stringify(result))
                """,
            ),
        )
        return raw.keySet().associateWith { title -> raw.getAsJsonArray(title).map { it.asString } }
    }

    data class SelectedStep(val order: Int?, val thread: String?, val section: String)

    /** The selected tree node: its step number and thread (when it is a thread) and its section title. */
    fun selectedStep(): SelectedStep? {
        val raw = JsonParser.parseString(
            js(
                TREE + """
                var tree = marginalisTree();
                var node = tree.getLastSelectedPathComponent();
                if (node == null) String('null');
                else {
                    var thread = threadOfNode(node);
                    var section = node.getPath().length > 1 ? sectionTitle(node.getPath()[1]) : '';
                    String(JSON.stringify({
                        order: thread == null || thread.getOrder() == null ? null : thread.getOrder().intValue(),
                        thread: thread == null ? null : String(thread.getId()),
                        section: section
                    }));
                }
                """,
            ),
        )
        if (raw.isJsonNull) return null
        val selected = raw.asJsonObject
        return SelectedStep(
            order = selected.get("order")?.takeUnless { it.isJsonNull }?.asInt,
            thread = selected.get("thread")?.takeUnless { it.isJsonNull }?.asString,
            section = selected.get("section").asString,
        )
    }

    /** The selected node as shown: a folder's or file's name, a section's title, `project`, or `step N`. */
    fun selectedNodeName(): String? {
        val raw = JsonParser.parseString(
            js(
                TREE + """
                var node = marginalisTree().getLastSelectedPathComponent();
                if (node == null) String('null');
                else {
                    var data = node.getUserObject();
                    var kind = data.getClass().getSimpleName();
                    if (kind == 'Section') String(JSON.stringify(String(data.getTitle())));
                    else if (kind == 'DirNode' || kind == 'FileNode') String(JSON.stringify(String(data.getName())));
                    else if (kind == 'ProjectNode') String(JSON.stringify('project'));
                    else String(JSON.stringify('step ' + data.getThread().getOrder()));
                }
                """,
            ),
        )
        return if (raw.isJsonNull) null else raw.asString
    }

    /** Selects the step's node in the tree, as a click on it would (no editor navigation). */
    fun selectStep(order: Int, sectionPrefix: String = ANY_WALKTHROUGH) {
        js(
            TREE + """
            var tree = marginalisTree();
            var root = tree.getModel().getRoot();
            var found = null;
            for (var i = 0; i < root.getChildCount() && found == null; i++) {
                var section = root.getChildAt(i);
                if (!inSection(section, ${lit(sectionPrefix)})) continue;
                var nodes = section.preorderEnumeration();
                while (nodes.hasMoreElements()) {
                    var node = nodes.nextElement();
                    var thread = threadOfNode(node);
                    if (thread != null && thread.getOrder() != null && thread.getOrder().intValue() == $order) { found = node; break; }
                }
            }
            if (found == null) throw 'no step $order in a section starting with ' + ${lit(sectionPrefix)};
            var path = new javax.swing.tree.TreePath(found.getPath());
            tree.setSelectionPath(path);
            tree.scrollPathToVisible(path);
            String(true)
            """,
        )
    }

    /** Selects the threads' rows together, as Ctrl+clicks would; each thread's first row in tree order. */
    fun selectThreads(vararg threadIds: String) {
        js(
            TREE + THREAD_ROWS + """
            var tree = marginalisTree();
            var ids = ${lit(threadIds.toList())};
            var paths = [];
            for (var i = 0; i < ids.length; i++) paths.push(threadPath(tree, ids[i]));
            tree.setSelectionPaths(paths);
            String(true)
            """,
        )
    }

    /** The entries of the context menu a right-click on the thread's row opens, keeping a selection that holds it. */
    fun contextMenuOf(threadId: String): List<String> = SandboxUi.stringList(
        js(
            TREE + THREAD_ROWS + """
            var popup = openContextMenu('$threadId');
            var items = [];
            var parts = popup.getComponents();
            for (var i = 0; i < parts.length; i++) if (parts[i] instanceof javax.swing.JMenuItem) items.push(String(parts[i].getText()));
            popup.setVisible(false);
            String(JSON.stringify(items))
            """,
        ),
    )

    /** Right-clicks the thread's row and chooses `item` from its context menu, as a click on the entry would. */
    fun chooseFromContextMenu(threadId: String, item: String) {
        val token = js(
            TREE + THREAD_ROWS + """
            var popup = openContextMenu('$threadId');
            var chosen = null;
            var shown = [];
            var parts = popup.getComponents();
            for (var i = 0; i < parts.length; i++) {
                if (!(parts[i] instanceof javax.swing.JMenuItem)) continue;
                shown.push(String(parts[i].getText()));
                if (String(parts[i].getText()) == ${lit(item)}) chosen = parts[i];
            }
            popup.setVisible(false);
            if (chosen == null) throw 'no ' + ${lit(item)} + ' in the context menu; it shows [' + shown.join(', ') + ']';
            var token = String(java.util.UUID.randomUUID());
            com.intellij.openapi.application.ApplicationManager.getApplication().invokeLater(
                new java.lang.Runnable({ run: function () {
                    var outcome = 'ok';
                    try { chosen.doClick(0); } catch (error) { outcome = 'failed: ' + error; }
                    java.lang.System.getProperties().put('marginalis.sandbox.action.' + token, outcome);
                } }));
            String(token)
            """,
        )
        SandboxUi.awaitActionRan(item, token)
    }

    data class ShapeNode(val kind: String, val name: String?, val steps: List<Int>, val showsFile: Boolean?)

    /** A walkthrough section's direct children: kind, name (folder/file) and step numbers beneath, in tree order. */
    fun guidedShape(sectionPrefix: String = ANY_WALKTHROUGH): List<ShapeNode> =
        JsonParser.parseString(
            js(
                TREE + """
                var root = marginalisTree().getModel().getRoot();
                var shape = [];
                for (var i = 0; i < root.getChildCount(); i++) {
                    var section = root.getChildAt(i);
                    if (!inSection(section, ${lit(sectionPrefix)})) continue;
                    for (var j = 0; j < section.getChildCount(); j++) {
                        var child = section.getChildAt(j);
                        var data = child.getUserObject();
                        var kind = String(data.getClass().getSimpleName());
                        var steps = [];
                        var nodes = child.preorderEnumeration();
                        while (nodes.hasMoreElements()) {
                            var thread = threadOfNode(nodes.nextElement());
                            if (thread != null) steps.push(thread.getOrder().intValue());
                        }
                        var name = (kind == 'DirNode' || kind == 'FileNode') ? String(data.getName()) : null;
                        var showsFile = kind == 'ThreadNode' ? data.getNamesItsFile() : null;
                        shape.push({kind: kind, name: name, steps: steps, showsFile: showsFile});
                    }
                    break;
                }
                String(JSON.stringify(shape))
                """,
            ),
        ).asJsonArray.map { element ->
            val node = element.asJsonObject
            ShapeNode(
                kind = node.get("kind").asString,
                name = node.get("name")?.takeUnless { it.isJsonNull }?.asString,
                steps = node.getAsJsonArray("steps").map { it.asInt },
                showsFile = node.get("showsFile")?.takeUnless { it.isJsonNull }?.asBoolean,
            )
        }

    fun screenshotToolWindow(target: Path) {
        SandboxUi.showToolWindow()
        val xpath = "//div[@class='MarginalisToolWindowPanel' or @javaclass='dev.marginalis.plugin.ui.toolwindow.MarginalisToolWindowPanel']"
        // The robot's hierarchy misses the panel for a moment while the tool window relays out; on the floor IDE in a
        // container that moment ran past 5 s. Longer, the tool window is off screen, which the user would notice.
        val panel = awaitValue("one Marginalis tool window panel on screen", Duration.ofSeconds(20), Duration.ofSeconds(1)) {
            Sandbox.robot.findAll(xpath).singleOrNull()
        }
        Sandbox.robot.screenshot(target, panel)
    }

    private fun intList(raw: String): List<Int> = JsonParser.parseString(raw).asJsonArray.map { it.asInt }
}

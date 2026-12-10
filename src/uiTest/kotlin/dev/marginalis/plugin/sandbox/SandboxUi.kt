package dev.marginalis.plugin.sandbox

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.intellij.remoterobot.fixtures.ComponentFixture
import java.nio.file.Path
import java.time.Duration

/**
 * The user's side of a sandbox scenario, through the real Swing components (a port of `sandbox/sandbox_ui.py`, same
 * JavaScript). Nothing moves the OS mouse or keyboard: buttons are pressed with `doClick()` or their action's
 * `actionPerformed`, text is set on the component, all on the EDT. Reads that have no UI (store state) go through
 * the plugin's own classes, loaded with the plugin's class loader.
 */
object SandboxUi {

    /** The id [pluginLeakAnalysis] gives the old version's class loader, to tell it from the new one's. */
    private const val UNLOADED_ID = "marginalis.sandbox.unloaded"

    private val gson = GsonBuilder().disableHtmlEscaping().create()

    /** `value` as a JavaScript literal, as `json.dumps` writes it into the Python harness's scripts. */
    fun lit(value: Any): String = gson.toJson(value)

    private const val PRELUDE = """
var pluginLoader = com.intellij.ide.plugins.PluginManagerCore
    .getPlugin(com.intellij.openapi.extensions.PluginId.getId('dev.marginalis.plugin')).getPluginClassLoader();
var project = com.intellij.openapi.project.ProjectManager.getInstance().getOpenProjects()[0];
function service(name) { return project.getService(pluginLoader.loadClass(name)); }
var store = service('dev.marginalis.plugin.store.MarginalisStore');
function threadOf(panel) {
    var field = panel.getClass().getDeclaredField('thread');
    field.setAccessible(true);
    return field.get(panel);
}
// The robot's EDT scripts hold no lock, and the IDE then refuses model and caret reads, and caret moves. Take the lock
// around just those calls: around a whole script, opening an editor waits on background reads it holds back. An int
// computed in `read` comes back as a JS double, so callers take `| 0`. `asUser` takes a plain Computable: 2026.2
// renamed the ThrowableComputable overload of WriteIntentReadAction.compute.
function read(compute) {
    return com.intellij.openapi.application.ReadAction.compute(new com.intellij.openapi.util.ThrowableComputable({ compute: compute }));
}
function asUser(run) {
    return com.intellij.openapi.application.WriteIntentReadAction.compute(new com.intellij.openapi.util.Computable({ compute: run }));
}
// An action runs as its own EDT event, with the locks a click gives it. A robot script is a raw EDT event of its own
// and can overtake the application's invokeLater queue on a busy IDE, so the action records under the returned token
// that it ran, for [SandboxUi.awaitActionRan].
function performLater(action, event) {
    var token = String(java.util.UUID.randomUUID());
    com.intellij.openapi.application.ApplicationManager.getApplication().invokeLater(
        new java.lang.Runnable({ run: function () {
            var outcome = 'ok';
            try { action.actionPerformed(event); } catch (error) { outcome = 'failed: ' + error; }
            // A user's click or key press ticks the activity counter that tells toolbars to refresh; calling the action directly does not.
            com.intellij.ide.ActivityTracker.getInstance().inc();
            java.lang.System.getProperties().put('marginalis.sandbox.action.' + token, outcome);
        } }));
    return token;
}
"""

    const val EDITORS = """
function projectFile(path) { return project.getBaseDir().findFileByRelativePath(path); }
function textEditorOf(path) {
    var document = read(function () { return com.intellij.openapi.fileEditor.FileDocumentManager.getInstance().getDocument(projectFile(path)); });
    var editors = com.intellij.openapi.editor.EditorFactory.getInstance().getEditors(document, project);
    for (var i = 0; i < editors.length; i++) {
        if (editors[i].getEditorKind() == com.intellij.openapi.editor.EditorKind.MAIN_EDITOR) return editors[i];
    }
    return null;
}
// A review-style diff editor: its own document (a revision's copy), so it is never the file's document.
// Several diffs may show the same text; only the one on screen counts.
function diffEditorShowing(text) {
    var editors = com.intellij.openapi.editor.EditorFactory.getInstance().getAllEditors();
    for (var i = 0; i < editors.length; i++) {
        if (editors[i].getEditorKind() == com.intellij.openapi.editor.EditorKind.DIFF
            && editors[i].getDocument().getText() == text
            && editors[i].getComponent().isShowing()) return editors[i];
    }
    return null;
}
function threadById(id) { return store.getThreads().byId(id); }
function inlays() { return pluginLoader.loadClass('dev.marginalis.plugin.ui.ThreadInlayManager').getField('INSTANCE').get(null); }
"""

    const val FIND = """
function find(root, test) {
    if (test(root)) return root;
    var children = root.getComponents ? root.getComponents() : [];
    for (var i = 0; i < children.length; i++) {
        var hit = find(children[i], test);
        if (hit != null) return hit;
    }
    return null;
}
"""

    const val MARGIN = """
// The project's Margin tab among its open files (a platform file named Margin), or null while it is closed.
function marginFile() {
    var open = com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project).getOpenFiles();
    for (var i = 0; i < open.length; i++) {
        if (open[i] instanceof com.intellij.testFramework.LightVirtualFile && String(open[i].getName()) == 'Margin') return open[i];
    }
    return null;
}
// Open means its editor exists: a tab opening behind the file in front is selected before that.
function marginTabOpen() {
    var tab = marginFile();
    return tab != null && com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project).getAllEditors(tab).length > 0;
}
function marginPanel() {
    var tab = marginFile();
    if (tab == null) throw 'the Margin tab is not open';
    var editors = com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project).getAllEditors(tab);
    if (editors.length == 0) throw 'the Margin tab is not open';
    var field = editors[0].getClass().getDeclaredField('content');
    field.setAccessible(true);
    return field.get(editors[0]);
}
function fieldOf(object, name) {
    var field = object.getClass().getDeclaredField(name);
    field.setAccessible(true);
    return field.get(object);
}
function projectTab() { return pluginLoader.loadClass('dev.marginalis.plugin.ui.tab.ProjectTab').getField('INSTANCE').get(null); }
"""

    fun js(script: String, component: ComponentFixture? = null): String =
        Sandbox.robot.callJs(PRELUDE + script, edt = true, component = component)

    // --- tool window and editors --------------------------------------------------------------------------------

    /**
     * Shows the Marginalis tool window and returns once it has been on screen for a second. On a busy machine the IDE
     * restores its own tool window layout late and puts the Project view over it; it is then shown again, as a user
     * would click it again.
     */
    fun showToolWindow() {
        var shownSince: Long? = null
        awaitUntil("the Marginalis tool window on screen for a second", Duration.ofSeconds(60), Duration.ofMillis(250)) {
            val shown = js(
                """
                var window = com.intellij.openapi.wm.ToolWindowManager.getInstance(project).getToolWindow('Marginalis');
                if (!window.isVisible()) window.show();
                var component = window.getComponent();
                if (window.isVisible() && component.isShowing() && component.getWidth() < 300) window.stretchWidth(450 - component.getWidth());
                String(window.isVisible() && component.isShowing())
                """,
            ) == "true"
            if (!shown) shownSince = null else if (shownSince == null) shownSince = System.nanoTime()
            shownSince?.let { since -> System.nanoTime() - since >= Duration.ofSeconds(1).toNanos() } ?: false
        }
    }

    fun threadPanel(threadId: String): ComponentFixture =
        awaitValue("a panel on screen shows thread $threadId") {
            Sandbox.robot.findAll("//div[@javaclass='dev.marginalis.plugin.ui.ThreadPanel']")
                .firstOrNull { panel -> js("String(threadOf(component).getId())", panel) == threadId }
        }

    /**
     * Opens the file in front and returns once its editor exists. The blocking open would hold the EDT until then, and
     * with a write pending at that moment the editor never comes (MARG-133's lock cycle): the robot call timed out.
     */
    fun openInEditor(file: String) {
        js(EDITORS + "com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project).requestOpenFile(projectFile('$file')); String(true)")
        val shown = readUntil("$file in front with its editor", Duration.ofSeconds(60), read = { frontEditorState(file) }) { state ->
            state.get("front").asBoolean && state.get("editors").asInt > 0
        }
        check(shown.get("front").asBoolean && shown.get("editors").asInt > 0) { "$file in front with its editor: not within 60s, last $shown" }
    }

    /**
     * Paints [file]'s icon, as an editor tab or the project view does: a file icon stays deferred until something paints
     * it, and only a painted one carries the plugin's badge into the platform's icon caches.
     */
    fun paintFileIcon(file: String) {
        js(
            EDITORS + """
            var icon = com.intellij.util.IconUtil.getIcon(projectFile('$file'), 0, project);
            if (icon instanceof com.intellij.ui.DeferredIcon) read(function () { return icon.evaluate(); });
            String(true)
            """,
        )
    }

    private fun frontEditorState(file: String): JsonObject = obj(
        js(
            EDITORS +
                """
                // By path: a refresh of the project files may replace the file with a new instance while it is open.
                var target = String(projectFile('$file').getPath());
                var manager = com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project);
                var selected = manager.getSelectedFiles();
                var names = [];
                for (var i = 0; i < selected.length; i++) names.push(String(selected[i].getPath()));
                var front = selected.length > 0 && names[0] == target;
                String(JSON.stringify({
                    front: front,
                    editors: front ? manager.getAllEditors(selected[0]).length : 0,
                    selected: names
                }))
                """,
        ),
    )

    fun closeAllEditors() {
        js(
            """
            var manager = com.intellij.openapi.fileEditor.ex.FileEditorManagerEx.getInstanceEx(project);
            manager.closeAllFiles();
            String(true)
            """,
        )
    }

    fun openThreadInDiff(threadId: String, after: String) {
        js(EDITORS + "inlays().open(project, diffEditorShowing(${lit(after)}), threadById('$threadId'), null); String(true)")
    }

    fun openThreadInEditor(threadId: String, file: String) {
        js(EDITORS + "inlays().open(project, textEditorOf('$file'), threadById('$threadId'), null); String(true)")
    }

    /** What the editor area shows in front: `DIFF` for a diff tab, `TEXT:<file>` for a file's own tab. */
    fun selectedEditorKind(): String = js(
        """
        var selected = com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project).getSelectedEditor();
        if (selected == null) String('NONE');
        else if (selected instanceof com.intellij.openapi.fileEditor.TextEditor) String('TEXT:' + selected.getFile().getName());
        else String(selected.getClass().getSimpleName().indexOf('Diff') >= 0 ? 'DIFF' : selected.getClass().getSimpleName())
        """,
    )

    /** Makes files written from outside visible to the IDE; a synchronous refresh on the EDT would need a write-intent lock. */
    fun refreshProjectFiles() {
        Sandbox.pushProject()
        Sandbox.robot.callJs(
            PRELUDE + """
            com.intellij.openapi.vfs.VfsUtil['markDirtyAndRefresh(boolean,boolean,boolean,com.intellij.openapi.vfs.VirtualFile[])'](
                false, true, true, [project.getBaseDir()]);
            String(true)
            """,
            edt = false,
        )
    }

    /** What Navigate › Select In offered: whether its popup listed Marginalis, and the file its context named. */
    data class SelectIn(val offered: Boolean, val file: String)

    /** Navigate › Select In from the file's open editor, choosing Marginalis in its popup when it is listed. */
    fun selectInMarginalisFromEditor(file: String): SelectIn = selectInMarginalis("textEditorOf(${lit(file)})")

    /** As [selectInMarginalisFromEditor], from the review diff editor that shows `after`. */
    fun selectInMarginalisFromDiff(after: String): SelectIn = selectInMarginalis("diffEditorShowing(${lit(after)})")

    private fun selectInMarginalis(editor: String): SelectIn {
        val outcome = js(
            EDITORS + """
            var editor = $editor;
            if (editor == null) throw 'no such editor on screen';
            var selectIn = com.intellij.openapi.actionSystem.ActionManager.getInstance().getAction('SelectIn');
            var event = com.intellij.openapi.actionSystem.AnActionEvent.createEvent(
                selectIn, com.intellij.ide.DataManager.getInstance().getDataContext(editor.getContentComponent()),
                selectIn.getTemplatePresentation().clone(), 'MarginalisSandbox', com.intellij.openapi.actionSystem.ActionUiKind.NONE, null);
            var context = read(function () { return com.intellij.ide.actions.SelectInContextImpl.createContext(event); });
            var targets = com.intellij.ide.SelectInTarget.EP_NAME.getExtensions(project);
            var marginalis = null;
            for (var i = 0; i < targets.length; i++) if (String(targets[i]) == 'Marginalis') marginalis = targets[i];
            if (marginalis == null) throw 'no Marginalis target in Select In';
            var file = String(context.getVirtualFile().getPath());
            var result = 'not offered';
            // `read` hands back a boxed Boolean, and any Java object is truthy in JavaScript, FALSE included.
            if (String(read(function () { return marginalis.canSelect(context); })) == 'true') {
                var token = String(java.util.UUID.randomUUID());
                com.intellij.openapi.application.ApplicationManager.getApplication().invokeLater(
                    new java.lang.Runnable({ run: function () {
                        var outcome = 'ok';
                        try { marginalis.selectIn(context, true); } catch (error) { outcome = 'failed: ' + error; }
                        java.lang.System.getProperties().put('marginalis.sandbox.action.' + token, outcome);
                    } }));
                result = token;
            }
            String(result + '|' + file)
            """,
        )
        val (token, file) = outcome.split('|', limit = 2)
        if (token == "not offered") return SelectIn(offered = false, file = file)
        awaitActionRan("Select In › Marginalis", token)
        return SelectIn(offered = true, file = file)
    }

    /** Moves the keyboard focus into the file's open editor, as a click in its text would. */
    fun focusEditor(file: String) {
        js(
            EDITORS + """
            com.intellij.openapi.wm.IdeFocusManager.getInstance(project).requestFocus(textEditorOf('$file').getContentComponent(), true);
            String(true)
            """,
        )
    }

    /** Puts the caret of the file's open editor on a 1-based line, as a click there would. */
    fun moveCaret(file: String, line: Int) {
        js(
            EDITORS + """
            var editor = textEditorOf('$file');
            asUser(function () { editor.getCaretModel().moveToLogicalPosition(new com.intellij.openapi.editor.LogicalPosition(${line - 1}, 0)); });
            String(true)
            """,
        )
    }

    /**
     * A diff shaped like a PR review: the right side is a copy of `after` that only names `file` as its highlight file.
     * `added` shows a file the change adds (no left side, a one-sided viewer).
     */
    fun openReviewDiff(file: String, before: String, after: String, added: Boolean = false) {
        val left = if (added) "factory.createEmpty()" else "factory.create(project, ${lit(before)}, projectFile(${lit(file)}))"
        js(
            EDITORS + """
            var factory = com.intellij.diff.DiffContentFactory.getInstance();
            var left = $left;
            var right = factory.create(project, ${lit(after)}, projectFile(${lit(file)}));
            var request = new com.intellij.diff.requests.SimpleDiffRequest('Sandbox review diff', left, right, 'base', 'PR');
            com.intellij.diff.DiffManager.getInstance().showDiff(project, request);
            String(true)
            """,
        )
    }

    /** A diff whose right side is the file's own document (a checked-out branch), against `other` on the left. */
    fun openLocalDiff(file: String, other: String) {
        js(
            EDITORS + """
            var factory = com.intellij.diff.DiffContentFactory.getInstance();
            var left = factory.create(project, ${lit(other)}, projectFile(${lit(file)}));
            var right = factory.create(project, projectFile(${lit(file)}));
            var request = new com.intellij.diff.requests.SimpleDiffRequest('Sandbox local diff', left, right, 'other', 'local');
            com.intellij.diff.DiffManager.getInstance().showDiff(project, request);
            String(true)
            """,
        )
    }

    /** 0-based lines of the thread gutter icons in the diff editor showing `after`. */
    fun diffIconLines(after: String): List<Int> =
        JsonParser.parseString(
            js(
                EDITORS + """
                var editor = diffEditorShowing(${lit(after)});
                if (editor == null) throw 'no diff editor shows that text';
                var lines = [];
                var highlighters = editor.getMarkupModel().getAllHighlighters();
                for (var i = 0; i < highlighters.length; i++) {
                    var renderer = highlighters[i].getGutterIconRenderer();
                    if (renderer != null && renderer.getClass().getSimpleName() == 'ThreadGutterIconRenderer') {
                        var offset = highlighters[i].getStartOffset();
                        lines.push(read(function () { return editor.getDocument().getLineNumber(offset); }) | 0);
                    }
                }
                lines.sort(function (a, b) { return a - b; });
                String(JSON.stringify(lines))
                """,
            ),
        ).asJsonArray.map { it.asInt }

    /** 0-based lines of the thread gutter icons in the file's own editor (the document's markers). */
    fun editorIconLines(file: String): List<Int> =
        JsonParser.parseString(
            js(
                EDITORS + """
                var editor = textEditorOf('$file');
                var lines = [];
                var highlighters = editor.getFilteredDocumentMarkupModel().getAllHighlighters();
                for (var i = 0; i < highlighters.length; i++) {
                    var renderer = highlighters[i].getGutterIconRenderer();
                    if (renderer != null && renderer.getClass().getSimpleName() == 'ThreadGutterIconRenderer') {
                        var offset = highlighters[i].getStartOffset();
                        lines.push(read(function () { return editor.getDocument().getLineNumber(offset); }) | 0);
                    }
                }
                lines.sort(function (a, b) { return a - b; });
                String(JSON.stringify(lines))
                """,
            ),
        ).asJsonArray.map { it.asInt }

    /** Clicks the thread gutter icon on 0-based `line` of the file's editor: the icon's own click action runs. */
    fun clickThreadIcon(file: String, line: Int) {
        val token = js(
            EDITORS + """
            var editor = textEditorOf('$file');
            var highlighters = editor.getFilteredDocumentMarkupModel().getAllHighlighters();
            var renderer = null;
            for (var i = 0; i < highlighters.length && renderer == null; i++) {
                var candidate = highlighters[i].getGutterIconRenderer();
                var offset = highlighters[i].getStartOffset();
                if (candidate != null && candidate.getClass().getSimpleName() == 'ThreadGutterIconRenderer'
                    && read(function () { return editor.getDocument().getLineNumber(offset); }) == $line) renderer = candidate;
            }
            if (renderer == null) throw 'no thread icon on line $line of $file';
            var action = renderer.getClickAction();
            var context = com.intellij.openapi.actionSystem.impl.SimpleDataContext.builder()
                .add(com.intellij.openapi.actionSystem.CommonDataKeys.EDITOR, editor)
                .add(com.intellij.openapi.actionSystem.CommonDataKeys.PROJECT, project)
                .build();
            var event = com.intellij.openapi.actionSystem.AnActionEvent.createEvent(
                action, context, action.getTemplatePresentation().clone(),
                'MarginalisSandbox', com.intellij.openapi.actionSystem.ActionUiKind.NONE, null);
            String(performLater(action, event))
            """,
        )
        awaitActionRan("open the thread from its gutter icon", token)
    }

    /** Puts 0-based `topLine` at the top of the file's editor, without animation. */
    fun scrollEditorTo(file: String, topLine: Int) {
        js(
            EDITORS + """
            var editor = textEditorOf('$file');
            var scrolling = editor.getScrollingModel();
            scrolling.disableAnimation();
            scrolling.scrollVertically(editor.logicalPositionToXY(new com.intellij.openapi.editor.LogicalPosition($topLine, 0)).y);
            scrolling.enableAnimation();
            String(true)
            """,
        )
    }

    /** 0-based line shown at (x, y) of the editor's viewport. */
    fun lineUnderPoint(file: String, x: Int, y: Int): Int = js(
        EDITORS + """
        var editor = textEditorOf('$file');
        var area = editor.getScrollingModel().getVisibleArea();
        String(editor.xyToLogicalPosition(new java.awt.Point(area.x + $x, area.y + $y)).line)
        """,
    ).toInt()

    /** Ctrl+mouse wheel over (x, y) of the editor's viewport, as one event dispatched in the IDE (negative = zoom in). */
    fun ctrlWheelZoom(file: String, x: Int, y: Int, notches: Int = -2) {
        js(
            EDITORS + """
            com.intellij.openapi.editor.ex.EditorSettingsExternalizable.getInstance().setWheelFontChangeEnabled(true);
            var pane = textEditorOf('$file').getScrollPane();
            var point = javax.swing.SwingUtilities.convertPoint(pane.getViewport(), $x, $y, pane);
            pane.dispatchEvent(new java.awt.event.MouseWheelEvent(pane, java.awt.event.MouseEvent.MOUSE_WHEEL,
                java.lang.System.currentTimeMillis(), java.awt.event.InputEvent.CTRL_DOWN_MASK, point.x, point.y, 0, false,
                java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, $notches));
            String(true)
            """,
        )
    }

    fun editorFontSize(file: String): Float = js(EDITORS + "String(textEditorOf('$file').getColorsScheme().getEditorFontSize2D())").toFloat()

    fun threadIdsOpenInDiff(after: String): List<String> = stringList(
        js(
            EDITORS + FIND + """
            var editor = diffEditorShowing(${lit(after)});
            var ids = [];
            function collect(c) {
                if (c.getClass().getName() == 'dev.marginalis.plugin.ui.ThreadPanel') ids.push(String(threadOf(c).getId()));
                var children = c.getComponents ? c.getComponents() : [];
                for (var i = 0; i < children.length; i++) collect(children[i]);
            }
            collect(editor.getContentComponent());
            String(JSON.stringify(ids))
            """,
        ),
    )

    // --- an open thread panel -----------------------------------------------------------------------------------

    /**
     * Runs a button of the thread header (e.g. "Next Step") with that button's own data context. A missing button fails
     * with what the panel shows, whether it is on screen, and how many panels show the thread.
     */
    fun pressPanelAction(threadId: String, text: String) {
        val escaped = lit(text)
        val token = try {
            // A new panel's header shows no buttons until the toolbar's first update, which a busy IDE runs late.
            awaitValue("panel button $text of thread $threadId", retryOn = { error -> "no panel button" in error.message.orEmpty() }) {
                js(
                    FIND + """
                    var button = find(component, function (c) {
                        return c instanceof com.intellij.openapi.actionSystem.impl.ActionButton
                            && c.getPresentation().getText() == $escaped;
                    });
                    if (button == null) {
                        var shown = [];
                        find(component, function (c) {
                            if (c instanceof com.intellij.openapi.actionSystem.impl.ActionButton) shown.push(String(c.getPresentation().getText()));
                            return false;
                        });
                        throw 'no panel button ' + $escaped + '; the panel is ' + (component.isShowing() ? '' : 'not ')
                            + 'on screen and shows [' + shown.join(', ') + ']';
                    }
                    var action = button.getAction();
                    var event = com.intellij.openapi.actionSystem.AnActionEvent.createEvent(
                        action, com.intellij.ide.DataManager.getInstance().getDataContext(button), button.getPresentation().clone(),
                        'MarginalisSandbox', com.intellij.openapi.actionSystem.ActionUiKind.NONE, null);
                    String(performLater(action, event))
                    """,
                    threadPanel(threadId),
                )
            }
        } catch (error: Exception) {
            val panels = Sandbox.robot.findAll("//div[@javaclass='dev.marginalis.plugin.ui.ThreadPanel']")
                .count { panel -> js("String(threadOf(component).getId())", panel) == threadId }
            throw IllegalStateException("${error.message}; panels showing thread $threadId: $panels", error)
        }
        awaitActionRan(text, token)
    }

    /** Waits until the action [performLater] queued under `token` has run; an action that threw fails the step. */
    fun awaitActionRan(name: String, token: String, timeout: Duration = Duration.ofSeconds(30)) {
        val key = "'marginalis.sandbox.action.$token'"
        // Without the prelude: it looks the plugin up, and a plugin update runs while no Marginalis is loaded.
        val outcome = awaitValue("the $name action ran", timeout) {
            Sandbox.robot.callJs("var outcome = java.lang.System.getProperties().remove($key); String(outcome == null ? '' : outcome)", edt = true)
                .takeIf { it.isNotEmpty() }
        }
        check(outcome == "ok") { "the $name action $outcome" }
    }

    /** Presses the thread header's own ⚡ ("Live: …" when on, "Go Live: …" when off) with its Swing `click()`. */
    /**
     * Presses the thread header's Live toggle once its own update enables it (live needs the agent waiting): the
     * toolbar repaints its text asynchronously, so the button is found by its action, not by what it last showed.
     */
    fun toggleThreadLive(threadId: String) {
        val enabled = readUntil("the Live toggle of $threadId turns on", read = { liveToggle(threadId, press = false) == "enabled" }) { it }
        check(enabled) { "the Live toggle of $threadId stayed off: no agent it could go live with is waiting" }
        awaitActionRan("Live", liveToggle(threadId, press = true))
    }

    private fun liveToggle(threadId: String, press: Boolean): String = js(
        FIND + """
        var button = find(component, function (c) {
            return c instanceof com.intellij.openapi.actionSystem.impl.ActionButton
                && c.getAction().getClass().getName().indexOf('liveAction') >= 0;
        });
        if (button == null) throw 'no Live toggle in the thread header';
        var action = button.getAction();
        var event = com.intellij.openapi.actionSystem.AnActionEvent.createEvent(
            action, com.intellij.ide.DataManager.getInstance().getDataContext(button), button.getPresentation().clone(),
            'MarginalisSandbox', com.intellij.openapi.actionSystem.ActionUiKind.NONE, null);
        action.update(event);
        ${if (press) "String(performLater(action, event))" else "String(event.getPresentation().isEnabled() ? 'enabled' : 'disabled')"}
        """,
        threadPanel(threadId),
    )

    fun projectLive(): Boolean = js("String(store.isProjectLive())") == "true"

    fun isLive(threadId: String): Boolean = js("String(store.isLive(store.getThreads().byId('$threadId')))") == "true"

    /**
     * Marks the whole thread read, as its panel does once on screen. The panel only marks read while the IDE is the
     * active app, which the sandbox window on another desktop is not.
     */
    fun userReads(threadId: String) {
        js(
            """
            var thread = store.getThreads().byId('$threadId');
            thread.markReadByUser(thread.getMessages());
            store.getThreads().notifyChanged(thread);
            String(true)
            """,
        )
    }

    data class MessagePane(
        val table: Boolean,
        val strike: Boolean,
        val width: Int,
        val viewportWidth: Int,
        val horizontalPolicy: Int,
        val horizontalBarVisible: Boolean,
    )

    /** Every rendered message pane in the thread's panel: what its HTML holds and how it sits in a scroll pane. */
    fun messagePanes(threadId: String): List<MessagePane> =
        JsonParser.parseString(
            js(
                """
                var panes = [];
                function collect(c) {
                    if (c instanceof javax.swing.JEditorPane) {
                        var html = String(c.getText());
                        var viewport = javax.swing.SwingUtilities.getAncestorOfClass(javax.swing.JViewport, c);
                        var scroll = javax.swing.SwingUtilities.getAncestorOfClass(javax.swing.JScrollPane, c);
                        panes.push({
                            table: html.indexOf('<table') >= 0,
                            strike: html.indexOf('<s>') >= 0,
                            width: c.getWidth(),
                            viewportWidth: viewport == null ? -1 : viewport.getExtentSize().width,
                            horizontalPolicy: scroll == null ? -1 : scroll.getHorizontalScrollBarPolicy(),
                            horizontalBarVisible: scroll != null && scroll.getHorizontalScrollBar().isVisible()
                        });
                    }
                    var children = c.getComponents ? c.getComponents() : [];
                    for (var i = 0; i < children.length; i++) collect(children[i]);
                }
                collect(component);
                String(JSON.stringify(panes))
                """,
                threadPanel(threadId),
            ),
        ).asJsonArray.map { element ->
            val pane = element.asJsonObject
            MessagePane(
                table = pane.get("table").asBoolean,
                strike = pane.get("strike").asBoolean,
                width = pane.get("width").asInt,
                viewportWidth = pane.get("viewportWidth").asInt,
                horizontalPolicy = pane.get("horizontalPolicy").asInt,
                horizontalBarVisible = pane.get("horizontalBarVisible").asBoolean,
            )
        }

    /** Edits the file's document as typing does: one undoable command, through the editor's document. */
    // From a background call: the robot's own EDT script is a raw Swing event, which TransactionGuard holds write-unsafe.
    // Its report is only logged as a rule, but an IDE whose logger still is the bootstrap DefaultLogger throws it.
    private fun editDocument(file: String, change: String) {
        Sandbox.robot.callJs(
            PRELUDE + EDITORS + """
            com.intellij.openapi.application.ApplicationManager.getApplication().invokeAndWait(new java.lang.Runnable({ run: function () {
                var document = textEditorOf('$file').getDocument();
                com.intellij.openapi.command.WriteCommandAction.runWriteCommandAction(project, new java.lang.Runnable({ run: function () {
                    $change
                } }));
            } }), com.intellij.openapi.application.ModalityState.nonModal());
            String(true)
            """,
            edt = false,
        )
    }

    /** Inserts `text` (ending in a line break) before 1-based `line`. */
    fun insertBeforeLine(file: String, line: Int, text: String) =
        editDocument(file, "document.insertString(document.getLineStartOffset(${line - 1}), ${lit(text)});")

    /** Erases 1-based `line` together with the line break before it, so nothing of the line is left. */
    fun eraseLine(file: String, line: Int) =
        editDocument(file, "document.deleteString(document.getLineEndOffset(${line - 2}), document.getLineEndOffset(${line - 1}));")

    /** Replaces the whole text, as a rewrite of the file does. */
    fun rewriteFile(file: String, text: String) = editDocument(file, "document.setText(${lit(text)});")

    /** 1-based `line` of the file as the IDE's document holds it, open in an editor or not. */
    fun lineText(file: String, line: Int): String = js(
        EDITORS + """
        String(read(function () {
            var document = com.intellij.openapi.fileEditor.FileDocumentManager.getInstance().getDocument(projectFile('$file'));
            return document.getText(new com.intellij.openapi.util.TextRange(
                document.getLineStartOffset(${line - 1}), document.getLineEndOffset(${line - 1})));
        }))
        """,
    )

    /** The document's text as the editor holds it now. */
    fun documentText(file: String): String = js(EDITORS + "String(read(function () { return textEditorOf('$file').getDocument().getText(); }))")

    /** Runs a plugin action in the file's editor, as its context menu or shortcut does there. */
    fun runEditorAction(file: String, actionId: String) {
        val token = js(
            EDITORS + """
            var editor = textEditorOf('$file');
            var action = com.intellij.openapi.actionSystem.ActionManager.getInstance().getAction(${lit(actionId)});
            if (action == null) throw 'no action ' + ${lit(actionId)};
            var context = com.intellij.openapi.actionSystem.impl.SimpleDataContext.builder()
                .add(com.intellij.openapi.actionSystem.CommonDataKeys.EDITOR, editor)
                .add(com.intellij.openapi.actionSystem.CommonDataKeys.PROJECT, project)
                .add(com.intellij.openapi.actionSystem.CommonDataKeys.VIRTUAL_FILE, projectFile('$file'))
                .build();
            var event = com.intellij.openapi.actionSystem.AnActionEvent.createEvent(
                action, context, action.getTemplatePresentation().clone(),
                'EditorPopup', com.intellij.openapi.actionSystem.ActionUiKind.POPUP, null);
            action.update(event);
            if (!event.getPresentation().isEnabledAndVisible()) throw 'action ' + ${lit(actionId)} + ' is off in ' + '$file';
            String(performLater(action, event))
            """,
        )
        awaitActionRan(actionId, token)
    }

    /** Selects `text` on 1-based `line` of the file's editor, the caret at its end, as a drag over it would. */
    fun selectText(file: String, line: Int, text: String) {
        js(
            EDITORS + """
            var editor = textEditorOf('$file');
            var document = editor.getDocument();
            var start = read(function () { return document.getLineStartOffset(${line - 1}); });
            var lineText = read(function () { return document.getText(new com.intellij.openapi.util.TextRange(start, document.getLineEndOffset(${line - 1}))); });
            var column = lineText.indexOf(${lit(text)});
            if (column < 0) throw 'no ' + ${lit(text)} + ' on line $line of $file';
            asUser(function () {
                editor.getCaretModel().moveToOffset(start + column + ${text.length});
                editor.getSelectionModel().setSelection(start + column, start + column + ${text.length});
            });
            String(true)
            """,
        )
    }

    /** The thread of the draft panel on screen: a panel whose thread the store does not hold yet. */
    fun openDraftId(): String =
        awaitValue("a draft panel on screen") {
            Sandbox.robot.findAll("//div[@javaclass='dev.marginalis.plugin.ui.ThreadPanel']")
                .map { panel -> js("String(threadOf(component).getId())", panel) }
                .firstOrNull { id -> js("String(store.getThreads().byId('$id') == null)") == "true" }
        }

    /** Types the body into an open draft's composer and presses its send button. */
    fun userSubmitsDraft(threadId: String, body: String) {
        val panel = threadPanel(threadId)
        // A new draft's panel shows before it opens its composer, once its inlay is attached.
        awaitUntil("the draft's composer is open") {
            js(FIND + "String(find(component, function (c) { return c instanceof com.intellij.ui.EditorTextField; }) != null)", panel) == "true"
        }
        js(
            FIND + """
            var area = find(component, function (c) { return c instanceof com.intellij.ui.EditorTextField; });
            if (area == null) throw 'no composer in the draft';
            area.setText(${lit(body)});
            var send = find(component, function (c) { return c instanceof com.intellij.ui.components.JBOptionButton; });
            send.doClick();
            String(true)
            """,
            panel,
        )
    }

    /** Presses the thread's real "Agree" link, which replies "Agreed." to the agent's latest word. */
    fun userAgrees(threadId: String) {
        js(
            FIND + """
            var link = find(component, function (c) {
                return c instanceof com.intellij.ui.components.ActionLink && c.getText() == 'Agree';
            });
            if (link == null || !link.isVisible()) throw 'no Agree link on the thread: nothing to agree with';
            link.doClick();
            String(true)
            """,
            threadPanel(threadId),
        )
    }

    /** Opens the composer with the real "Reply…" link, types the body into it and presses the send button. */
    fun userReplies(threadId: String, body: String) {
        js(
            FIND + """
            var link = find(component, function (c) {
                return c instanceof com.intellij.ui.components.ActionLink && c.getText() == 'Reply…';
            });
            link.doClick();
            var area = find(component, function (c) { return c instanceof com.intellij.ui.EditorTextField; });
            area.setText(${lit(body)});
            var send = find(component, function (c) { return c instanceof com.intellij.ui.components.JBOptionButton; });
            send.doClick();
            String(true)
            """,
            threadPanel(threadId),
        )
    }

    data class PanelView(val texts: List<String>, val height: Int, val preferredHeight: Int, val valid: Boolean, val showing: Boolean)

    /**
     * What the thread's open panel shows: the plain text of each rendered message, and whether its bounds keep up
     * with what it would need (an inlay that does not grow hides the last message below its edge).
     */
    fun panelView(threadId: String): PanelView {
        val view = obj(
            js(
                """
                var texts = [];
                function collect(c) {
                    if (c instanceof javax.swing.JEditorPane && !c.isEditable()) {
                        var doc = c.getDocument();
                        texts.push(String(doc.getText(0, doc.getLength())).trim());
                    }
                    var children = c.getComponents ? c.getComponents() : [];
                    for (var i = 0; i < children.length; i++) collect(children[i]);
                }
                collect(component);
                String(JSON.stringify({
                    texts: texts,
                    height: component.getHeight(),
                    preferredHeight: component.getPreferredSize().height,
                    valid: component.isValid(),
                    showing: component.isShowing()
                }))
                """,
                threadPanel(threadId),
            ),
        )
        return PanelView(
            texts = view.getAsJsonArray("texts").map { it.asString },
            height = view.get("height").asInt,
            preferredHeight = view.get("preferredHeight").asInt,
            valid = view.get("valid").asBoolean,
            showing = view.get("showing").asBoolean,
        )
    }

    // --- long threads -------------------------------------------------------------------------------------------

    private const val MESSAGES = """
function folded(c) { return c.getClass().getName() == 'dev.marginalis.plugin.ui.FoldedMessageRow'; }
function paneText(pane) { var doc = pane.getDocument(); return String(doc.getText(0, doc.getLength())).trim(); }
function messagePane(root, opening) {
    return find(root, function (c) {
        return c instanceof javax.swing.JEditorPane && !c.isEditable() && paneText(c).indexOf(opening) == 0;
    });
}
"""

    /** The opening lines of the thread's folded messages, top to bottom (a stacked run shows none). */
    fun foldedLines(threadId: String): List<String> = stringList(
        js(
            FIND + MESSAGES + """
            var lines = [];
            find(component, function (c) {
                if (folded(c) && c.isVisible()) lines.push(String(c.getOpeningLine()));
                return false;
            });
            String(JSON.stringify(lines))
            """,
            threadPanel(threadId),
        ),
    )

    /** The links that reveal a stacked run of folded messages, e.g. "Show 4 more messages". */
    fun stackLinks(threadId: String): List<String> = stringList(
        js(
            FIND + """
            var links = [];
            find(component, function (c) {
                if (c instanceof com.intellij.ui.components.ActionLink && c.isVisible() && /more messages?$/.test(String(c.getText())))
                    links.push(String(c.getText()));
                return false;
            });
            String(JSON.stringify(links))
            """,
            threadPanel(threadId),
        ),
    )

    /** Clicks the arrow beside the message that starts with [opening]: folds it when open, opens it when folded. */
    fun toggleMessage(threadId: String, opening: String) {
        js(
            FIND + MESSAGES + """
            function textAround(toggle) {
                for (var c = toggle.getParent(); c != null; c = c.getParent()) {
                    if (folded(c)) return String(c.getOpeningLine());
                    var pane = find(c, function (p) { return p instanceof javax.swing.JEditorPane && !p.isEditable(); });
                    if (pane != null) return paneText(pane);
                }
                return '';
            }
            var toggle = find(component, function (c) {
                var name = c.getAccessibleContext() == null ? '' : String(c.getAccessibleContext().getAccessibleName());
                return c instanceof com.intellij.ui.components.ActionLink && c.isVisible()
                    && (name == 'Fold Message' || name == 'Expand Message') && textAround(c).indexOf(${lit(opening)}) == 0;
            });
            if (toggle == null) throw 'no fold arrow beside ' + ${lit(opening)};
            toggle.doClick();
            String(true)
            """,
            threadPanel(threadId),
        )
    }

    /** Scrolls the file's editor so the thread's open message that starts with [opening] sits near the top of the view. */
    fun scrollEditorToMessage(file: String, threadId: String, opening: String) {
        js(
            EDITORS + FIND + MESSAGES + """
            var editor = textEditorOf('$file');
            var pane = messagePane(component, ${lit(opening)});
            if (pane == null) throw 'no open message starts with ' + ${lit(opening)};
            var scrolling = editor.getScrollingModel();
            scrolling.disableAnimation();
            scrolling.scrollVertically(javax.swing.SwingUtilities.convertPoint(pane, 0, 0, editor.getContentComponent()).y - 40);
            scrolling.enableAnimation();
            String(true)
            """,
            threadPanel(threadId),
        )
    }

    /** Scrolls the file's editor so the bottom of the thread's panel sits at the bottom of the view. */
    fun scrollEditorToThreadEnd(file: String, threadId: String) {
        js(
            EDITORS + """
            var editor = textEditorOf('$file');
            var scrolling = editor.getScrollingModel();
            var bottom = javax.swing.SwingUtilities.convertPoint(component, 0, component.getHeight(), editor.getContentComponent()).y;
            scrolling.disableAnimation();
            scrolling.scrollVertically(Math.max(0, bottom - scrolling.getVisibleArea().height));
            scrolling.enableAnimation();
            String(true)
            """,
            threadPanel(threadId),
        )
    }

    /** Whether the file's editor scrolls a page past its last line (Settings → Editor → virtual space at file bottom). */
    fun editorShowsPageAtBottom(file: String): Boolean =
        js(EDITORS + "String(textEditorOf('$file').getSettings().isAdditionalPageAtBottom())") == "true"

    /** Scrolls the file's editor down as far as it goes. */
    fun scrollEditorToBottom(file: String) {
        js(
            EDITORS + """
            var editor = textEditorOf('$file');
            var scrolling = editor.getScrollingModel();
            scrolling.disableAnimation();
            scrolling.scrollVertically(editor.getContentComponent().getHeight());
            scrolling.enableAnimation();
            String(true)
            """,
        )
    }

    private const val GRIP = """
function grip(panel) {
    return find(panel, function (c) { return c.getName() == 'marginalis.widenPanel'; });
}
"""

    /**
     * Drags the thread panel's right edge by [by] pixels: a press at the inner end of the strip that takes the drag
     * (the farthest from the edge it reaches), a drag and a release, sent to the strip as Swing events.
     */
    fun dragPanelRightEdge(threadId: String, by: Int) {
        js(
            FIND + GRIP + """
            var strip = grip(component);
            if (strip == null) throw 'the panel has no strip to widen it by';
            function mouse(id, x) {
                strip.dispatchEvent(new java.awt.event.MouseEvent(strip, id, java.lang.System.currentTimeMillis(),
                    java.awt.event.InputEvent.BUTTON1_DOWN_MASK, x, 10, 1, false, java.awt.event.MouseEvent.BUTTON1));
            }
            mouse(java.awt.event.MouseEvent.MOUSE_PRESSED, 0);
            mouse(java.awt.event.MouseEvent.MOUSE_DRAGGED, $by);
            mouse(java.awt.event.MouseEvent.MOUSE_RELEASED, $by);
            String(true)
            """,
            threadPanel(threadId),
        )
    }

    /**
     * How wide the thread's panel is in the file's editor: its width, where its right edge sits in the editor's visible
     * width, the widest message pane, whether the editor shows a sideways scroll bar, and the strip that takes the drag:
     * how wide it is, how far its outer end stays from the panel's right edge, and whether it runs the panel's height.
     */
    data class PanelWidth(
        val panelWidth: Int,
        val panelRight: Int,
        val visibleWidth: Int,
        val widestMessage: Int,
        val editorScrollsSideways: Boolean,
        val gripWidth: Int,
        val gripGapToEdge: Int,
        val gripFullHeight: Boolean,
    )

    fun panelWidthInEditor(file: String, threadId: String): PanelWidth {
        val width = obj(
            js(
                EDITORS + FIND + GRIP + """
                var editor = textEditorOf('$file');
                var content = editor.getContentComponent();
                var visible = editor.getScrollingModel().getVisibleArea();
                var strip = grip(component);
                var stripBounds = strip == null ? null : javax.swing.SwingUtilities.convertRectangle(strip.getParent(), strip.getBounds(), component);
                var insets = component.getInsets();
                var widest = 0;
                function collect(c) {
                    if (c instanceof javax.swing.JEditorPane && !c.isEditable()) widest = Math.max(widest, c.getWidth());
                    var children = c.getComponents ? c.getComponents() : [];
                    for (var i = 0; i < children.length; i++) collect(children[i]);
                }
                collect(component);
                var left = javax.swing.SwingUtilities.convertPoint(component, 0, 0, content).x - visible.x;
                String(JSON.stringify({
                    panelWidth: component.getWidth(),
                    panelRight: left + component.getWidth(),
                    visibleWidth: visible.width,
                    widestMessage: widest,
                    sideways: editor.getScrollPane().getHorizontalScrollBar().isVisible(),
                    gripWidth: stripBounds == null ? 0 : stripBounds.width,
                    gripGapToEdge: stripBounds == null ? -1 : component.getWidth() - stripBounds.x - stripBounds.width,
                    gripFullHeight: stripBounds != null && stripBounds.height == component.getHeight() - insets.top - insets.bottom
                }))
                """,
                threadPanel(threadId),
            ),
        )
        return PanelWidth(
            width.get("panelWidth").asInt,
            width.get("panelRight").asInt,
            width.get("visibleWidth").asInt,
            width.get("widestMessage").asInt,
            width.get("sideways").asBoolean,
            width.get("gripWidth").asInt,
            width.get("gripGapToEdge").asInt,
            width.get("gripFullHeight").asBoolean,
        )
    }

    data class PanelInView(val panelTop: Int, val panelBottom: Int, val replyLinkBottom: Int, val viewHeight: Int)

    /** Where the thread's panel and its `Reply…` link sit, in pixels from the top of the file's editor view. */
    fun panelInView(file: String, threadId: String): PanelInView {
        val view = obj(
            js(
                EDITORS + FIND + """
                var editor = textEditorOf('$file');
                var content = editor.getContentComponent();
                var visible = editor.getScrollingModel().getVisibleArea();
                var link = find(component, function (c) {
                    return c instanceof com.intellij.ui.components.ActionLink && c.getText() == 'Reply…';
                });
                if (link == null) throw 'the panel shows no Reply… link';
                var top = javax.swing.SwingUtilities.convertPoint(component, 0, 0, content).y - visible.y;
                String(JSON.stringify({
                    panelTop: top,
                    panelBottom: top + component.getHeight(),
                    replyLinkBottom: javax.swing.SwingUtilities.convertPoint(link, 0, link.getHeight(), content).y - visible.y,
                    viewHeight: visible.height
                }))
                """,
                threadPanel(threadId),
            ),
        )
        return PanelInView(
            view.get("panelTop").asInt,
            view.get("panelBottom").asInt,
            view.get("replyLinkBottom").asInt,
            view.get("viewHeight").asInt,
        )
    }

    data class ThreadInView(val messageTop: Int, val panelBottom: Int, val viewHeight: Int)

    /**
     * Where the thread's open message that starts with [opening] and the panel's bottom edge sit, in pixels from the top
     * of the file's editor view.
     */
    fun threadInView(file: String, threadId: String, opening: String): ThreadInView {
        val view = obj(
            js(
                EDITORS + FIND + MESSAGES + """
                var editor = textEditorOf('$file');
                var content = editor.getContentComponent();
                var visible = editor.getScrollingModel().getVisibleArea();
                var pane = messagePane(component, ${lit(opening)});
                if (pane == null) throw 'no open message starts with ' + ${lit(opening)};
                String(JSON.stringify({
                    messageTop: javax.swing.SwingUtilities.convertPoint(pane, 0, 0, content).y - visible.y,
                    panelBottom: javax.swing.SwingUtilities.convertPoint(component, 0, component.getHeight(), content).y - visible.y,
                    viewHeight: visible.height
                }))
                """,
                threadPanel(threadId),
            ),
        )
        return ThreadInView(view.get("messageTop").asInt, view.get("panelBottom").asInt, view.get("viewHeight").asInt)
    }

    /** Sets Settings → Marginalis → how long threads open, by its stored name (e.g. `FOLD_NOTHING`). */
    fun chooseLongThreadFolding(stored: String) {
        js(
            """
            var settings = com.intellij.openapi.application.ApplicationManager.getApplication()
                .getService(pluginLoader.loadClass('dev.marginalis.plugin.settings.MarginalisSettings'));
            var choice = pluginLoader.loadClass('dev.marginalis.core.LongThreadFolding').getField(${lit(stored)}).get(null);
            settings.setLongThreadFolding(choice);
            String(true)
            """,
        )
    }

    data class WordBox(val top: Double, val bottom: Double, val paneTop: Double)

    data class WordBoxes(val boxes: Map<String, WordBox>, val html: String?) {
        operator fun get(word: String): WordBox = boxes[word] ?: error("$word is not laid out in the thread: $this")
    }

    /**
     * Where each word's first letter is laid out in its rendered message pane, in pane pixels (`paneTop` = the
     * pane's top inset), plus `html` of the pane holding the first word.
     */
    fun wordBoxes(threadId: String, words: List<String>): WordBoxes {
        val raw = obj(
            js(
                """
                var words = ${lit(words)};
                var result = {};
                function collect(c) {
                    if (c instanceof javax.swing.JEditorPane) {
                        var document = c.getDocument();
                        var text = String(document.getText(0, document.getLength()));
                        for (var i = 0; i < words.length; i++) {
                            var at = text.indexOf(words[i]);
                            if (at < 0 || result[words[i]]) continue;
                            var box = c.modelToView2D(at);
                            result[words[i]] = { top: box.getY(), bottom: box.getY() + box.getHeight(), paneTop: c.getInsets().top };
                            if (i == 0) result.html = String(c.getText());
                        }
                    }
                    var children = c.getComponents ? c.getComponents() : [];
                    for (var j = 0; j < children.length; j++) collect(children[j]);
                }
                collect(component);
                String(JSON.stringify(result))
                """,
                threadPanel(threadId),
            ),
        )
        val boxes = words.filter { raw.has(it) }.associateWith { word ->
            raw.getAsJsonObject(word).let { WordBox(it.get("top").asDouble, it.get("bottom").asDouble, it.get("paneTop").asDouble) }
        }
        return WordBoxes(boxes, raw.get("html")?.asString)
    }

    fun screenshotThread(threadId: String, target: Path) {
        Sandbox.robot.screenshot(target, threadPanel(threadId))
    }

    fun screenshotFrame(target: Path) {
        Sandbox.robot.screenshot(target, awaitValue("the IDE frame on screen") { Sandbox.robot.findAll("//div[@class='IdeFrameImpl']").singleOrNull() })
    }

    // --- the plugin itself --------------------------------------------------------------------------------------

    /** The Marginalis version the IDE has loaded, or `none`. */
    fun pluginVersion(): String = Sandbox.robot.callJs(
        """
        var plugin = com.intellij.ide.plugins.PluginManagerCore.getPlugin(com.intellij.openapi.extensions.PluginId.getId('dev.marginalis.plugin'));
        String(plugin == null ? 'none' : plugin.getVersion())
        """,
        edt = true,
    )

    /** The IDE's clock in its log's timestamp format, to read the log entries written after this moment. */
    fun ideLogClock(): String = Sandbox.robot.callJs(
        "String(new java.text.SimpleDateFormat('yyyy-MM-dd HH:mm:ss,SSS').format(new java.util.Date()))",
        edt = false,
    )

    /** Keeps a weak reference to the loaded Marginalis's class loader, for [pluginLoaderReleased] after an update. */
    fun rememberPluginLoader() {
        Sandbox.robot.callJs(
            """
            var plugin = com.intellij.ide.plugins.PluginManagerCore.getPlugin(com.intellij.openapi.extensions.PluginId.getId('dev.marginalis.plugin'));
            java.lang.System.getProperties().put('marginalis.sandbox.loader', new java.lang.ref.WeakReference(plugin.getPluginClassLoader()));
            String(true)
            """,
            edt = false,
        )
    }

    /** Whether the class loader [rememberPluginLoader] saw is gone after a garbage collection. */
    fun pluginLoaderReleased(): Boolean = Sandbox.robot.callJs(
        """
        java.lang.System.gc();
        String(java.lang.System.getProperties().get('marginalis.sandbox.loader').get() == null)
        """,
        edt = false,
    ) == "true"

    /**
     * What keeps an unloaded Marginalis in memory: a heap dump of the IDE, read by the platform's own analysis (the one
     * behind "Save Memory Snapshot" on its "didn't unload fully" balloon), which names the paths to the class loader.
     */
    fun pluginLeakAnalysis(): String {
        val key = "'marginalis.sandbox.leak.${java.util.UUID.randomUUID()}'"
        // The analysis follows every class loader with the plugin's id, the new version's too: renaming the old one's id
        // keeps the paths to the leak alone. A call of its own, so no local of the script keeps the old loader.
        Sandbox.robot.callJs(
            """
            var field = java.lang.Class.forName('com.intellij.ide.plugins.cl.PluginClassLoader').getDeclaredField('pluginId');
            field.setAccessible(true);
            field.set(java.lang.System.getProperties().get('marginalis.sandbox.loader').get(), com.intellij.openapi.extensions.PluginId.getId('$UNLOADED_ID'));
            String(true)
            """,
            edt = false,
        )
        Sandbox.robot.callJs(
            """
            new java.lang.Thread(new java.lang.Runnable({ run: function () {
                var outcome;
                try {
                    var dump = '/tmp/marginalis-unload-' + java.lang.System.currentTimeMillis() + '.hprof';
                    com.intellij.util.MemoryDumpHelper.captureMemoryDump(dump);
                    outcome = com.intellij.ide.plugins.DynamicPluginsLegacyImpl.INSTANCE['analyzeSnapshot${'$'}intellij_platform_ide_impl'](
                        dump, com.intellij.openapi.extensions.PluginId.getId('$UNLOADED_ID'));
                } catch (error) { outcome = 'the analysis failed: ' + error; }
                java.lang.System.getProperties().put($key, String(outcome));
            } }), 'marginalis-sandbox-leak-analysis').start();
            String(true)
            """,
            edt = false,
        )
        return awaitValue("the heap dump's analysis", Duration.ofMinutes(5)) {
            Sandbox.robot.callJs("var outcome = java.lang.System.getProperties().remove($key); String(outcome == null ? '' : outcome)", edt = false)
                .takeIf { it.isNotEmpty() }
        }
    }

    /**
     * Installs the plugin zip at `zipInIde` into the running IDE with the two steps Update takes
     * (`PluginDownloader.installDynamically`), under the IDE frame as Update runs under its dialog: the loaded version
     * unloads as an update, then the new one installs and loads. Fails at the step that would have asked for a restart.
     */
    fun installPluginUpdate(zipInIde: String) {
        // Without the prelude, and holding no plugin object in the queued closure: anything of the loaded version the
        // script keeps alive would keep its class loader, and the unload would then ask for a restart.
        val token = Sandbox.robot.callJs(
            """
            var token = String(java.util.UUID.randomUUID());
            var zip = ${lit(zipInIde)};
            com.intellij.openapi.application.ApplicationManager.getApplication().invokeLater(new java.lang.Runnable({ run: function () {
                var plugins = com.intellij.ide.plugins;
                var outcome = 'ok';
                try {
                    var file = java.nio.file.Paths.get(zip);
                    // Update passes its Settings dialog as the parent of its progress; the frame stands in for it.
                    var parent = com.intellij.openapi.wm.WindowManager.getInstance()
                        .getFrame(com.intellij.openapi.project.ProjectManager.getInstance().getOpenProjects()[0]).getRootPane();
                    var next = plugins.PluginDescriptorLoader.loadDescriptorFromArtifact(
                        file, com.intellij.openapi.application.ApplicationInfo.getInstance().getBuild());
                    if (!plugins.PluginInstaller.unloadDynamicPlugin(parent, plugins.PluginManagerCore.getPlugin(next.getPluginId()), true)) {
                        outcome = 'failed: the loaded version did not unload without a restart';
                    } else if (!plugins.PluginInstaller.installAndLoadDynamicPlugin(file, parent, next)) {
                        outcome = 'failed: the new version did not load without a restart';
                    }
                } catch (error) { outcome = 'failed: ' + error; }
                java.lang.System.getProperties().put('marginalis.sandbox.action.' + token, outcome);
            } }));
            String(token)
            """,
            edt = true,
        )
        awaitActionRan("plugin update", token, Duration.ofSeconds(120))
    }

    // --- Margin (project) tab -----------------------------------------------------------------------------------

    fun openMarginTab(threadId: String) {
        // A project thread the agent just posted opens the tab behind the file in front: the tab is selected before its
        // editor exists, then the file comes back to the front. A reveal in that window loses to the file; it lasts a
        // moment on a desktop and seconds on a CI runner (the plugin side is MARG-96), so wait it out.
        awaitUntil("the Margin tab done opening behind the file in front", Duration.ofSeconds(30)) {
            val state = obj(js(MARGIN + EDITOR_STATE))
            !(state.get("selected").asString == "Margin" && !state.get("marginOpen").asBoolean)
        }
        settleEditorSelection()
        println("INFO  before the reveal: ${js(MARGIN + EDITOR_STATE)}")
        js(MARGIN + "projectTab().reveal(project, store.getThreads().byId('$threadId'), null); String(true)")
        awaitUntil("the Margin tab in front after the reveal") {
            obj(js(MARGIN + EDITOR_STATE)).get("selected").asString == "Margin"
        }
    }

    private const val EDITOR_STATE = """
        var editors = com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project);
        var files = editors.getSelectedFiles();
        String(JSON.stringify({ selected: files.length ? String(files[0].getName()) : '', marginOpen: marginTabOpen() }))
        """

    /** Waits until the editor in front has not changed for `quiet`, at most `limit`. */
    /** Selects the open Margin tab as clicking its editor tab does, without opening a thread in it. */
    fun bringMarginTabToFront() {
        settleEditorSelection()
        js(
            MARGIN +
                """
                var tab = marginFile();
                if (tab == null) throw 'the Margin tab is not open';
                com.intellij.openapi.application.ApplicationManager.getApplication().invokeLater(function () {
                    com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project).openFile(tab, true);
                });
                String(true)
                """,
        )
        awaitUntil("the Margin tab in front") {
            obj(js(MARGIN + EDITOR_STATE)).get("selected").asString == "Margin"
        }
    }

    fun settleEditorSelection(quiet: Duration = Duration.ofMillis(500), limit: Duration = Duration.ofSeconds(5)) {
        fun selected() = js(
            """
            var files = com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project).getSelectedFiles();
            String(files.length ? files[0].getUrl() : '')
            """,
        )
        var last = selected()
        var since = System.nanoTime()
        awaitUntil("the editor in front stays the same for ${quiet.toMillis()} ms", limit, Duration.ofMillis(100)) {
            val now = selected()
            if (now != last) {
                last = now
                since = System.nanoTime()
            }
            System.nanoTime() - since >= quiet.toNanos()
        }
    }

    /** Runs a script that uses [MARGIN]'s helpers once the Margin tab is open. */
    fun marginJs(script: String): String {
        awaitUntil("the Margin tab is open") { js(MARGIN + "String(marginTabOpen())") == "true" }
        return js(MARGIN + script)
    }

    /** The "+ New project thread" link: opens an empty draft in the Margin tab. */
    fun userStartsNewProjectThread() {
        js(MARGIN + "projectTab().draftNew(project); String(true)")
    }

    /** What the Margin tab lists, top to bottom: thread ids, `conversation`, `draft`, or a component kind. */
    fun marginTabOrder(): List<String> = stringList(
        marginJs(
            """
            var stack = fieldOf(marginPanel(), 'stack');
            var draft = fieldOf(marginPanel(), 'draftShown');
            var children = stack.getComponents();
            var order = [];
            for (var i = 0; i < children.length; i++) {
                var child = children[i];
                var kind = String(child.getClass().getSimpleName());
                if (kind == 'ThreadCard') order.push(String(child.getThread().getId()));
                else if (kind == 'ConversationCard') order.push('conversation');
                else if (draft != null && child === fieldOf(draft, 'panel')) order.push('draft');
                else order.push(kind);
            }
            String(JSON.stringify(order))
            """,
        ),
    )

    private const val SORT_BUTTON = """
function sortButton() {
    return find(fieldOf(marginPanel(), 'root'), function (c) {
        return c instanceof com.intellij.openapi.actionSystem.impl.ActionButton
            && String(c.getAction().getClass().getSimpleName()) == 'ProjectTabSortMenu';
    });
}
"""

    /**
     * Picks an entry of the Margin tab's Sort menu, through the toolbar button's own action group. The tab must be in
     * front ([openMarginTab]): a user cannot reach the toolbar of a tab behind a file, and its buttons exist only once
     * the tab has shown.
     */
    fun chooseMarginSort(label: String) {
        // The tab reports itself selected a moment before it is on screen.
        val front = readUntil("the Margin tab on screen", Duration.ofSeconds(5), read = {
            marginJs(
                """
                var files = com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project).getSelectedFiles();
                fieldOf(marginPanel(), 'root').isShowing() ? '' : String(files.length ? files[0].getName() : 'nothing')
                """,
            )
        }) { it.isEmpty() }
        check(front.isEmpty()) { "the Margin tab is behind $front: bring it to the front before using its Sort menu" }
        // The toolbar fills its buttons in after the tab shows, on a slow machine seconds later.
        awaitUntil("the Margin tab shows its Sort button", Duration.ofSeconds(30)) {
            marginJs(FIND + SORT_BUTTON + "String(sortButton() != null)") == "true"
        }
        val escaped = lit(label)
        marginJs(
            FIND + SORT_BUTTON + """
            var button = sortButton();
            if (button == null) throw 'no Sort button in the Margin tab';
            var group = button.getAction();
            var context = com.intellij.ide.DataManager.getInstance().getDataContext(button);
            var children = group.getChildActionsOrStubs();
            var picked = null;
            for (var i = 0; i < children.length; i++) {
                if (children[i].getTemplatePresentation().getText() == $escaped) picked = children[i];
            }
            if (picked == null) throw 'no Sort entry ' + $escaped;
            var event = com.intellij.openapi.actionSystem.AnActionEvent.createEvent(
                picked, context, picked.getTemplatePresentation().clone(),
                'MarginalisSandbox', com.intellij.openapi.actionSystem.ActionUiKind.NONE, null);
            picked.setSelected(event, true);
            String(true)
            """,
        )
    }

    fun marginSort(): String = js("String(service('dev.marginalis.plugin.ui.tab.ProjectTabSort').getOrder().name())")

    /** Forced save of the project's workspace.xml, off the EDT: non-forced saves skip recently loaded components. */
    fun saveProjectState() {
        Sandbox.robot.callJs(PRELUDE + "com.intellij.configurationStore.StoreUtil.saveSettings(project, true); String(true)", edt = false)
    }

    // --- code folds -------------------------------------------------------------------------------------------

    /**
     * Joins a 1-based line with the next one under a collapsed fold, as a folding plugin shows a short `if` on one
     * line: the fold starts [fromEnd] characters before the line's end and runs to the next line's first non-blank.
     */
    fun foldIntoNextLine(file: String, line: Int, fromEnd: Int, placeholder: String) {
        var outcome = ""
        awaitUntil("a collapsed fold joining line $line of $file with the next") {
            outcome = foldIntoNextLineOnce(file, line, fromEnd, placeholder)
            outcome == "folded"
        }
        println("INFO  fold at line $line: $outcome")
    }

    private fun foldIntoNextLineOnce(file: String, line: Int, fromEnd: Int, placeholder: String): String =
        js(
            EDITORS + """
            var editor = textEditorOf(${lit(file)});
            var document = editor.getDocument();
            var start = document.getLineEndOffset(${line - 1}) - $fromEnd;
            var nextStart = document.getLineStartOffset($line);
            var text = String(document.getText());
            var end = nextStart;
            while (text.charAt(end) == ' ') end++;
            var outcome = 'not run';
            asUser(function () {
                editor.getFoldingModel().runBatchFoldingOperation(new java.lang.Runnable({ run: function () {
                    var region = editor.getFoldingModel().addFoldRegion(start, end, ${lit(placeholder)});
                    if (region == null) {
                        outcome = 'refused ' + start + '-' + end + ', folding enabled ' + editor.getFoldingModel().isFoldingEnabled()
                            + ', regions ' + editor.getFoldingModel().getAllFoldRegions().length;
                    } else {
                        region.setExpanded(false);
                        outcome = 'folded';
                    }
                } }));
                return null;
            });
            String(outcome)
            """,
        )

    /** The fold regions of the file's editor as `start-end:expanded`. */
    fun foldRegions(file: String): List<String> = stringList(
        js(
            EDITORS + """
            var regions = textEditorOf(${lit(file)}).getFoldingModel().getAllFoldRegions();
            var out = [];
            for (var i = 0; i < regions.length; i++) out.push(regions[i].getStartOffset() + '-' + regions[i].getEndOffset() + ':' + regions[i].isExpanded());
            String(JSON.stringify(out))
            """,
        ),
    )

    /** A click on the thread's gutter icon: opens its panel, or closes it when open. */
    fun clickGutterIcon(threadId: String, file: String) {
        js(EDITORS + "inlays().toggle(project, textEditorOf('$file'), threadById('$threadId')); String(true)")
    }

    /** Opens the thread as a walkthrough step or a Margin tab row does: the file at the thread's line, its panel open. */
    fun navigateToThread(threadId: String) {
        js(
            """
            var navigator = pluginLoader.loadClass('dev.marginalis.plugin.ui.WalkthroughNavigator').getField('INSTANCE').get(null);
            var thread = store.getThreads().byId('$threadId');
            com.intellij.openapi.application.ApplicationManager.getApplication().invokeLater(new java.lang.Runnable({ run: function () {
                navigator.navigateTo(project, thread, null, new Packages.kotlin.jvm.functions.Function0({ invoke: function () { return Packages.kotlin.Unit.INSTANCE; } }),
                    new Packages.kotlin.jvm.functions.Function1({ invoke: function (problem) { return Packages.kotlin.Unit.INSTANCE; } }));
            } }));
            String(true)
            """,
        )
    }

    data class PanelOnScreen(val open: Boolean, val inlayVisible: Boolean, val showing: Boolean, val height: Int, val inlayOffset: Int, val visualLine: Int)

    /** Whether the thread's open panel in the file's editor is on screen, read from its inlay rather than a robot lookup. */
    fun panelOnScreen(threadId: String, file: String): PanelOnScreen = gson.fromJson(
        js(
            EDITORS + """
            var editor = textEditorOf(${lit(file)});
            var managerClass = pluginLoader.loadClass('dev.marginalis.plugin.ui.ThreadInlayManager');
            var keyField = managerClass.getDeclaredField('OPEN_INLAYS');
            keyField.setAccessible(true);
            var open = editor.getUserData(keyField.get(null));
            var pair = open == null ? null : open.get('$threadId');
            if (pair == null || !pair.getFirst().isValid()) String(JSON.stringify({ open: false, inlayVisible: false, showing: false, height: 0, inlayOffset: -1, visualLine: -1 }));
            else {
                var inlay = pair.getFirst();
                var panel = pair.getSecond();
                String(JSON.stringify({
                    open: true,
                    inlayVisible: inlay.getBounds() != null,
                    showing: panel.isShowing(),
                    height: panel.getHeight(),
                    inlayOffset: inlay.getOffset(),
                    visualLine: editor.offsetToVisualPosition(inlay.getOffset()).line
                }))
            }
            """,
        ),
        PanelOnScreen::class.java,
    )

    // --- decoding -----------------------------------------------------------------------------------------------

    fun obj(raw: String): JsonObject = JsonParser.parseString(raw).asJsonObject

    fun stringList(raw: String): List<String> = JsonParser.parseString(raw).asJsonArray.map { it.asString }

    // --- balloons ---------------------------------------------------------------------------------------------------

    fun expireBalloons() {
        js(
            """
            var shown = com.intellij.notification.NotificationsManager.getNotificationsManager()
                .getNotificationsOfType(com.intellij.notification.Notification, project);
            for (var i = 0; i < shown.length; i++) shown[i].expire();
            'ok'
            """,
        )
    }

    /** The content of every Marginalis notification still shown in the project. */
    fun marginalisBalloons(): List<String> = stringList(
        js(
            """
            var shown = com.intellij.notification.NotificationsManager.getNotificationsManager()
                .getNotificationsOfType(com.intellij.notification.Notification, project);
            var texts = [];
            for (var i = 0; i < shown.length; i++) {
                if (String(shown[i].getGroupId()) == 'Marginalis') texts.push(String(shown[i].getContent()));
            }
            String(JSON.stringify(texts))
            """,
        ),
    )

    /** The names [closeOnOpen] and [previewFailsOn] have closed so far, in order. */
    fun closedOnOpen(): List<String> =
        js("String(java.lang.System.getProperty('marginalis.sandbox.closeOnOpen.closed', ''))").split(' ').filter { it.isNotEmpty() }

    /**
     * From now on the IDE closes a file named [fileName] the moment it opens, even as plain text; null stops that.
     */
    fun closeOnOpen(fileName: String?) = closeOpening("marginalis.sandbox.closeOnOpen", fileName)

    /**
     * From now on the IDE closes a file named [fileName] the moment it opens with any editor besides Marginalis's
     * text-only one, as it does when the file's preview editor fails to build (an OpenAPI spec whose Swagger preview
     * crashes in JCEF); null stops that.
     */
    fun previewFailsOn(fileName: String?) = closeOpening("marginalis.sandbox.previewFailsOn", fileName)

    private fun closeOpening(property: String, fileName: String?) {
        js(
            """
            var props = java.lang.System.getProperties();
            if (${lit(fileName ?: "")} == '') props.remove(${lit(property)});
            else props.put(${lit(property)}, ${lit(fileName ?: "")});
            if (props.get('marginalis.sandbox.closeOnOpen.installed') == null) {
                props.put('marginalis.sandbox.closeOnOpen.installed', 'yes');
                // A plain Proxy: Rhino's interface adapters implement only abstract methods, and every method of this
                // listener is a default one, so they would never be called.
                var listenerType = com.intellij.openapi.fileEditor.FileEditorManagerListener;
                var platformLoader = com.intellij.openapi.fileEditor.FileEditorManager.getInstance(project).getClass().getClassLoader();
                var interfaces = java.lang.reflect.Array.newInstance(java.lang.Class, 1);
                interfaces[0] = java.lang.Class.forName('com.intellij.openapi.fileEditor.FileEditorManagerListener', false, platformLoader);
                var listener = java.lang.reflect.Proxy.newProxyInstance(
                    platformLoader,
                    interfaces,
                    new java.lang.reflect.InvocationHandler({
                        invoke: function (proxy, method, args) {
                            var name = String(method.getName());
                            var opened = name == 'fileOpened' ? String(args[1].getName()) : null;
                            var withPreview = function () {
                                var providers = args[0].getComposite(args[1]).getAllProviders();
                                for (var i = 0; i < providers.size(); i++) {
                                    if (String(providers.get(i).getEditorTypeId()) != 'marginalis-text-only') return true;
                                }
                                return false;
                            };
                            if (opened != null && (opened == String(java.lang.System.getProperty('marginalis.sandbox.closeOnOpen'))
                                || opened == String(java.lang.System.getProperty('marginalis.sandbox.previewFailsOn')) && withPreview())) {
                                args[0].closeFile(args[1]);
                                java.lang.System.setProperty('marginalis.sandbox.closeOnOpen.closed',
                                    java.lang.System.getProperty('marginalis.sandbox.closeOnOpen.closed', '') + ' ' + args[1].getName());
                            }
                            if (name == 'hashCode') return java.lang.Integer.valueOf(java.lang.System.identityHashCode(proxy));
                            if (name == 'equals') return java.lang.Boolean.valueOf(proxy === args[0]);
                            if (name == 'toString') return 'sandbox close-on-open listener';
                            return null;
                        }
                    }));
                project.getMessageBus().connect().subscribe(listenerType.FILE_EDITOR_MANAGER, listener);
            }
            'ok'
            """,
        )
    }

    // --- the editor tab row's list of the file's threads --------------------------------------------------------

    private const val FILE_THREADS = """
var FILE_THREADS_ACTION = 'dev.marginalis.plugin.actions.FileThreadsAction';
var TAB_ROW_ACTIONS = [FILE_THREADS_ACTION, 'dev.marginalis.plugin.actions.PreviousFileThreadAction',
    'dev.marginalis.plugin.actions.NextFileThreadAction'];
function tabRowButton(actionClass) {
    return find(com.intellij.openapi.wm.WindowManager.getInstance().getFrame(project), function (c) {
        return c instanceof com.intellij.openapi.actionSystem.impl.ActionButton && c.isShowing()
            && String(c.getAction().getClass().getName()) == actionClass;
    });
}
function fileThreadsButton() { return tabRowButton(FILE_THREADS_ACTION); }
function clickTabRowButton(button) {
    var toolbar = button.getParent();
    while (toolbar != null && !(toolbar instanceof com.intellij.openapi.actionSystem.ActionToolbar)) toolbar = toolbar.getParent();
    var context = toolbar != null ? toolbar.getToolbarDataContext() : com.intellij.ide.DataManager.getInstance().getDataContext(button);
    var click = new java.awt.event.MouseEvent(button, java.awt.event.MouseEvent.MOUSE_RELEASED,
        java.lang.System.currentTimeMillis(), 0, 4, 4, 1, false, java.awt.event.MouseEvent.BUTTON1);
    var action = button.getAction();
    var event = com.intellij.openapi.actionSystem.AnActionEvent.createEvent(
        action, context, button.getPresentation().clone(), 'MarginalisSandbox', com.intellij.openapi.actionSystem.ActionUiKind.NONE, click);
    return String(performLater(action, event));
}
function fileThreadsList() {
    var windows = java.awt.Window.getWindows();
    for (var i = 0; i < windows.length; i++) {
        if (!windows[i].isShowing()) continue;
        var list = find(windows[i], function (c) {
            return c instanceof javax.swing.JList && c.isShowing() && c.getModel().getSize() > 0
                && String(c.getModel().getElementAt(0).getClass().getName()) == 'dev.marginalis.core.CommentThread';
        });
        if (list != null) return list;
    }
    return null;
}
"""

    /** The tooltip of the tab row's Marginalis button in front, or null while the tab row shows none. */
    fun fileThreadsButtonText(): String? =
        js(FIND + FILE_THREADS + "var button = fileThreadsButton(); String(button == null ? '' : button.getPresentation().getText())")
            .takeIf { it.isNotEmpty() }

    /** Clicks the tab row's Marginalis button: the action runs with the toolbar's own data context and the click. */
    fun clickFileThreadsButton() {
        val token = js(
            FIND + FILE_THREADS + """
            var button = fileThreadsButton();
            if (button == null) throw 'the editor tab row shows no Marginalis button';
            clickTabRowButton(button)
            """,
        )
        awaitActionRan("file threads", token)
    }

    /**
     * One Marginalis button of the editor tab row: its action's simple class name, whether it is enabled, its toolbar,
     * the class that holds that toolbar, and its tooltip text.
     */
    data class TabRowButton(val action: String, val enabled: Boolean, val toolbar: Int, val holder: String, val text: String)

    /** The tab row's Marginalis buttons (the thread list and its arrows) from left to right. */
    fun tabRowButtons(): List<TabRowButton> =
        JsonParser.parseString(
            js(
                FIND + FILE_THREADS + """
                var buttons = [];
                TAB_ROW_ACTIONS.forEach(function (actionClass) {
                    var button = tabRowButton(actionClass);
                    if (button == null) return;
                    var toolbar = button.getParent();
                    while (toolbar != null && !(toolbar instanceof com.intellij.openapi.actionSystem.ActionToolbar)) toolbar = toolbar.getParent();
                    buttons.push({ action: String(button.getAction().getClass().getSimpleName()), x: button.getLocationOnScreen().x,
                        enabled: button.getPresentation().isEnabled(), toolbar: java.lang.System.identityHashCode(toolbar),
                        holder: String(toolbar.getComponent().getParent().getClass().getSimpleName()),
                        text: String(button.getPresentation().getText()) });
                });
                buttons.sort(function (a, b) { return a.x - b.x; });
                String(JSON.stringify(buttons))
                """,
            ),
        ).asJsonArray.map { it.asJsonObject }
            .map {
                TabRowButton(
                    it.get("action").asString,
                    it.get("enabled").asBoolean,
                    it.get("toolbar").asInt,
                    it.get("holder").asString,
                    it.get("text").asString,
                )
            }

    /** Clicks the tab row's Next (or Previous) Margin Thread arrow with the toolbar's own data context. */
    fun clickFileThreadStep(forward: Boolean) {
        val actionClass = "dev.marginalis.plugin.actions." + if (forward) "NextFileThreadAction" else "PreviousFileThreadAction"
        val token = js(
            FIND + FILE_THREADS + """
            var button = tabRowButton('$actionClass');
            if (button == null) throw 'the editor tab row shows no $actionClass arrow';
            clickTabRowButton(button)
            """,
        )
        awaitActionRan("file thread step", token)
    }

    data class FileThreadsRow(val thread: String, val text: String, val greyed: Boolean)

    /** The open popup's rows, and how far its top sits below the button's bottom edge (screen pixels). */
    data class FileThreadsPopup(val rows: List<FileThreadsRow>, val belowButton: Int?)

    fun fileThreadsPopup(): FileThreadsPopup? {
        val raw = obj(
            js(
                FIND + FILE_THREADS + """
                var list = fileThreadsList();
                var result = { open: list != null, rows: [], belowButton: null };
                if (list != null) {
                    for (var i = 0; i < list.getModel().getSize(); i++) {
                        var thread = list.getModel().getElementAt(i);
                        var cell = list.getCellRenderer().getListCellRendererComponent(list, thread, i, false, false);
                        var greyed = true;
                        for (var it = cell.iterator(); it.hasNext();) {
                            it.next();
                            if (!it.getTextAttributes().equals(com.intellij.ui.SimpleTextAttributes.GRAYED_ATTRIBUTES)) greyed = false;
                        }
                        result.rows.push({ thread: String(thread.getId()), text: String(cell.getCharSequence(false)), greyed: greyed });
                    }
                    var button = fileThreadsButton();
                    var popup = com.intellij.openapi.ui.popup.util.PopupUtil.getPopupContainerFor(list);
                    if (button != null && popup != null) {
                        result.belowButton = popup.getLocationOnScreen().y - (button.getLocationOnScreen().y + button.getHeight());
                    }
                }
                String(JSON.stringify(result))
                """,
            ),
        )
        if (!raw.get("open").asBoolean) return null
        val rows = raw.getAsJsonArray("rows").map { it.asJsonObject }
            .map { FileThreadsRow(it.get("thread").asString, it.get("text").asString, it.get("greyed").asBoolean) }
        return FileThreadsPopup(rows, raw.get("belowButton").takeUnless { it.isJsonNull }?.asInt)
    }

    /** Chooses the popup's row of [threadId] with a click on it, as its own EDT event. */
    fun chooseFileThreadsRow(threadId: String) {
        js(
            FIND + FILE_THREADS + """
            var list = fileThreadsList();
            if (list == null) throw 'the file threads popup is not open';
            var index = -1;
            for (var i = 0; i < list.getModel().getSize(); i++) {
                if (String(list.getModel().getElementAt(i).getId()) == ${lit(threadId)}) index = i;
            }
            if (index < 0) throw 'the popup lists no row for $threadId';
            list.setSelectedIndex(index);
            var cell = list.getCellBounds(index, index);
            com.intellij.openapi.application.ApplicationManager.getApplication().invokeLater(new java.lang.Runnable({ run: function () {
                var when = java.lang.System.currentTimeMillis();
                [java.awt.event.MouseEvent.MOUSE_PRESSED, java.awt.event.MouseEvent.MOUSE_RELEASED, java.awt.event.MouseEvent.MOUSE_CLICKED].forEach(function (id) {
                    list.dispatchEvent(new java.awt.event.MouseEvent(list, id, when, 0, cell.x + 10, cell.y + cell.height / 2 | 0, 1, false,
                        java.awt.event.MouseEvent.BUTTON1));
                });
            } }));
            String(true)
            """,
        )
    }

    /** The 0-based line of the caret in [file]'s main editor. */
    fun caretLine(file: String): Int =
        js(EDITORS + "String(read(function () { return textEditorOf('$file').getCaretModel().getLogicalPosition().line; }) | 0)").toInt()
}

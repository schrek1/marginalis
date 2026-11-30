package dev.marginalis.plugin.sandbox

import dev.marginalis.plugin.sandbox.SandboxUi.EDITORS
import dev.marginalis.plugin.sandbox.SandboxUi.awaitActionRan
import dev.marginalis.plugin.sandbox.SandboxUi.js
import dev.marginalis.plugin.sandbox.SandboxUi.lit
import dev.marginalis.plugin.sandbox.SandboxUi.stringList

/**
 * Diffs in Unified view: one editor over a document the viewer builds from both sides, so neither the file's own
 * document nor the right side's text identifies it. The scenario closes other editors first; the unified editor is
 * then the only diff editor on screen (a side-by-side diff shows two).
 */
object UnifiedDiffUi {

    private const val UNIFIED = """
function unifiedDiffEditor() {
    var editors = com.intellij.openapi.editor.EditorFactory.getInstance().getAllEditors();
    var found = [];
    for (var i = 0; i < editors.length; i++) {
        if (editors[i].getEditorKind() == com.intellij.openapi.editor.EditorKind.DIFF && editors[i].getComponent().isShowing()) found.push(editors[i]);
    }
    if (found.length != 1) throw found.length + ' diff editors on screen, a unified diff shows one';
    return found[0];
}
function threadIcons(editor) {
    var icons = [];
    var highlighters = editor.getMarkupModel().getAllHighlighters();
    for (var i = 0; i < highlighters.length; i++) {
        var renderer = highlighters[i].getGutterIconRenderer();
        if (renderer != null && renderer.getClass().getSimpleName() == 'ThreadGutterIconRenderer') {
            var offset = highlighters[i].getStartOffset();
            var text = read(function () {
                var document = editor.getDocument();
                var line = document.getLineNumber(offset);
                return String(document.getText(new com.intellij.openapi.util.TextRange(document.getLineStartOffset(line), document.getLineEndOffset(line))));
            });
            icons.push({ text: text, renderer: renderer });
        }
    }
    return icons;
}
"""

    /** A revision's copy (a commit or PR diff) of `file`: `before` against `after`, in Unified view. */
    fun openRevisionDiff(file: String, before: String, after: String) = open(
        "factory.create(project, ${lit(before)}, projectFile(${lit(file)}))",
        "factory.create(project, ${lit(after)}, projectFile(${lit(file)}))",
    )

    /** A Local Changes diff: `other` against the file's own document, in Unified view. */
    fun openLocalDiff(file: String, other: String) = open(
        "factory.create(project, ${lit(other)}, projectFile(${lit(file)}))",
        "factory.create(project, projectFile(${lit(file)}))",
    )

    private fun open(left: String, right: String) {
        js(
            EDITORS + """
            var factory = com.intellij.diff.DiffContentFactory.getInstance();
            var request = new com.intellij.diff.requests.SimpleDiffRequest('Sandbox unified diff', $left, $right, 'base', 'changed');
            // What the diff toolbar's Unified switch stores: the place's viewer order, unified first.
            var order = new java.util.ArrayList();
            order.add('com.intellij.diff.tools.fragmented.UnifiedDiffTool');
            com.intellij.diff.impl.DiffSettingsHolder.DiffSettings.getSettings(com.intellij.diff.util.DiffPlaces.DEFAULT).setDiffToolsOrder(order);
            com.intellij.diff.DiffManager.getInstance().showDiff(project, request);
            String(true)
            """,
        )
    }

    /** Puts the unified editor's caret on its 0-based `line`. */
    fun putCaret(line: Int) {
        js(
            EDITORS + UNIFIED + """
            var editor = unifiedDiffEditor();
            asUser(function () { editor.getCaretModel().moveToLogicalPosition(new com.intellij.openapi.editor.LogicalPosition($line, 0)); });
            String(true)
            """,
        )
    }

    /** Text of the unified editor's line holding the caret. */
    fun caretLineText(): String = js(
        EDITORS + UNIFIED + """
        var editor = unifiedDiffEditor();
        String(read(function () {
            var document = editor.getDocument();
            var line = editor.getCaretModel().getLogicalPosition().line;
            return document.getText(new com.intellij.openapi.util.TextRange(document.getLineStartOffset(line), document.getLineEndOffset(line)));
        }))
        """,
    )

    /** Text of each line carrying a thread gutter icon in the unified editor, top to bottom. */
    fun iconLineTexts(): List<String> = stringList(
        js(
            EDITORS + UNIFIED + """
            var icons = threadIcons(unifiedDiffEditor());
            var texts = [];
            for (var i = 0; i < icons.length; i++) texts.push(icons[i].text);
            texts.sort();
            String(JSON.stringify(texts))
            """,
        ),
    )

    /** Clicks the thread icon on the unified line reading `lineText`: the icon's own click action runs. */
    fun clickIcon(lineText: String) {
        val token = js(
            EDITORS + UNIFIED + """
            var editor = unifiedDiffEditor();
            var icons = threadIcons(editor);
            var renderer = null;
            for (var i = 0; i < icons.length; i++) if (icons[i].text == ${lit(lineText)}) renderer = icons[i].renderer;
            if (renderer == null) throw 'no thread icon on the unified line ' + ${lit(lineText)};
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
        awaitActionRan("open the thread from its unified diff icon", token)
    }

    fun threadIdsOpen(): List<String> = stringList(
        js(
            EDITORS + UNIFIED + """
            var ids = [];
            function collect(c) {
                if (c.getClass().getName() == 'dev.marginalis.plugin.ui.ThreadPanel') ids.push(String(threadOf(c).getId()));
                var children = c.getComponents ? c.getComponents() : [];
                for (var i = 0; i < children.length; i++) collect(children[i]);
            }
            collect(unifiedDiffEditor().getContentComponent());
            String(JSON.stringify(ids))
            """,
        ),
    )
}

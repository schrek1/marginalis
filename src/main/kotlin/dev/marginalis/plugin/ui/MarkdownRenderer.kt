package dev.marginalis.plugin.ui

import com.intellij.ide.BrowserUtil
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.impl.ContextMenuPopupHandler
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.MessageType
import com.intellij.openapi.ui.popup.Balloon
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.util.text.StringUtil
import com.intellij.ui.ColorUtil
import com.intellij.ui.EditorTextField
import com.intellij.ui.JBColor
import com.intellij.ui.awt.RelativePoint
import com.intellij.ui.components.JBScrollPane
import com.intellij.util.ui.HTMLEditorKitBuilder
import com.intellij.util.ui.JBUI
import dev.marginalis.core.CodeFence
import dev.marginalis.core.CodeLink
import dev.marginalis.core.CodeFences
import dev.marginalis.core.HtmlSanitizer
import dev.marginalis.core.Parsed
import dev.marginalis.core.Reference
import dev.marginalis.core.Resolution
import dev.marginalis.plugin.settings.MarginalisSettings
import dev.marginalis.plugin.store.MarginalisStore
import org.intellij.markdown.ExperimentalApi
import org.intellij.markdown.IElementType
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.intellij.markdown.html.GeneratingProvider
import org.intellij.markdown.html.HtmlGenerator
import org.intellij.markdown.html.SimpleInlineTagProvider
import org.intellij.markdown.parser.CancellationToken
import org.intellij.markdown.parser.LinkMap
import org.intellij.markdown.parser.MarkdownParser
import java.awt.Component
import java.awt.Dimension
import java.awt.event.MouseEvent
import java.net.URI
import javax.swing.Box
import javax.swing.JComponent
import javax.swing.JEditorPane
import javax.swing.JMenuItem
import javax.swing.JPopupMenu
import javax.swing.ScrollPaneConstants
import javax.swing.event.HyperlinkEvent
import javax.swing.event.PopupMenuEvent
import javax.swing.event.PopupMenuListener
import javax.swing.text.DefaultCaret
import javax.swing.text.html.HTMLEditorKit
import javax.swing.text.html.StyleSheet

/**
 * GitHub-flavoured, with images as placeholders and raw HTML reduced to
 * what the Markdown itself produces: each extra construct carries its own
 * Swing sizing tax. A top-level table and every code block each pay it
 * in their own pane at natural width, scrolling sideways, so the prose
 * around them keeps wrapping.
 */
object MarkdownRenderer {

    private const val FENCE_PREVIEW_CHARS = 40
    private val WEB_PROTOCOLS = setOf("http", "https")

    fun render(project: Project, typed: String, wrapWidth: Int): JComponent {
        val body = typed.withPlainLineEndings()
        val box = Box.createVerticalBox()
        var consumedUpTo = 0
        var afterCodeBlock = false
        // An unclosed fence is still prose to GitHub-flavoured Markdown.
        for (fence in closedFences(body)) {
            addProse(box, project, Prose(body.substring(consumedUpTo, fence.start), afterCodeBlock, beforeBlock = true), wrapWidth)
            box.add(Box.createVerticalStrut(JBUI.scale(4)))
            box.add(codeBlock(project, fence.language, body.substring(fence.codeStart, fence.codeEnd).trimEnd('\n'), wrapWidth))
            box.add(Box.createVerticalStrut(JBUI.scale(4)))
            consumedUpTo = fence.end
            afterCodeBlock = true
        }
        addProse(box, project, Prose(body.substring(consumedUpTo), afterCodeBlock, beforeBlock = false), wrapWidth)
        return box
    }

    private class Prose(val markdown: String, val afterBlock: Boolean = false, val beforeBlock: Boolean = false)

    /** A block Swing cannot fit to the prose width, so it gets a pane of its own. */
    private class WideBlock(val range: IntRange, val pane: () -> JComponent)

    private fun addProse(box: JComponent, project: Project, prose: Prose, wrapWidth: Int) {
        val markdown = prose.markdown
        val tree = parse(markdown)
        val tables = topLevelTables(tree).map { table -> WideBlock(table) { tablePane(project, markdown.substring(table), wrapWidth) } }
        val wideBlocks = (tables + codeLeftInProse(project, tree, markdown, wrapWidth)).sortedBy { it.range.first }
        var consumedUpTo = 0
        var afterWideBlock = false
        for (block in wideBlocks) {
            val textBefore = Prose(markdown.substring(consumedUpTo, block.range.first), afterWideBlock || prose.afterBlock, beforeBlock = true)
            addHtmlPane(box, project, textBefore, wrapWidth)
            box.add(Box.createVerticalStrut(JBUI.scale(4)))
            box.add(block.pane())
            box.add(Box.createVerticalStrut(JBUI.scale(4)))
            consumedUpTo = block.range.last + 1
            afterWideBlock = true
        }
        addHtmlPane(box, project, Prose(markdown.substring(consumedUpTo), afterWideBlock || prose.afterBlock, prose.beforeBlock), wrapWidth)
    }

    // Swing never wraps a <pre>: one left in the prose holds every paragraph of its pane at the code's width.
    // Top-level fences are split off before the prose is parsed; these are the rest.
    private fun codeLeftInProse(project: Project, node: ASTNode, markdown: String, wrapWidth: Int): List<WideBlock> = when {
        node.type == MarkdownElementTypes.CODE_BLOCK || node.isClosedFence() -> {
            val indent = JBUI.scale(16) * generateSequence(node.parent) { it.parent }.count { it.type in CONTAINERS }
            val code = codeOf(node, markdown)
            val language = node.children.firstOrNull { it.type == MarkdownTokenTypes.FENCE_LANG }
                ?.let { markdown.substring(it.startOffset, it.endOffset).trim().substringBefore(' ') }
            listOf(WideBlock(node.startOffset until node.endOffset) { codeBlock(project, language, code, wrapWidth, indent) })
        }
        else -> node.children.flatMap { codeLeftInProse(project, it, markdown, wrapWidth) }
    }

    private val CONTAINERS = setOf(MarkdownElementTypes.BLOCK_QUOTE, MarkdownElementTypes.LIST_ITEM)
    private const val CODE_BLOCK_INDENT = "    "

    // An unclosed fence is still prose, as at the top level.
    private fun ASTNode.isClosedFence() =
        type == MarkdownElementTypes.CODE_FENCE && children.any { it.type == MarkdownTokenTypes.CODE_FENCE_END }

    /** The code's own lines, without the quote markers and list indentation the parser keeps as separate tokens. */
    private fun codeOf(node: ASTNode, markdown: String): String =
        node.children.joinToString("") { token ->
            val text = markdown.substring(token.startOffset, token.endOffset)
            when (token.type) {
                MarkdownTokenTypes.CODE_FENCE_CONTENT -> text
                MarkdownTokenTypes.CODE_LINE -> text.removePrefix(CODE_BLOCK_INDENT)
                MarkdownTokenTypes.EOL -> "\n"
                else -> ""
            }
        }
            // The line break after the opening fence is not the code's.
            .let { if (node.type == MarkdownElementTypes.CODE_FENCE) it.removePrefix("\n") else it }
            .trimEnd('\n')

    private fun addHtmlPane(box: JComponent, project: Project, prose: Prose, wrapWidth: Int) {
        val html = toHtml(prose)
        if (html.isNotBlank()) box.add(htmlPane(project, html, wrapWidth))
    }

    private fun topLevelTables(tree: ASTNode): List<IntRange> =
        tree.children
            .filter { it.type == GFMElementTypes.TABLE }
            .map { it.startOffset until it.endOffset }

    fun previewText(typed: String): String {
        val body = typed.withPlainLineEndings()
        val flattened = StringBuilder()
        var consumedUpTo = 0
        for (fence in closedFences(body)) {
            flattened.append(proseWithoutGfmSyntax(body.substring(consumedUpTo, fence.start)))
                .append(' ').append(body.substring(fence.codeStart, fence.codeEnd).take(FENCE_PREVIEW_CHARS)).append(' ')
            consumedUpTo = fence.end
        }
        flattened.append(proseWithoutGfmSyntax(body.substring(consumedUpTo)))
        return flattened.toString()
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private val PREVIEW_MARKERS = setOf(
        MarkdownTokenTypes.EMPH,
        MarkdownTokenTypes.BACKTICK,
        MarkdownTokenTypes.ATX_HEADER,
        MarkdownTokenTypes.BLOCK_QUOTE,
        MarkdownTokenTypes.LIST_BULLET,
        MarkdownTokenTypes.HORIZONTAL_RULE,
    )

    private fun proseWithoutGfmSyntax(markdown: String): String =
        withoutGfmSyntax(parse(markdown), markdown)

    private fun withoutGfmSyntax(node: ASTNode, markdown: String): String = when (node.type) {
        in PREVIEW_MARKERS -> ""
        // The parser still splits a code span's text into emphasis tokens; they are the code's own characters.
        MarkdownElementTypes.CODE_SPAN -> markdown.substring(node.startOffset, node.endOffset).trim('`')
        GFMElementTypes.TABLE -> node.children
            .filter { it.type == GFMElementTypes.HEADER || it.type == GFMElementTypes.ROW }
            .flatMap { row -> row.children.filter { it.type == GFMTokenTypes.CELL } }
            .map { withoutGfmSyntax(it, markdown).trim() }
            .filter { it.isNotEmpty() }
            .joinToString(" · ")
        GFMElementTypes.STRIKETHROUGH -> node.children
            .filter { it.type != GFMTokenTypes.TILDE }
            .joinToString("") { withoutGfmSyntax(it, markdown) }
        else -> if (node.children.isEmpty()) {
            markdown.substring(node.startOffset, node.endOffset)
        } else {
            buildString {
                var consumedUpTo = node.startOffset
                for (child in node.children) {
                    append(markdown, consumedUpTo, child.startOffset).append(withoutGfmSyntax(child, markdown))
                    consumedUpTo = child.endOffset
                }
                append(markdown, consumedUpTo, node.endOffset)
            }
        }
    }

    private fun String.withPlainLineEndings(): String = replace("\r\n", "\n")

    private fun closedFences(body: String): List<CodeFence> = CodeFences.find(body).filter { it.closed }

    // GFM writes strikethrough as <span class="user-del">, which Swing's
    // HTML 3.2 kit cannot draw; <s> it can.
    private class Flavour(private val lineBreaks: TypedLineBreaks? = null) : GFMFlavourDescriptor() {
        override fun createHtmlGeneratingProviders(linkMap: LinkMap, baseURI: URI?): Map<IElementType, GeneratingProvider> =
            super.createHtmlGeneratingProviders(linkMap, baseURI) +
                (GFMElementTypes.STRIKETHROUGH to SimpleInlineTagProvider("s", 2, -2)) +
                listOfNotNull(lineBreaks?.let { MarkdownTokenTypes.EOL to it })
    }

    // The CharSequence overload that 2026.2.3 points to is missing from the
    // markdown library bundled with the 2025.2 floor; move once the floor has it.
    // CancellationToken is stable from 2026.2.3 on, experimental before.
    @OptIn(ExperimentalApi::class)
    private fun parse(markdown: String, flavour: Flavour = Flavour()): ASTNode =
        MarkdownParser(flavour, true, CancellationToken.NonCancellable).buildMarkdownTreeFromString(markdown)

    private val GENERATED_TASK_CHECKBOX = Regex("<input type=\"checkbox\" class=\"task-list-item-checkbox\"( checked)? disabled />")

    private class TypedLineBreaks(private val prose: Prose) : GeneratingProvider {
        override fun processNode(visitor: HtmlGenerator.HtmlGeneratingVisitor, text: String, node: ASTNode) {
            visitor.consumeHtml(
                when {
                    node.isSoftBreak() -> "<br />\n"
                    node.isBlankLineBeyondTheFirstBetweenBlocks() -> "<p>\u00A0</p>\n"
                    else -> HtmlGenerator.leafText(text, node)
                },
            )
        }

        private fun ASTNode.isSoftBreak(): Boolean = isInsideParagraph() && !followsHardBreak()

        private fun ASTNode.isInsideParagraph(): Boolean =
            generateSequence(parent) { it.parent }.any { it.type == MarkdownElementTypes.PARAGRAPH }

        private fun ASTNode.followsHardBreak(): Boolean =
            parent?.children?.let { it.getOrNull(it.indexOf(this) - 1) }?.type == MarkdownTokenTypes.HARD_LINE_BREAK

        private fun ASTNode.isBlankLineBeyondTheFirstBetweenBlocks(): Boolean {
            val siblings = parent?.takeIf { it.type == MarkdownElementTypes.MARKDOWN_FILE }?.children ?: return false
            val before = siblings.subList(0, siblings.indexOf(this))
            val after = siblings.subList(before.size + 1, siblings.size)
            val blockEndAndFirstBlankLineBehind = before.takeLastWhile { it.isEndOfLine() }.size >= 2
            val blockBefore = prose.afterBlock || before.any { !it.isEndOfLine() }
            val blockAfter = prose.beforeBlock || after.any { !it.isEndOfLine() }
            return blockEndAndFirstBlankLineBehind && blockBefore && blockAfter
        }

        private fun ASTNode.isEndOfLine(): Boolean = type == MarkdownTokenTypes.EOL
    }

    private val LEADING_BLOCK_TAGS = Regex("""^(\s*<(p|ul|ol|li|blockquote)(\s[^>]*)?>)+""")
    private val BLOCK_TAG = Regex("""<(p|ul|ol|blockquote)(\s[^>]*)?>""")
    private val ITEM_OPENING_PARAGRAPH = Regex("""(?<=<li>)<p>""")

    // Swing CSS has no :first-child.
    private fun markFirstBlocks(html: String): String =
        LEADING_BLOCK_TAGS.replace(html) { run -> BLOCK_TAG.replace(run.value, ::markedFirst) }
            .replace(ITEM_OPENING_PARAGRAPH, "<p class=\"first\">")

    private fun markedFirst(tag: MatchResult): String = "<${tag.groupValues[1]} class=\"first\"${tag.groupValues[2]}>"

    private fun toHtml(prose: Prose): String {
        val markdown = prose.markdown
        val flavour = Flavour(TypedLineBreaks(prose))
        val tree = parse(markdown, flavour)
        return HtmlGenerator(markdown, tree, flavour).generateHtml()
            .removePrefix("<body>").removeSuffix("</body>")
            .replace(GENERATED_TASK_CHECKBOX) { checkbox -> if (checkbox.groupValues[1].isEmpty()) "☐ " else "☑ " }
            .let(HtmlSanitizer::sanitize)
            // Added after sanitizing, so a body still cannot set any attribute.
            .replace("<table>", "<table cellspacing=\"0\">")
            .let(Reference::linkify)
            .let(::markFirstBlocks)
    }

    private fun htmlPane(project: Project, html: String, wrapWidth: Int): JComponent {
        val pane = editorPane(project, html, HTMLEditorKitBuilder().withWordWrapViewFactory().build())
        // Sized to the target width first so preferred height reflects wrapping.
        pane.setSize(wrapWidth, Int.MAX_VALUE)
        pane.alignmentX = Component.LEFT_ALIGNMENT
        return pane
    }

    private fun tablePane(project: Project, markdown: String, wrapWidth: Int): JComponent {
        // Left to itself a JEditorPane in a viewport shrinks to the viewport's
        // width whenever the table can wrap, so it would never scroll.
        val pane = object : JEditorPane() {
            override fun getScrollableTracksViewportWidth() = false
        }
        val kit = HTMLEditorKitBuilder().build()
        // Swing sizes a table a little narrower than its cells' text and wraps
        // them anyway; scrolling sideways is what this pane is for.
        kit.styleSheet.addRule("th, td { white-space: nowrap; }")
        editorPane(project, toHtml(Prose(markdown)), kit, pane)
        // An unsized pane reports the height of a narrower layout; measure at its own width.
        pane.setSize(pane.preferredSize.width, Int.MAX_VALUE)
        val natural = pane.preferredSize
        val scroll = JBScrollPane(pane, ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED)
        scroll.border = JBUI.Borders.empty()
        scroll.isOpaque = false
        scroll.viewport.isOpaque = false
        val scrollbar = if (natural.width > wrapWidth) scroll.horizontalScrollBar.preferredSize.height else 0
        val size = Dimension(minOf(natural.width, wrapWidth), natural.height + scrollbar)
        scroll.preferredSize = size
        scroll.maximumSize = size
        scroll.alignmentX = Component.LEFT_ALIGNMENT
        return scroll
    }

    private fun editorPane(project: Project, html: String, kit: HTMLEditorKit, pane: JEditorPane = JEditorPane()): JEditorPane {
        // Default HTML heading sizes are document scale; a 2x h1 in a margin
        // panel towers over the code it annotates.
        val base = JBUI.Fonts.label().size
        kit.styleSheet.addRule("h1 { font-size: ${(base * 1.2f).toInt()}pt; margin: 6px 0 2px 0; }")
        kit.styleSheet.addRule("h2 { font-size: ${(base * 1.1f).toInt()}pt; margin: 5px 0 2px 0; }")
        kit.styleSheet.addRule("h3, h4, h5, h6 { font-size: ${base}pt; margin: 4px 0 2px 0; }")
        // Swing ignores a table's border attribute here; it draws per-cell CSS borders.
        val grid = ColorUtil.toHtmlColor(JBColor.border())
        kit.styleSheet.addRule("th, td { border-width: 1px; border-style: solid; border-color: $grid; padding: 3px 6px; }")
        kit.styleSheet.addRule("th { text-align: left; }")
        kit.styleSheet.spaceBlocksApart()
        pane.editorKit = kit
        pane.isEditable = false
        pane.isOpaque = false
        pane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true)
        pane.font = JBUI.Fonts.label()
        // A caret that follows setText scrolls the host editor to the end of the thread.
        (pane.caret as? DefaultCaret)?.updatePolicy = DefaultCaret.NEVER_UPDATE
        pane.text = "<html><body>$html</body></html>"
        pane.addHyperlinkListener { e ->
            if (e.eventType == HyperlinkEvent.EventType.ACTIVATED) activate(project, e)
        }
        // Swing installs no context menu on a JEditorPane.
        pane.componentPopupMenu = JPopupMenu().also { menu ->
            val copy = JMenuItem("Copy").apply { addActionListener { pane.copy() } }
            val selectAll = JMenuItem("Select All").apply { addActionListener { pane.selectAll() } }
            menu.add(copy)
            menu.add(selectAll)
            menu.addPopupMenuListener(object : PopupMenuListener {
                override fun popupMenuWillBecomeVisible(e: PopupMenuEvent) {
                    copy.isEnabled = !pane.selectedText.isNullOrEmpty()
                }
                override fun popupMenuWillBecomeInvisible(e: PopupMenuEvent) {}
                override fun popupMenuCanceled(e: PopupMenuEvent) {}
            })
        }
        return pane
    }

    private fun StyleSheet.spaceBlocksApart() {
        addRule("p { margin-top: 10px; }")
        // Swing does not collapse margins, so a list keeps none below.
        addRule("ul, ol { margin-top: 3px; margin-bottom: 0; }")
        addRule("li { margin-top: 0; }")
        addRule("p.first, ul.first, ol.first, blockquote.first { margin-top: 0; }")
    }

    private fun activate(project: Project, click: HyperlinkEvent) {
        val target = click.description ?: return
        val reference = Reference.parse(target)
        val url = click.url
        when {
            reference is Parsed.Ok -> reference.value?.let { follow(project, it, click) }
            reference is Parsed.Invalid && Reference.looksLike(target) -> warn(reference.reason, click)
            url != null && url.protocol.lowercase() in WEB_PROTOCOLS -> BrowserUtil.browse(url)
            url != null -> warn("Only http and https links open from the margin.", click)
            target.startsWith('#') -> Unit
            else -> when (val link = CodeLink.parse(target)) {
                is Parsed.Ok -> CodeLinkNavigator.navigateTo(project, link.value, onUnresolved = { warn(it, click) })
                is Parsed.Invalid -> warn(link.reason, click)
            }
        }
    }

    private fun follow(project: Project, reference: Reference, click: HyperlinkEvent) {
        val problem = when (val resolution = reference.resolveIn(MarginalisStore.getInstance(project).threads.all())) {
            is Resolution.Found -> return WalkthroughNavigator.navigateTo(
                project,
                resolution.referent.thread,
                revealing = resolution.referent.message,
                onNotShown = { warn(it, click) },
            )
            is Resolution.Ambiguous -> "${resolution.summary} in this project"
            Resolution.Unknown -> "$reference names no thread or message in this project"
        }
        warn(problem, click)
    }

    private fun warn(problem: String, click: HyperlinkEvent) {
        val source = click.source as JComponent
        JBPopupFactory.getInstance()
            .createHtmlTextBalloonBuilder(StringUtil.escapeXmlEntities(problem), MessageType.WARNING, null)
            .createBalloon()
            .show((click.inputEvent as? MouseEvent)?.let(::RelativePoint) ?: RelativePoint.getCenterOf(source), Balloon.Position.above)
    }

    private fun codeBlock(project: Project, language: String?, code: String, wrapWidth: Int, indent: Int = 0): JComponent {
        val document = EditorFactory.getInstance().createDocument(code)
        val field = EditorTextField(document, project, CodeFenceFileTypes.of(language), true, false)
        field.addSettingsProvider { editor ->
            editor.installPopupHandler(
                ContextMenuPopupHandler.Simple(
                    DefaultActionGroup(
                        ActionManager.getInstance().getAction(IdeActions.ACTION_EDITOR_COPY),
                        ActionManager.getInstance().getAction(IdeActions.ACTION_SELECT_ALL),
                    ),
                ),
            )
            editor.settings.isUseSoftWraps = wraps
        }
        field.border = JBUI.Borders.customLine(JBColor.border(), 1)
        // Held at the prose's width, a wrapping field leaves its pane nothing to scroll.
        if (wraps) field.setPreferredWidth(wrapWidth - indent)
        return scrollingSideways(field, wrapWidth, indent)
    }

    private val wraps: Boolean get() = MarginalisSettings.getInstance().state.wrapLongCodeLines

    /** The field keeps its natural width and scrolls sideways once that is wider than the prose wraps. */
    private fun scrollingSideways(field: EditorTextField, wrapWidth: Int, indent: Int): JComponent {
        val codeWidth = wrapWidth - indent
        // Sized on demand: the field measures its code only once its editor exists.
        val scroll = object : JBScrollPane(field, ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED) {
            override fun getPreferredSize(): Dimension {
                val natural = field.preferredSize
                val scrollbar = if (natural.width > codeWidth) horizontalScrollBar.preferredSize.height else 0
                return Dimension(indent + minOf(natural.width, codeWidth), natural.height + scrollbar)
            }

            override fun getMaximumSize(): Dimension = preferredSize
        }
        scroll.border = JBUI.Borders.emptyLeft(indent)
        scroll.isOpaque = false
        scroll.viewport.isOpaque = false
        scroll.alignmentX = Component.LEFT_ALIGNMENT
        return scroll
    }
}

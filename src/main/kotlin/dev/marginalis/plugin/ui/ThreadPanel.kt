package dev.marginalis.plugin.ui

import com.intellij.icons.AllIcons
import com.intellij.ide.BrowserUtil
import com.intellij.ide.SelectInContext
import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionToolbar
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CustomShortcutSet
import com.intellij.openapi.actionSystem.DataSink
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.IdeActions
import com.intellij.openapi.actionSystem.KeyboardShortcut
import com.intellij.openapi.actionSystem.Separator
import com.intellij.openapi.actionSystem.ToggleAction
import com.intellij.openapi.actionSystem.toolbarLayout.ToolbarLayoutStrategy
import com.intellij.openapi.actionSystem.UiDataProvider
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationActivationListener
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.command.undo.UndoManager
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.editor.impl.ContextMenuPopupHandler
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.wm.IdeFrame
import com.intellij.ui.EditorTextField
import com.intellij.ui.JBColor
import com.intellij.ui.SimpleListCellRenderer
import com.intellij.ui.components.ActionLink
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBOptionButton
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import dev.marginalis.core.Addressee
import dev.marginalis.core.AtMention
import dev.marginalis.core.Author
import dev.marginalis.core.CommentThread
import dev.marginalis.core.Face
import dev.marginalis.core.FaceKey
import dev.marginalis.core.Faces
import dev.marginalis.core.FoldingPrefs
import dev.marginalis.core.Identities
import dev.marginalis.core.Identity
import dev.marginalis.core.Intent
import dev.marginalis.core.LeavingAStep
import dev.marginalis.core.LiveThread
import dev.marginalis.core.Mark
import dev.marginalis.core.Message
import dev.marginalis.core.Opened
import dev.marginalis.core.OpeningLine
import dev.marginalis.core.People
import dev.marginalis.core.Reference
import dev.marginalis.core.Relayed
import dev.marginalis.core.SendOption
import dev.marginalis.core.Severity
import dev.marginalis.core.ThreadFolding
import dev.marginalis.core.ThreadStatus
import dev.marginalis.core.WebLink
import dev.marginalis.plugin.avatars.AvatarsListener
import dev.marginalis.plugin.settings.MarginalisSettings
import dev.marginalis.plugin.store.Authors
import dev.marginalis.plugin.store.MarginalisStore
import dev.marginalis.plugin.ui.diff.ReviewDiffSteps
import dev.marginalis.plugin.ui.toolwindow.MarginalisToolWindow
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Cursor
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.KeyboardFocusManager
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.datatransfer.StringSelection
import java.awt.event.ActionEvent
import java.awt.event.FocusAdapter
import java.awt.event.FocusEvent
import java.awt.event.HierarchyEvent
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.time.format.DateTimeFormatter
import javax.swing.AbstractAction
import javax.swing.Action
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.Icon
import javax.swing.JComponent
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.KeyStroke
import javax.swing.SwingConstants
import javax.swing.SwingUtilities
import javax.swing.Timer
import kotlin.math.roundToInt

internal const val RELAYED_STAYS_DELETED = "This removes it from the margin only (GitHub is untouched), and relaying the PR again won't bring it back."

class ThreadPanel(
    private val project: Project,
    private val editor: Editor?,
    private val thread: CommentThread,
    private val ensureStored: () -> Unit,
    private val onClose: () -> Unit,
    private val hostWidth: () -> Int,
    private val mayMarkRead: (clickedInto: Boolean) -> Boolean = { true },
    private val newTags: (CommentThread) -> Set<String> = { emptySet() },
    private val onDraftPresenceChanged: () -> Unit = {},
    private val onWidthDragged: ((Int) -> Unit)? = null,
) : JPanel(BorderLayout()), UiDataProvider {

    val threadId: String get() = thread.id

    private val messagesBox = Box.createVerticalBox()
    private val messageComponents = mutableMapOf<String, JComponent>()
    private val foldToggles = mutableMapOf<String, JComponent>()
    private val statusLabel = ThreadStatusLabel()
    private val liveLabel = JBLabel().apply {
        font = JBUI.Fonts.smallFont()
        border = JBUI.Borders.emptyRight(6)
    }
    private var livePulseDim = false
    private val livePulse = Timer(LIVE_PULSE_MILLIS) {
        livePulseDim = !livePulseDim
        liveLabel.foreground = if (livePulseDim) UIUtil.getContextHelpForeground() else LIVE_COLOR
    }

    private val submitAction = object : AbstractAction("Submit") {
        override fun actionPerformed(e: ActionEvent?) = submit()
    }
    private val commentOnFileAction = object : AbstractAction("Comment on file instead") {
        override fun actionPerformed(e: ActionEvent?) = submitWiderThan(file = thread.file)
    }
    private val commentOnProjectAction = object : AbstractAction("Comment on project instead") {
        override fun actionPerformed(e: ActionEvent?) = submitWiderThan(file = null)
    }
    private val handBack = MarginalisStore.getInstance(project).handBack
    // The option popup reads a single "&" as a mnemonic marker; "&&" shows one "&".
    private val submitAndSendRoundAction = object : AbstractAction("Submit && send round") {
        override fun actionPerformed(e: ActionEvent?) {
            if (replyArea.text.isBlank()) return
            sendReply()
            MarginalisStore.getInstance(project).recordHandBack()
        }
    }
    private val sendButton = JBOptionButton(submitAction, arrayOf(submitAndSendRoundAction))
    private val replyRow = JPanel(BorderLayout()).apply {
        isOpaque = false
        border = JBUI.Borders.emptyTop(4)
    }
    private lateinit var composerHolder: JComponent
    private lateinit var composerActions: JComponent
    private lateinit var collapsedReply: JComponent
    private val agreeLink = ActionLink("Agree") { agree() }.apply {
        icon = MarginalisIcons.Agree
        font = JBUI.Fonts.smallFont()
        border = JBUI.Borders.emptyLeft(12)
    }
    private var agreeableId: String? = null
    private var openMessages: List<Message> = emptyList()
    private var rendered: Rendering? = null
    var showsNewTags = false
        private set
    private var whileAttached: Disposable? = null
    private var composerExpanded = false
    // The header's actions read these fields while they update in the background.
    @Volatile
    private var addressee: Addressee? = null
    @Volatile
    private var agentNames: Map<String, String> = emptyMap()
    private val addresseeLink = ActionLink("") {
        addressTo(null)
        saveDraft()
    }.apply {
        toolTipText = "Click to address everyone instead"
    }
    private val cancelEditLink = ActionLink("Cancel") { cancelEdit() }

    private val replyArea = EditorTextField("", project, CodeFenceFileTypes.of("markdown")).apply {
        setOneLineMode(false)
        addDocumentListener(object : DocumentListener {
            override fun documentChanged(event: DocumentEvent) {
                editor?.let { ComposerFenceHighlighter.repaint(it, project) }
                if (event.newFragment.toString() == "@" && editingMessageId == null &&
                    !UndoManager.getInstance(project).isUndoOrRedoInProgress &&
                    AtMention.startsAt(event.document.text, event.offset)
                ) {
                    ApplicationManager.getApplication().invokeLater { pickAddressee(event.offset) }
                }
            }
        })
        addSettingsProvider { composerEditor ->
            composerEditor.settings.isUseSoftWraps = true
            ComposerFenceHighlighter.repaint(composerEditor, project)
            composerEditor.installPopupHandler(
                ContextMenuPopupHandler.Simple(
                    DefaultActionGroup(
                        ActionManager.getInstance().getAction(IdeActions.ACTION_EDITOR_CUT),
                        ActionManager.getInstance().getAction(IdeActions.ACTION_EDITOR_COPY),
                        ActionManager.getInstance().getAction(IdeActions.ACTION_EDITOR_PASTE),
                        ActionManager.getInstance().getAction(IdeActions.ACTION_SELECT_ALL),
                    ),
                ),
            )
            composerEditor.contentComponent.addKeyListener(object : KeyAdapter() {
                override fun keyPressed(e: KeyEvent) {
                    if (e.keyCode == KeyEvent.VK_ENTER && (e.isMetaDown || e.isControlDown)) {
                        e.consume()
                        submit()
                    }
                    if (e.keyCode == KeyEvent.VK_ESCAPE) {
                        e.consume()
                        closeInnermost()
                    }
                }
            })
        }
    }
    private var editingMessageId: String? = null
    @Volatile
    private var level = ThreadFolding.Level.DEFAULT
    private val keptOpen = mutableSetOf<String>()
    private val readWhileOpen = mutableSetOf<String>()
    private var foldedBy: FoldingPrefs? = null
    private var messagesRendered: Set<String>? = null
    private val openedHere = mutableSetOf<String>()
    private val foldedHere = mutableSetOf<String>()
    private val revealedHere = mutableSetOf<String>()
    private val openedWhileUnread = mutableSetOf<String>()
    private var headerToolbar: ActionToolbar? = null

    init {
        val walkthroughColour = WalkthroughColours.of(project, listOf(thread))
        val accent = when {
            thread.severity == Severity.BLOCKER -> JBColor(Color(0xDB, 0x58, 0x60), Color(0xC7, 0x54, 0x50))
            walkthroughColour != null -> walkthroughColour
            thread.severity == Severity.NIT -> JBColor(Color(0xB8, 0xB8, 0xB8), Color(0x5E, 0x61, 0x64))
            else -> JBColor(Color(0x9C, 0x27, 0xB0), Color(0xCE, 0x93, 0xD8))
        }
        border = JBUI.Borders.compound(
            JBUI.Borders.compound(
                JBUI.Borders.customLine(JBColor.border(), 1, 0, 1, 1),
                JBUI.Borders.customLine(accent, 0, 3, 0, 0),
            ),
            // The grip takes the right padding's place.
            JBUI.Borders.empty(8, 8, 8, if (onWidthDragged == null) 8 else 0),
        )
        background = UIUtil.getPanelBackground()

        val content = if (onWidthDragged == null) this else JPanel(BorderLayout()).apply { isOpaque = false }
        content.add(buildHeader(), BorderLayout.NORTH)
        content.add(messagesBox, BorderLayout.CENTER)
        content.add(buildReplyRow(), BorderLayout.SOUTH)
        if (onWidthDragged != null) {
            add(content, BorderLayout.CENTER)
            add(rightEdgeGrip(accent, onWidthDragged), BorderLayout.EAST)
        }
        // Submit must be a REGISTERED shortcut, not a KeyListener: the IDE's
        // key dispatcher routes ⌘⏎ to editor actions (Split Line on several
        // keymaps) before the component sees the event.
        object : DumbAwareAction() {
            override fun actionPerformed(e: AnActionEvent) = submit()
        }.registerCustomShortcutSet(
            CustomShortcutSet(
                KeyboardShortcut(KeyStroke.getKeyStroke("meta ENTER"), null),
                KeyboardShortcut(KeyStroke.getKeyStroke("control ENTER"), null),
            ),
            replyArea,
        )
        // Reading mode needs a focus home for Esc and the walk shortcuts.
        isFocusable = true
        addHierarchyListener { e ->
            if (e.changeFlags and HierarchyEvent.SHOWING_CHANGED.toLong() != 0L && isShowing) markReadIfSeenLater()
        }
        MarginalisStore.getInstance(project).drafts[thread.id]?.let {
            replyArea.text = it.text
            addressee = it.to
            setComposerExpanded(true)
        }
        replyArea.addDocumentListener(object : com.intellij.openapi.editor.event.DocumentListener {
            override fun documentChanged(event: com.intellij.openapi.editor.event.DocumentEvent) = saveDraft()
        })
        replyArea.addFocusListener(object : FocusAdapter() {
            override fun focusGained(e: FocusEvent) {
                reloadDraft()
                markRead()
            }
        })
        // The composer handles its own Esc: its editor consumes key events.
        registerKeyboardAction(
            { closeInnermost() },
            KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
            WHEN_ANCESTOR_OF_FOCUSED_COMPONENT,
        )
        MarginalisStore.getInstance(project).rememberedFoldView(thread.id)?.let(::restoreFoldView)
        refresh()
    }

    private fun closeInnermost() {
        if (!composerExpanded || isDraft()) return closeAndRefocus()
        if (editingMessageId != null) cancelEdit() else setComposerExpanded(false)
        // The composer just left the hierarchy; the panel is the focus home for the next Esc.
        requestFocusInWindow()
    }

    private fun cancelEdit() {
        leaveEdit()
        refresh()
    }

    private fun leaveEdit() {
        replyArea.text = MarginalisStore.getInstance(project).drafts[thread.id]?.text ?: ""
        editingMessageId = null
        setComposerExpanded(false)
    }

    override fun uiDataSnapshot(sink: DataSink) {
        sink[MarginalisDataKeys.THREAD] = thread
        sink.lazy(SelectInContext.DATA_KEY) { ThreadSelectInContext(project, thread) }
    }

    private fun closeAndRefocus() {
        onClose()
        editor?.contentComponent?.requestFocusInWindow()
    }

    /**
     * Never set preferredSize directly — an explicit value freezes the height
     * at construction time and the inlay squashes to a single line.
     */
    override fun getPreferredSize(): Dimension {
        val computed = super.getPreferredSize()
        return Dimension(panelWidth(), computed.height)
    }

    private fun panelWidth(): Int = hostWidth()

    private val gripRoom: Int get() = if (onWidthDragged == null) 0 else JBUI.scale(GRIP_WIDTH - 8)

    /** The strip along the right edge that widens the panel by a drag, as tall as the panel; hovered, it shows a bar. */
    private fun rightEdgeGrip(accent: Color, onWidthDragged: (Int) -> Unit): JComponent = object : JComponent() {
        private var hovered = false
        private var draggedFrom: Pair<Int, Int>? = null

        init {
            name = GRIP_NAME
            cursor = Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR)
            preferredSize = Dimension(JBUI.scale(GRIP_WIDTH), 0)
            val drag = object : MouseAdapter() {
                override fun mouseEntered(event: MouseEvent) = showBar(true)

                override fun mouseExited(event: MouseEvent) = showBar(false)

                override fun mousePressed(event: MouseEvent) {
                    draggedFrom = event.xOnScreen to this@ThreadPanel.width
                }

                override fun mouseDragged(event: MouseEvent) {
                    val (pressedAt, widthThen) = draggedFrom ?: return
                    onWidthDragged(widthThen + event.xOnScreen - pressedAt)
                    // Message bodies are laid out at the panel width, so they reflow only on a rebuild.
                    if (panelWidth() != this@ThreadPanel.width) refresh()
                }

                override fun mouseReleased(event: MouseEvent) {
                    draggedFrom = null
                    repaint()
                }
            }
            addMouseListener(drag)
            addMouseMotionListener(drag)
        }

        private fun showBar(shown: Boolean) {
            hovered = shown
            repaint()
        }

        override fun paintComponent(g: Graphics) {
            if (!hovered && draggedFrom == null) return
            val bar = JBUI.scale(3)
            g.color = accent
            g.fillRoundRect((width - bar) / 2, 0, bar, height, bar, bar)
        }
    }

    private fun buildHeader(): JComponent {
        statusLabel.font = JBUI.Fonts.smallFont()
        statusLabel.foreground = UIUtil.getContextHelpForeground()

        val left = JPanel().apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.X_AXIS)
            add(
                JBLabel(MarginalisIcons.mark(Mark.of(listOf(thread)))).apply {
                    toolTipText = thread.intent?.name?.lowercase() ?: "ordinary comment"
                },
            )
            add(Box.createHorizontalStrut(JBUI.scale(6)))
            if (thread.intent == Intent.FYI) {
                add(Chip(thread.label ?: "fyi", FYI_PILL, FYI_TEXT))
                add(Box.createHorizontalStrut(JBUI.scale(6)))
            }
            thread.severity?.let { severity ->
                add(Chip(severity.name.lowercase(), severityPill(severity), severityText(severity)))
                add(Box.createHorizontalStrut(JBUI.scale(8)))
            }
            add(statusLabel)
        }

        val right = JPanel().apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.X_AXIS)
            add(liveLabel)
            add(buildHeaderToolbar())
        }

        return JPanel(ThreadHeaderLayout(left, right)).apply {
            isOpaque = false
            add(left)
            add(right)
            border = JBUI.Borders.emptyBottom(6)
        }
    }

    private fun toggleResolved() {
        if (thread.status is ThreadStatus.Open) {
            // Capture the next thread in the walk BEFORE resolving: the walk holds only open threads.
            val next = nextInWalkIfAutoAdvancing()
            thread.resolve(Authors.user)
            MarginalisStore.getInstance(project).threads.notifyChanged(thread)
            if (next != null) {
                onClose()
                stayOrNavigateTo(next)
            }
        } else {
            thread.reopen()
            MarginalisStore.getInstance(project).threads.notifyChanged(thread)
        }
    }

    private fun buildHeaderToolbar(): JComponent {
        val unit = if (thread.order != null) "Step" else "Comment"
        val first = navAction("First $unit", AllIcons.Actions.Play_first) { walk, i ->
            walk.firstOrNull().takeIf { i != 0 }
        }
        val previous = navAction("Previous $unit", AllIcons.Actions.PreviousOccurence) { walk, i ->
            if (i != null && i > 0) walk[i - 1] else null
        }
        val next = navAction("Next $unit", AllIcons.Actions.NextOccurence) { walk, i ->
            if (i == null) walk.firstOrNull() else walk.getOrNull(i + 1)
        }
        val last = navAction("Last $unit", AllIcons.Actions.Play_last) { walk, i ->
            walk.lastOrNull().takeIf { i != walk.size - 1 }
        }
        val actionManager = ActionManager.getInstance()
        previous.registerCustomShortcutSet(
            actionManager.getAction(IdeActions.ACTION_PREVIOUS_OCCURENCE).shortcutSet, this,
        )
        next.registerCustomShortcutSet(
            actionManager.getAction(IdeActions.ACTION_NEXT_OCCURENCE).shortcutSet, this,
        )
        val group = DefaultActionGroup(
            first,
            previous,
            next,
            last,
            Separator.getInstance(),
            foldAction(),
            expandAction(),
            liveAction(),
            selectInToolWindowAction(),
            copyReferenceAction(),
            resolveAction(),
            deleteAction(),
            closeAction(),
        )
        val toolbar = ActionManager.getInstance().createActionToolbar("MarginalisThreadPanel", group, true)
        headerToolbar = toolbar
        toolbar.targetComponent = this
        toolbar.layoutStrategy = ToolbarLayoutStrategy.AUTOLAYOUT_STRATEGY
        toolbar.component.isOpaque = false
        return toolbar.component
    }

    private fun isDraft(): Boolean = MarginalisStore.getInstance(project).isDraft(thread)

    private fun resolveAction(): AnAction = object : AnAction() {
        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

        override fun update(e: AnActionEvent) {
            e.presentation.isEnabledAndVisible = !isDraft()
            if (thread.status is ThreadStatus.Open) {
                e.presentation.text = "Resolve"
                e.presentation.icon = AllIcons.General.GreenCheckmark
            } else {
                e.presentation.text = "Reopen"
                e.presentation.icon = MarginalisIcons.LineMark
            }
        }

        override fun actionPerformed(e: AnActionEvent) = toggleResolved()
    }

    private fun foldAction(): AnAction = levelAction("Fold All", AllIcons.Actions.Collapseall, ThreadFolding.Level::folded)

    private fun expandAction(): AnAction = levelAction("Expand All", AllIcons.Actions.Expandall, ThreadFolding.Level::expanded)

    private fun levelAction(name: String, icon: Icon, step: (ThreadFolding.Level) -> ThreadFolding.Level?): AnAction =
        object : AnAction(name, null, icon) {
            override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

            override fun update(e: AnActionEvent) {
                val next = step(level)
                e.presentation.isVisible = !isDraft() && thread.messages.isNotEmpty()
                e.presentation.isEnabled = next != null
                e.presentation.text = if (next == ThreadFolding.Level.DEFAULT) "Back to Default View" else name
            }

            override fun actionPerformed(e: AnActionEvent) {
                step(level)?.let(::showAt)
            }
        }

    private fun showAt(next: ThreadFolding.Level) {
        level = next
        openedHere.clear()
        foldedHere.clear()
        revealedHere.clear()
        openedWhileUnread.clear()
        rememberFoldView()
        refresh()
        headerToolbar?.updateActionsAsync()
        markReadIfSeenLater()
    }

    private fun liveAction(): AnAction = object : ToggleAction() {
        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

        override fun isSelected(e: AnActionEvent): Boolean = MarginalisStore.getInstance(project).isLive(thread)

        override fun setSelected(e: AnActionEvent, state: Boolean) =
            MarginalisStore.getInstance(project).setLive(thread, state, addressee)

        override fun update(e: AnActionEvent) {
            super.update(e)
            e.presentation.icon = AllIcons.Actions.Lightning
            e.presentation.isVisible = !isDraft() && thread.status !is ThreadStatus.Resolved
            e.presentation.isEnabled = isSelected(e) || liveAgentWaiting()
            val agent = liveAgentKey()?.let(::agentName) ?: "an agent"
            e.presentation.text = when {
                isSelected(e) -> "Live: each Submit wakes $agent with this thread"
                e.presentation.isEnabled -> "Go Live: each Submit wakes $agent with this thread"
                liveAgentKey() == null && handBack.waitingAgents.size > 1 -> "Several agents are listening — @ one to go live"
                else -> "No agent is listening — live needs $agent waiting"
            }
        }
    }

    private fun liveAgentKey(): String? = MarginalisStore.getInstance(project).liveAgentKey(thread, addressee)

    private fun liveAgentWaiting(): Boolean {
        val key = liveAgentKey() ?: return false
        return handBack.waitingAgents.any { it.receiptKey == key }
    }

    private fun agentName(key: String): String = agentNames[key] ?: key

    private fun refreshLive() {
        val key = liveAgentKey()
        val listening = liveAgentWaiting()
        val working = key != null && !listening &&
            LiveThread.isWorking(thread.messages, key, handBack.liveDeliveredAt(key, thread.id))
        liveLabel.text = when {
            !MarginalisStore.getInstance(project).isLive(thread) || key == null -> ""
            listening -> "${agentName(key)} is listening"
            working -> "${agentName(key)} is working…"
            else -> ""
        }
        liveLabel.isVisible = liveLabel.text.isNotEmpty()
        val pulsing = liveLabel.isVisible && working && watchingThread != null
        if (pulsing) {
            livePulse.start()
        } else {
            livePulse.stop()
            livePulseDim = false
            liveLabel.foreground = LIVE_COLOR
        }
    }

    private fun deleteAction(): AnAction = object : AnAction("Delete Thread", null, AllIcons.Actions.GC) {
        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

        override fun update(e: AnActionEvent) {
            e.presentation.isEnabledAndVisible = !isDraft()
        }

        override fun actionPerformed(e: AnActionEvent) {
            val answer = Messages.showYesNoDialog(
                project,
                "Delete this thread (${thread.messages.size} message(s))? " +
                    "Unlike resolving, deletion keeps no record. This cannot be undone." +
                    if (thread.isRelayedRoot) " $RELAYED_STAYS_DELETED" else "",
                "Delete Margin Thread",
                Messages.getWarningIcon(),
            )
            if (answer != Messages.YES) return
            MarginalisStore.getInstance(project).threads.delete(thread.id)
            closeAndRefocus()
        }
    }

    private fun copyReferenceAction(): AnAction = object : AnAction("Copy Reference", null, AllIcons.Actions.Copy) {
        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

        override fun update(e: AnActionEvent) {
            e.presentation.isEnabledAndVisible = !isDraft()
            e.presentation.description = "Copy ${Reference.of(thread.id)} to cite this thread"
        }

        override fun actionPerformed(e: AnActionEvent) = copyReference(thread.id)
    }

    private fun selectInToolWindowAction(): AnAction =
        object : AnAction("Select in Marginalis", "Show this thread in the Marginalis tool window", AllIcons.General.Locate) {
            override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

            override fun update(e: AnActionEvent) {
                e.presentation.isEnabledAndVisible = !isDraft()
            }

            override fun actionPerformed(e: AnActionEvent) =
                MarginalisToolWindow.reveal(project, Opened.MarginThread(thread.id), focus = true)
        }

    private fun copyReference(id: String) {
        CopyPasteManager.getInstance().setContents(StringSelection(Reference.of(id).toString()))
    }

    fun reveal(message: Message) {
        if (openMessages.none { it.id == message.id }) {
            foldedHere -= message.id
            openedHere += message.id
            openedWhileUnread -= message.id
            rememberFoldView()
            refresh()
        }
        validate()
        messageComponents[message.id]?.let { it.scrollRectToVisible(Rectangle(it.size)) }
        markReadIfSeen()
    }

    private fun closeAction(): AnAction = object : AnAction("Close", null, AllIcons.Actions.Close) {
        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

        override fun actionPerformed(e: AnActionEvent) = closeAndRefocus()
    }

    private fun navAction(
        name: String,
        icon: Icon,
        target: (walk: List<CommentThread>, index: Int?) -> CommentThread?,
    ): AnAction = object : AnAction(name, null, icon) {
        override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

        override fun update(e: AnActionEvent) {
            val (walk, i) = WalkthroughNavigator.walkFrom(project, thread)
            e.presentation.isEnabled = target(walk, i) != null
        }

        override fun actionPerformed(e: AnActionEvent) {
            val (walk, i) = WalkthroughNavigator.walkFrom(project, thread)
            val destination = target(walk, i) ?: return
            when (MarginalisSettings.getInstance().leavingAStep) {
                LeavingAStep.FOLD -> stayOrNavigateTo(destination, closeThisPanel = onClose)
                LeavingAStep.KEEP_OPEN -> stayOrNavigateTo(destination, leaving = null)
            }
        }
    }

    private fun buildReplyRow(): JComponent {
        sendButton.font = JBUI.Fonts.smallFont()
        cancelEditLink.font = JBUI.Fonts.smallFont()
        addresseeLink.font = JBUI.Fonts.smallFont()
        val quoteLink = ActionLink("") { quoteIntoReply() }.apply {
            icon = AllIcons.Actions.MenuPaste
            toolTipText = "Quote code: insert the editor selection (or this thread's anchor) as a code block"
        }
        composerHolder = object : JPanel(BorderLayout()) {
            override fun getPreferredSize(): Dimension {
                val computed = super.getPreferredSize()
                return Dimension(computed.width, computed.height.coerceAtLeast(JBUI.scale(52)))
            }
        }.apply {
            isOpaque = false
            add(replyArea, BorderLayout.CENTER)
        }
        composerActions = JPanel(FlowLayout(FlowLayout.RIGHT, JBUI.scale(10), 0)).apply {
            isOpaque = false
            border = JBUI.Borders.emptyTop(2)
            add(addresseeLink)
            add(quoteLink)
            add(cancelEditLink)
            add(sendButton)
        }
        collapsedReply = JPanel(BorderLayout()).apply {
            isOpaque = false
            add(
                JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
                    isOpaque = false
                    add(ActionLink("Reply…") { focusReply() }.apply { font = JBUI.Fonts.smallFont() })
                    add(agreeLink)
                },
                BorderLayout.WEST,
            )
            add(
                JBLabel("⌘⏎ submits").apply {
                    font = JBUI.Fonts.smallFont()
                    foreground = UIUtil.getContextHelpForeground()
                    border = JBUI.Borders.emptyLeft(8)
                },
                BorderLayout.CENTER,
            )
        }
        setComposerExpanded(false)
        return replyRow
    }

    /** The inlay tracks the panel's preferred size, so revalidating is enough. */
    private fun setComposerExpanded(expanded: Boolean) {
        composerExpanded = expanded
        replyRow.removeAll()
        if (expanded) {
            replyRow.add(composerHolder, BorderLayout.CENTER)
            replyRow.add(composerActions, BorderLayout.SOUTH)
        } else {
            replyRow.add(collapsedReply, BorderLayout.CENTER)
        }
        replyRow.revalidate()
        replyRow.repaint()
    }

    private fun quoteIntoReply() {
        val quoted = editor?.selectionModel?.selectedText
            ?: thread.segment?.let { it.selection.ifEmpty { it.exact } }
            ?: thread.anchorText?.trim()
        if (quoted.isNullOrBlank()) return
        val lang = thread.file?.substringAfterLast('.', "") ?: ""
        val fence = "```$lang\n$quoted\n```\n"
        replyArea.text = when {
            replyArea.text.isBlank() -> fence
            replyArea.text.endsWith("\n") -> replyArea.text + fence
            else -> replyArea.text + "\n" + fence
        }
        focusReply()
    }

    private fun submit() {
        sendReply()?.let { MarginalisStore.getInstance(project).wakeLive(thread, it.to) }
    }

    private fun sendReply(): Message? {
        val body = replyArea.text.trim()
        if (body.isEmpty()) return null

        val editing = editingMessageId?.let { id -> thread.messages.find { it.id == id } }
        if (editing != null) {
            // An agent may have read the original mid-edit; once read, it is record.
            val applied = !editing.seenByAnyAgent
            if (applied) {
                editing.body = body
                // A Message can't bump its thread; without touch() a cursor sweep misses the revision.
                thread.touch()
            }
            leaveEdit()
            MarginalisStore.getInstance(project).threads.notifyChanged(thread)
            return editing.takeIf { applied }
        }

        ensureStored()
        val sent = Message(Authors.user, body, to = addressee)
        thread.addMessage(sent)
        addressTo(null)
        replyArea.text = ""
        setComposerExpanded(false)
        MarginalisStore.getInstance(project).drafts.remove(thread.id)
        markRead()
        MarginalisStore.getInstance(project).threads.notifyChanged(thread)
        return sent
    }

    private fun agree() {
        val agreed = thread.agreeable()?.takeIf { it.id == agreeableId }
        val agent = agreed?.author as? Author.Agent
        if (agent == null) {
            refresh()
            return
        }
        val agreement = Message.agreement(by = Authors.user, with = agent)
        markRead()
        thread.addMessage(agreement)
        MarginalisStore.getInstance(project).threads.notifyChanged(thread)
        MarginalisStore.getInstance(project).wakeLive(thread, agreement.to)
    }

    fun markReadIfSeen() {
        if (!mayMarkRead(false) || !isShowing || visibleRect.isEmpty || !ApplicationManager.getApplication().isActive) return
        markRead(openMessages.filterNot { it.markedUnreadByUser })
    }

    fun markRead() {
        if (mayMarkReadOnClickingInto()) markRead(openMessages)
    }

    fun markReadWhatWasMarkedUnread() {
        if (mayMarkReadOnClickingInto()) markRead(openMessages.filter { it.markedUnreadByUser })
    }

    private fun mayMarkReadOnClickingInto(): Boolean =
        mayMarkRead(true) && !isDraft() && ApplicationManager.getApplication().isActive

    private fun markRead(shown: List<Message>) {
        if (thread.markReadByUser(shown)) MarginalisStore.getInstance(project).threads.notifyChanged(thread)
    }

    private fun markReadIfSeenLater() {
        ApplicationManager.getApplication().invokeLater { markReadIfSeen() }
    }

    private fun submitWiderThan(file: String?) {
        val body = replyArea.text.trim()
        if (body.isEmpty()) return
        val store = MarginalisStore.getInstance(project)
        val wider = CommentThread(file, line = null, anchorText = null, segment = thread.segment)
        val sent = Message(Authors.user, body, to = addressee)
        wider.addMessage(sent)
        replyArea.text = ""
        store.drafts.remove(thread.id)
        onClose()
        store.threads.add(wider)
        store.wakeLive(wider, sent.to)
        stayOrNavigateTo(wider)
    }

    private fun stayOrNavigateTo(target: CommentThread, closeThisPanel: () -> Unit = {}, leaving: CommentThread? = thread) {
        val here = editor
        val reviewIsLoadingAStep = here != null && ReviewDiffSteps.isLoadingAStepIn(project, here)
        if (here != null && reviewIsLoadingAStep && ReviewDiffSteps.switchTo(project, here, target, leaving, onShown = closeThisPanel)) return
        if (here != null && WalkthroughNavigator.navigateWithin(here, project, target, beforeMoving = closeThisPanel)) return
        if (here != null && !reviewIsLoadingAStep && ReviewDiffSteps.switchTo(project, here, target, leaving, onShown = closeThisPanel)) return
        WalkthroughNavigator.navigateTo(project, target, onShown = closeThisPanel)
    }

    private fun pickAddressee(atOffset: Int) {
        val composerEditor = replyArea.editor ?: return
        val agents = knownAgents()
        if (agents.isEmpty()) return
        JBPopupFactory.getInstance()
            .createPopupChooserBuilder(agents)
            .setTitle("Address To")
            .setNamerForFiltering { agent -> "${agent.name.orEmpty()} ${agent.id}" }
            .setRenderer(
                object : SimpleListCellRenderer<Identity.Agent>() {
                    override fun customize(
                        list: JList<out Identity.Agent>,
                        agent: Identity.Agent,
                        index: Int,
                        selected: Boolean,
                        hasFocus: Boolean,
                    ) {
                        text = agent.name?.let { "$it  ·  ${agent.id}" } ?: agent.id
                    }
                },
            )
            .setItemChosenCallback { agent ->
                val document = composerEditor.document
                val mentionEnd = maxOf(composerEditor.caretModel.offset, atOffset + 1)
                if (document.charsSequence.getOrNull(atOffset) == '@' && mentionEnd <= document.textLength) {
                    WriteCommandAction.runWriteCommandAction(project) { document.deleteString(atOffset, mentionEnd) }
                }
                addressTo(Addressee.Agent(agent.id))
                saveDraft()
            }
            .createPopup()
            .showInBestPositionFor(composerEditor)
    }

    private fun knownAgents(): List<Identity.Agent> =
        Identities.of(MarginalisStore.getInstance(project).threads.all(), Authors.user, handBack.waitingAgents)
            .filterIsInstance<Identity.Agent>()

    private fun refreshAgentNames() {
        agentNames = handBack.waitingAgents.associate { it.receiptKey to it.displayName } +
            Identities.namesByKey(MarginalisStore.getInstance(project).threads.all())
    }

    private fun addressTo(to: Addressee?) {
        addressee = to
        addresseeLink.isVisible = to != null && editingMessageId == null
        addresseeLink.text = to?.let { "@${addresseeName(it)} ✕" } ?: ""
        refreshLive()
    }

    private fun reloadDraft() {
        if (editingMessageId != null) return
        val saved = MarginalisStore.getInstance(project).drafts[thread.id]
        addressTo(saved?.to)
        if (replyArea.text != (saved?.text ?: "")) replyArea.text = saved?.text ?: ""
    }

    private fun saveDraft() {
        if (editingMessageId != null) return // edits restore the original on cancel, not a draft
        val drafts = MarginalisStore.getInstance(project).drafts
        val heldDraft = !drafts[thread.id]?.text.isNullOrBlank()
        val text = replyArea.text
        if (text.isBlank() && addressee == null) {
            drafts.remove(thread.id)
        } else {
            drafts[thread.id] = MarginalisStore.Draft(text, addressee)
        }
        if (heldDraft == text.isBlank()) onDraftPresenceChanged()
    }

    private fun addresseeName(to: Addressee): String = when (to) {
        Addressee.User -> Authors.user.displayName
        is Addressee.Agent -> agentNames[to.key] ?: to.key
    }

    val composer: JComponent get() = replyArea

    val isEditing: Boolean get() = editingMessageId != null

    fun focusReply() {
        if (!composerExpanded) setComposerExpanded(true)
        replyArea.requestFocusInWindow()
    }

    fun focusDefault() {
        if (isDraft() || replyArea.text.isNotBlank()) focusReply() else requestFocusInWindow()
        markReadIfSeen()
    }

    private fun nextInWalkIfAutoAdvancing(): CommentThread? {
        if (!MarginalisSettings.getInstance().state.walkthroughAutoAdvance) return null
        val (walk, i) = WalkthroughNavigator.walkFrom(project, thread)
        return i?.let { walk.getOrNull(it + 1) }
    }

    private fun messageTimeFormatter(): DateTimeFormatter = MarginalisSettings.getInstance().timeFormat.formatter()

    private fun openStatus(): String {
        if (thread.order != null) return stepStatus("open")
        val (walk, i) = WalkthroughNavigator.walkFrom(project, thread)
        return if (i != null && walk.size > 1) "open · comment ${i + 1}/${walk.size}" else "open"
    }

    /** Steps use the stable total so they agree with the tool window's (n/total) as steps resolve. */
    private fun stepStatus(status: String): String {
        val order = thread.order ?: return status
        val title = StringUtil.escapeXmlEntities(WalkthroughNavigator.title(project, thread))
        val position = WalkthroughNavigator.stableTotal(project, thread)?.let { " ($order/$it)" }.orEmpty()
        return "<html>${StringUtil.escapeXmlEntities(status)} · <b>$title</b>$position</html>"
    }

    private fun refreshSendOptions() {
        sendButton.options = SendOption.offered(
            thread,
            isDraft = isDraft(),
            isEditing = editingMessageId != null,
            anyoneListening = handBack.canSubmitRound,
        ).map {
            when (it) {
                SendOption.SEND_ROUND -> submitAndSendRoundAction
                SendOption.COMMENT_ON_FILE -> commentOnFileAction
                SendOption.COMMENT_ON_PROJECT -> commentOnProjectAction
            }
        }.toTypedArray()
    }

    private val onWaitersChanged: () -> Unit = {
        ApplicationManager.getApplication().invokeLater {
            if (!project.isDisposed) {
                refreshSendOptions()
                refreshLive()
            }
        }
    }

    private var watchingThread: AutoCloseable? = null
    private val threadUpdate = CoalescedEdtRunner(project) {
        if (watchingThread == null) return@CoalescedEdtRunner
        if (isDeleted()) {
            onClose()
        } else {
            if (currentRendering() != rendered) refresh()
            markReadIfSeen()
        }
    }

    private fun isDeleted(): Boolean = MarginalisStore.getInstance(project).threads.byId(thread.id) == null && !isDraft()

    private fun catchUpOnChangesMissedInABackgroundTab() = threadUpdate.request()

    private fun currentRendering() = Rendering(
        MarginalisStore.getInstance(project).threads.revisionOf(thread.id),
        thread.messages.map { it.seenBy.toSet() },
        statusText(),
    )

    private fun statusText(): String = when {
        isDraft() -> "new comment — unsent"
        thread.status is ThreadStatus.Open -> openStatus()
        thread.status is ThreadStatus.Resolved -> stepStatus("resolved by ${thread.resolvedBy?.displayName ?: "?"}")
        else -> stepStatus("orphaned (anchor deleted)")
    }

    override fun addNotify() {
        super.addNotify()
        handBack.addListener(onWaitersChanged)
        watchingThread = MarginalisStore.getInstance(project).threads.watch(thread.id) { threadUpdate.request() }
        refreshSendOptions()
        refreshLive()
        val attached = Disposer.newDisposable(MarginalisStore.getInstance(project), "Marginalis thread panel")
        whileAttached = attached
        MarginalisStore.getInstance(project).onLiveChange(attached, onWaitersChanged)
        ApplicationManager.getApplication().messageBus.connect(attached).subscribe(
            ApplicationActivationListener.TOPIC,
            object : ApplicationActivationListener {
                override fun applicationActivated(ideFrame: IdeFrame) = markReadIfSeenLater()
            },
        )
        ApplicationManager.getApplication().messageBus.connect(attached)
            .subscribe(AvatarsListener.TOPIC, AvatarsListener { repaint() })
        editor?.scrollingModel?.addVisibleAreaListener({ markReadIfSeen() }, attached)
        catchUpOnChangesMissedInABackgroundTab()
    }

    override fun removeNotify() {
        whileAttached?.let(Disposer::dispose)
        whileAttached = null
        livePulse.stop()
        handBack.removeListener(onWaitersChanged)
        watchingThread?.close()
        watchingThread = null
        super.removeNotify()
    }

    fun refresh() {
        rendered = currentRendering().also { statusLabel.text = it.status }
        // "Submit", not "Send": nothing is transmitted — the message waits in
        // the local store for the agent's next read.
        submitAction.putValue(
            Action.NAME,
            when {
                editingMessageId != null -> "Save"
                thread.messages.isEmpty() -> "Submit"
                else -> "Reply"
            },
        )
        refreshSendOptions()
        cancelEditLink.isVisible = editingMessageId != null
        val agreeable = thread.agreeable()
        agreeableId = agreeable?.id
        agreeLink.isVisible = agreeable != null && !isDraft()
        agreeLink.toolTipText = agreeable?.let { "Agree with ${it.author.displayName}: replies \"Agreed.\"; the agent then says whether it takes it on" }
        refreshAgentNames()
        addressTo(addressee)
        replyArea.setPlaceholder(
            when {
                thread.messages.isNotEmpty() -> "Reply… (⌘⏎ to submit)"
                thread.isProjectLevel -> "Comment on this project… (⌘⏎ to submit)"
                thread.isFileLevel -> "Comment on this file… (⌘⏎ to submit)"
                else -> "Comment on this line… (⌘⏎ to submit)"
            },
        )

        val messageWithFocusedToggle = messageWithFocusedToggle()
        takeInArrivals()
        messagesBox.removeAll()
        messageComponents.clear()
        foldToggles.clear()
        val timeFormat = messageTimeFormatter()
        val people = MarginalisSettings.getInstance().people
        val faces = Authors.facesOf(people)
        var previous: Message? = null
        var previousOpen: Message? = null
        var githubBlock: JPanel? = null
        val foldingPrefs = MarginalisSettings.getInstance().foldingPrefs
        releaseKeptOpenOnNewFoldingPrefs(foldingPrefs)
        val rows = ThreadFolding.rows(thread.messages, currentView(), foldingPrefs)
        openMessages = rows.filterIsInstance<ThreadFolding.Row.Open>().map { it.message }
        if (level == ThreadFolding.Level.DEFAULT) {
            val keptInView = openMessages.filterNot { it.id in openedHere }
            keptInView.mapTo(keptOpen) { it.id }
            keptInView.filterNot { it.readByUser }.mapTo(readWhileOpen) { it.id }
        }
        val tagged = newTags(thread)
        showsNewTags = openMessages.any { it.id in tagged }
        for (row in rows) {
            val (message, folded) = when (row) {
                is ThreadFolding.Row.Open -> row.message to false
                is ThreadFolding.Row.Folded -> row.message to true
                is ThreadFolding.Row.Stack -> {
                    if (messagesBox.componentCount > 0) messagesBox.add(Box.createVerticalStrut(JBUI.scale(8)))
                    messagesBox.add(linkRow("Show ${row.messages.size} more messages") { revealStack(row.messages) })
                    githubBlock = null
                    previous = null
                    previousOpen = null
                    continue
                }
            }
            val grouped = !folded && message.continues(previousOpen)
            val relayed = message.relayed
            if (relayed == null || relayed.discussion != previous?.relayed?.discussion) {
                githubBlock = null
            } else if (githubBlock != null) {
                githubBlock.add(Box.createVerticalStrut(JBUI.scale(8)))
            }
            if (githubBlock == null && messagesBox.componentCount > 0) {
                messagesBox.add(Box.createVerticalStrut(JBUI.scale(if (grouped) 2 else 8)))
            }
            if (relayed != null && githubBlock == null) {
                githubBlock = githubBlock(relayed).also { messagesBox.add(it) }
            }
            val component = if (folded) {
                foldedRow(message, timeFormat, people, faces)
            } else {
                messageComponent(
                    message, timeFormat, people, faces, showMeta = message.showsAvatar(previousOpen), isNew = message.id in tagged,
                )
            }
            messageComponents[message.id] = component
            (githubBlock ?: messagesBox).add(component)
            previous = message
            previousOpen = message.takeUnless { folded }
        }
        messageWithFocusedToggle?.let { foldToggles[it]?.requestFocusInWindow() }
        revalidate()
        repaint()
    }

    private fun messageWithFocusedToggle(): String? {
        val focused = setOfNotNull(
            KeyboardFocusManager.getCurrentKeyboardFocusManager().permanentFocusOwner,
            SwingUtilities.getWindowAncestor(this)?.mostRecentFocusOwner,
        )
        return foldToggles.entries.firstOrNull { it.value in focused }?.key
    }

    private fun foldMessage(id: String) {
        openedHere -= id
        openedWhileUnread -= id
        foldedHere += id
        rememberFoldView()
        refresh()
    }

    private fun openMessage(id: String) {
        val unfoldedBackToTheRule = foldedHere.remove(id) && opensByRule(id)
        if (!unfoldedBackToTheRule) openedHere += id
        rememberFoldView()
        refresh()
        markReadIfSeenLater()
    }

    private fun foldToggle(message: Message, folded: Boolean): JComponent {
        val name = if (folded) "Expand Message" else "Fold Message"
        return ActionLink("") {
            if (folded) openMessage(message.id) else foldMessage(message.id)
        }.apply {
            icon = if (folded) AllIcons.General.ArrowRight else AllIcons.General.ArrowDown
            toolTipText = name
            accessibleContext.accessibleName = name
            border = JBUI.Borders.emptyRight(4)
        }
    }

    private fun foldedRow(message: Message, timeFormat: DateTimeFormatter, people: People, faces: Faces): JComponent {
        val face = faces.of(message)
        val authorColor = AuthorColors.of(face.key)
        val toggle = foldToggle(message, folded = true).also { foldToggles[message.id] = it }
        val who = author(message, face, toggle, byline(message, face, people)).apply {
            border = JBUI.Borders.emptyRight(8)
        }
        return FoldedMessageRow(who, OpeningLine.of(message.body), timeFormat.format(message.createdAt)) { openMessage(message.id) }.apply {
            border = JBUI.Borders.compound(
                JBUI.Borders.customLine(authorColor, 0, 2, 0, 0),
                JBUI.Borders.emptyLeft(7),
            )
        }
    }

    private fun author(message: Message, face: Face, toggle: JComponent?, meta: String): JPanel = JPanel().apply {
        val relayed = message.relayed
        val authorColor = AuthorColors.of(face.key)
        isOpaque = false
        layout = BoxLayout(this, BoxLayout.X_AXIS)
        toggle?.let(::add)
        add(avatarLabel(face))
        add(Box.createHorizontalStrut(gapAfterAvatar()))
        add(
            JBLabel(meta).apply {
                font = JBUI.Fonts.smallFont().asBold()
                foreground = authorColor
                if (relayed != null) toolTipText = "@${relayed.login} on GitHub"
            },
        )
        val chip = when {
            relayed != null && face.key == FaceKey.User -> "on GitHub"
            relayed?.bot == true -> "bot"
            else -> null
        }
        chip?.let {
            add(Box.createHorizontalStrut(JBUI.scale(6)))
            add(Chip(it, QUIET_PILL, authorColor))
        }
        message.to?.let { to ->
            add(Box.createHorizontalStrut(JBUI.scale(6)))
            add(Chip("@${addresseeName(to)}", QUIET_PILL, AuthorColors.of(to)))
        }
    }

    private fun byline(message: Message, face: Face, people: People): String {
        val author = people.displayNameOf(message.author)
        return if (message.relayed == null) author else "${face.name} · via $author"
    }

    private fun avatarLabel(face: Face): JComponent = JBLabel(AvatarIcon(face, UIUtil::getPanelBackground)).apply {
        alignmentY = AvatarGeometries.current().tileCentreShare.toFloat()
    }

    private fun linkRow(text: String, onClick: () -> Unit): JComponent = JPanel(FlowLayout(FlowLayout.LEFT, 0, 0)).apply {
        isOpaque = false
        border = JBUI.Borders.emptyLeft(9)
        add(ActionLink(text) { onClick() })
        maximumSize = Dimension(Int.MAX_VALUE, preferredSize.height)
    }

    private fun restoreFoldView(left: ThreadFolding.View) {
        level = left.level
        openedHere += left.opened
        foldedHere += left.folded
        revealedHere += left.revealed
        openedWhileUnread += ThreadFolding.unreadToReopen(left, thread.messages)
    }

    private fun rememberFoldView() {
        MarginalisStore.getInstance(project).rememberFoldView(
            thread.id,
            ThreadFolding.View(level, opened = openedHere.toSet(), folded = foldedHere.toSet(), revealed = revealedHere.toSet()),
        )
    }

    private fun currentView() =
        ThreadFolding.View(level, keptOpen, editingMessageId, openedHere + openedWhileUnread, foldedHere, revealedHere)

    private fun opensByRule(id: String): Boolean =
        ThreadFolding.rows(thread.messages, currentView(), MarginalisSettings.getInstance().foldingPrefs)
            .any { it is ThreadFolding.Row.Open && it.message.id == id }

    private fun takeInArrivals() {
        messagesRendered?.let { rendered ->
            val arrivals = thread.messages.filterNot { it.id in rendered }.mapTo(mutableSetOf()) { it.id }
            if (arrivals.isEmpty()) return@let
            val stillOpen = ThreadFolding.keptOpenAfter(arrivals, keptOpen, thread.messages, level, readingAboveTheEnd())
            keptOpen.retainAll(stillOpen)
            keptOpen += stillOpen
            readWhileOpen += arrivals
        }
        messagesRendered = thread.messages.mapTo(mutableSetOf()) { it.id }
    }

    /** Laid out as before the arrivals: refresh() calls this before it rebuilds the rows. */
    private fun readingAboveTheEnd(): Boolean {
        val seen = visibleRect
        val lastRow = messagesBox.components.lastOrNull()
        if (!isShowing || seen.isEmpty || lastRow == null) return false
        return seen.maxY <= SwingUtilities.convertPoint(messagesBox, 0, lastRow.y, this).y
    }

    private fun releaseKeptOpenOnNewFoldingPrefs(prefs: FoldingPrefs) {
        if (foldedBy != null && prefs != foldedBy) keptOpen.retainAll(readWhileOpen)
        foldedBy = prefs
    }

    private fun revealStack(messages: List<Message>) {
        messages.mapTo(revealedHere) { it.id }
        rememberFoldView()
        refresh()
    }

    private fun githubBlock(first: Relayed): JPanel = JPanel().apply {
        isOpaque = false
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        border = JBUI.Borders.compound(
            MarginalisPalette.githubDashedBorder(),
            JBUI.Borders.empty(4, 6, 6, 6),
        )
        val title = first.discussion?.let { "From GitHub · $it" } ?: "From GitHub"
        val heading = JBLabel(title, AllIcons.Vcs.Vendors.Github, SwingConstants.LEADING).apply {
            font = JBUI.Fonts.miniFont()
            foreground = UIUtil.getContextHelpForeground()
        }
        add(
            JPanel(BorderLayout()).apply {
                isOpaque = false
                border = JBUI.Borders.emptyBottom(4)
                add(heading, BorderLayout.WEST)
            },
        )
    }

    private fun agreementLine(message: Message, timeFormat: DateTimeFormatter): JComponent {
        val line = JBLabel(
            "${message.author.displayName} agreed · ${timeFormat.format(message.createdAt)}",
            MarginalisIcons.Agree,
            SwingConstants.LEADING,
        ).apply {
            font = JBUI.Fonts.smallFont()
            foreground = AuthorColors.USER
            if (message.seenByAnyAgent) toolTipText = seenByNames(message)
        }
        return JPanel(BorderLayout()).apply {
            isOpaque = false
            border = JBUI.Borders.emptyLeft(9)
            add(line, BorderLayout.WEST)
        }
    }

    private fun gapAfterAvatar(): Int =
        (JBUI.scale(6) - AvatarGeometries.current().trailingPadding).roundToInt().coerceAtLeast(0)

    private fun messageComponent(
        message: Message,
        timeFormat: DateTimeFormatter,
        people: People,
        faces: Faces,
        showMeta: Boolean,
        isNew: Boolean,
    ): JComponent {
        if (message.agrees) return agreementLine(message, timeFormat)
        val relayed = message.relayed
        val face = faces.of(message)
        val authorColor = AuthorColors.of(face.key)
        val byline = byline(message, face, people)
        val panel = JPanel(BorderLayout()).apply {
            isOpaque = isNew
            background = NEW_TINT
            border = JBUI.Borders.compound(
                JBUI.Borders.customLine(authorColor, 0, 2, 0, 0),
                JBUI.Borders.emptyLeft(7),
            )
        }
        val metaRow = JPanel(BorderLayout()).apply { isOpaque = false }
        val toggle = if (editingMessageId == message.id) null else foldToggle(message, folded = false).also { foldToggles[message.id] = it }
        if (showMeta) {
            metaRow.add(author(message, face, toggle, "$byline · ${timeFormat.format(message.createdAt)}"), BorderLayout.WEST)
        } else {
            panel.toolTipText = "$byline · ${timeFormat.format(message.createdAt)}"
            toggle?.let { metaRow.add(it, BorderLayout.WEST) }
        }

        val trailing = JPanel(FlowLayout(FlowLayout.RIGHT, JBUI.scale(6), 0)).apply { isOpaque = false }
        if (isNew) trailing.add(Chip("new", MarginalisPalette.ACCENT, NEW_TEXT))
        if (message.author is Author.User && !message.seenByAnyAgent && editingMessageId == null) {
            val editLink = ActionLink("Edit") {
                editingMessageId = message.id
                replyArea.text = message.body
                refresh()
                focusReply()
            }
            editLink.font = JBUI.Fonts.smallFont()
            trailing.add(editLink)
        } else if (editingMessageId == message.id) {
            metaRow.add(
                JBLabel("editing below ↓").apply {
                    font = JBUI.Fonts.smallFont()
                    foreground = UIUtil.getContextHelpForeground()
                },
                BorderLayout.EAST,
            )
            panel.add(metaRow, BorderLayout.NORTH)
            return panel
        } else if (message.author is Author.User && message.seenByAnyAgent) {
            trailing.add(
                JBLabel("✓ seen").apply {
                    font = JBUI.Fonts.smallFont()
                    foreground = JBColor(Color(0x2E, 0x7D, 0x32), Color(0xA5, 0xD6, 0xA7))
                    toolTipText = seenByNames(message)
                },
            )
        }
        relayed?.takeIf { WebLink.isBrowsable(it.url) }?.let { source ->
            trailing.add(
                ActionLink("↗") { if (WebLink.isBrowsable(source.url)) BrowserUtil.browse(source.url) }.apply {
                    font = JBUI.Fonts.smallFont()
                    toolTipText = "Open on GitHub: ${source.url}"
                },
            )
        }
        trailing.add(
            ActionLink("") { copyReference(message.id) }.apply {
                icon = AllIcons.Actions.Copy
                toolTipText = "Copy reference: ${Reference.of(message.id)}"
            },
        )
        metaRow.add(trailing, BorderLayout.EAST)
        // A conservative width, so heights only overestimate, never clip.
        val body = MarkdownRenderer.render(project, message.body, panelWidth() - JBUI.scale(if (relayed == null) 64 else 80) - gripRoom)
        panel.add(metaRow, BorderLayout.NORTH)
        panel.add(body, BorderLayout.CENTER)
        return panel
    }

    private fun seenByNames(message: Message): String {
        return "Seen by ${message.seenBy.sorted().joinToString(", ") { agentNames[it] ?: it }}"
    }

    private data class Rendering(val threadRevision: Long, val receipts: List<Set<String>>, val status: String)

    private class Chip(text: String, private val pill: JBColor, textColor: JBColor) : JBLabel(text) {

        init {
            font = JBUI.Fonts.miniFont().asBold()
            foreground = textColor
            border = JBUI.Borders.empty(1, 7)
            isOpaque = false
            maximumSize = preferredSize
        }

        override fun paintComponent(g: Graphics) {
            val g2 = g.create() as Graphics2D
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g2.color = pill
            g2.fillRoundRect(0, 0, width, height, height, height)
            g2.dispose()
            super.paintComponent(g)
        }
    }

    companion object {
        /** The component name of the strip that widens a panel by a drag. */
        const val GRIP_NAME = "marginalis.widenPanel"
        private const val GRIP_WIDTH = 17

        private val QUIET_PILL = JBColor(Color(0xE1, 0xE9, 0xF4), Color(0x36, 0x3E, 0x4B))
        private val FYI_PILL = JBColor(Color(0x8A, 0x94, 0xA6, 0x4D), Color(0x8A, 0x94, 0xA6, 0x59))
        private val FYI_TEXT = JBColor(Color(0x46, 0x53, 0x6A), Color(0xB9, 0xC4, 0xD8))

        private fun severityPill(severity: Severity): JBColor = when (severity) {
            Severity.BLOCKER -> JBColor(Color(0xDB, 0x58, 0x60), Color(0xC7, 0x54, 0x50))
            Severity.NIT -> JBColor(Color(0xE8, 0xE8, 0xE8), Color(0x4E, 0x51, 0x57))
        }

        private fun severityText(severity: Severity): JBColor = when (severity) {
            Severity.BLOCKER -> JBColor(Color.WHITE, Color(0xF5, 0xE3, 0xE3))
            Severity.NIT -> JBColor(Color(0x59, 0x59, 0x59), Color(0xBD, 0xBD, 0xBD))
        }

        private val NEW_TINT = JBColor(Color(0xEE, 0xF3, 0xFE), Color(0x2B, 0x32, 0x40))
        private val NEW_TEXT = JBColor(Color.WHITE, Color.WHITE)

        private val LIVE_COLOR = JBColor(0x2E7D32, 0xA5D6A7)
        private const val LIVE_PULSE_MILLIS = 600
    }

}

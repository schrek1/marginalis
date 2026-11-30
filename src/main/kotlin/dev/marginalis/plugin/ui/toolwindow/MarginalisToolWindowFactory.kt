package dev.marginalis.plugin.ui.toolwindow

import com.intellij.icons.AllIcons
import com.intellij.ide.ActivityTracker
import com.intellij.ide.CommonActionsManager
import com.intellij.ide.OccurenceNavigator
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.DataSink
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.Separator
import com.intellij.openapi.actionSystem.ToggleAction
import com.intellij.openapi.actionSystem.UiDataProvider
import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileTypes.FileTypeManager
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.wm.ToolWindow
import com.intellij.openapi.wm.ToolWindowFactory
import com.intellij.openapi.wm.ex.ToolWindowEx
import com.intellij.pom.Navigatable
import com.intellij.ui.ColoredTreeCellRenderer
import com.intellij.ui.PopupHandler
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.components.JBLabel
import com.intellij.ui.components.JBScrollPane
import com.intellij.ui.content.ContentFactory
import com.intellij.ui.render.RenderingUtil
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import com.intellij.util.ui.components.BorderLayoutPanel
import dev.marginalis.core.Arrows
import dev.marginalis.core.CommentThread
import dev.marginalis.core.Faces
import dev.marginalis.core.Intent
import dev.marginalis.core.Opened
import dev.marginalis.core.PathTrie
import dev.marginalis.core.ReadMark
import dev.marginalis.core.Severity
import dev.marginalis.core.StepMark
import dev.marginalis.core.StepNumbers
import dev.marginalis.core.StepRuns
import dev.marginalis.core.StripeBadge
import dev.marginalis.core.ThreadListing
import dev.marginalis.core.ThreadOrder
import dev.marginalis.core.ThreadSignal
import dev.marginalis.core.ThreadStatus
import dev.marginalis.core.Turn
import dev.marginalis.core.TurnSignal
import dev.marginalis.core.TurnTally
import dev.marginalis.core.Walkthrough
import dev.marginalis.core.WalkthroughGroup
import dev.marginalis.core.WalkthroughLayout
import dev.marginalis.plugin.avatars.AvatarsListener
import dev.marginalis.plugin.settings.MarginalisSettings
import dev.marginalis.plugin.store.Authors
import dev.marginalis.plugin.store.MarginalisStore
import dev.marginalis.plugin.store.ProjectWalkthroughLayout
import dev.marginalis.plugin.ui.AgentPresenceGroup
import dev.marginalis.plugin.ui.FileLevelThreads
import dev.marginalis.plugin.ui.LastStep
import dev.marginalis.plugin.ui.MarginalisIcons
import dev.marginalis.plugin.ui.MarkdownRenderer
import dev.marginalis.plugin.ui.ParticipantStackIcon
import dev.marginalis.plugin.ui.ProjectLiveAction
import dev.marginalis.plugin.ui.RELAYED_STAYS_DELETED
import dev.marginalis.plugin.ui.StopAgentsGroup
import dev.marginalis.plugin.ui.SubmitRoundAction
import dev.marginalis.plugin.ui.ThreadInlayManager
import dev.marginalis.plugin.ui.WalkthroughNavigator
import dev.marginalis.plugin.ui.tab.ProjectTab
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Component
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import javax.swing.JComponent
import javax.swing.JMenuItem
import javax.swing.JPanel
import javax.swing.JPopupMenu
import javax.swing.JTree
import javax.swing.event.TreeExpansionEvent
import javax.swing.event.TreeExpansionListener
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeCellRenderer
import javax.swing.tree.DefaultTreeModel
import javax.swing.tree.TreeCellRenderer
import javax.swing.tree.TreePath

class MarginalisToolWindowFactory : ToolWindowFactory, DumbAware {
    override fun init(toolWindow: ToolWindow) {
        val project = toolWindow.project
        val store = MarginalisStore.getInstance(project)
        val showBadgeLater = {
            ApplicationManager.getApplication().invokeLater {
                if (!project.isDisposed && !toolWindow.isDisposed) {
                    toolWindow.setIcon(MarginalisIcons.toolWindow(StripeBadge.of(store.threads.all()), store.isProjectLive))
                }
            }
        }
        val watchingThreads = store.threads.observe { showBadgeLater() }
        Disposer.register(toolWindow.disposable) { watchingThreads.close() }
        store.onLiveChange(toolWindow.disposable, showBadgeLater)
        showBadgeLater()
    }

    override fun createToolWindowContent(project: Project, toolWindow: ToolWindow) {
        val panel = MarginalisToolWindowPanel(project)
        val content = ContentFactory.getInstance().createContent(panel, "", false)
        content.preferredFocusableComponent = panel.preferredFocus
        Disposer.register(content, panel)
        toolWindow.contentManager.addContent(content)
        val common = CommonActionsManager.getInstance()
        toolWindow.setTitleActions(
            listOf(
                FirstStepAction(panel),
                common.createPrevOccurenceAction(panel),
                common.createNextOccurenceAction(panel),
                LastStepAction(panel),
                FilterMenuAction(panel),
                AgentPresenceGroup(),
                SubmitRoundAction(),
            ),
        )
        // The platform clips a title toolbar that does not fit, with no overflow, so the actions not used many times a
        // day live in the window's ⋮ menu.
        (toolWindow as? ToolWindowEx)?.setAdditionalGearActions(
            DefaultActionGroup(
                CommentOnProjectAction(),
                WalkthroughLayoutMenuAction(panel),
                ExpandLevelAction(panel),
                CollapseLevelAction(panel),
                Separator.getInstance(),
                ProjectLiveAction(),
                StopAgentsGroup(),
                Separator.getInstance(),
                ResolveAllAction(),
                ClearAllAction(),
            ),
        )

        val refreshToolbar: () -> Unit = { ActivityTracker.getInstance().inc() }
        val handBack = MarginalisStore.getInstance(project).handBack
        handBack.addListener(refreshToolbar)
        Disposer.register(content) { handBack.removeListener(refreshToolbar) }
    }
}

/**
 * Deliberately a toolbar action, not a node action: creating a project thread
 * must not depend on the tree already having a Project node.
 */
private class CommentOnProjectAction :
    AnAction("Comment on Project", "Start a margin thread about this project as a whole", MarginalisIcons.ProjectMark) {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        ProjectTab.draftNew(project)
    }
}

private class FirstStepAction(private val panel: MarginalisToolWindowPanel) :
    AnAction("First Step", "Go to the first step of this walkthrough, or the first comment in this section", AllIcons.Actions.Play_first) {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = panel.canGoFirst()
    }

    override fun actionPerformed(e: AnActionEvent) = panel.goFirst()
}

private class LastStepAction(private val panel: MarginalisToolWindowPanel) :
    AnAction("Last Step", "Go to the last step of this walkthrough, or the last comment in this section", AllIcons.Actions.Play_last) {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = panel.canGoLast()
    }

    override fun actionPerformed(e: AnActionEvent) = panel.goLast()
}

private class ExpandLevelAction(private val panel: MarginalisToolWindowPanel) :
    AnAction("Expand", "Expand the selected folder; each press one level further out, then every section", AllIcons.Actions.Expandall) {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = panel.canExpand()
        e.presentation.text = "Expand ${panel.nextExpandLevel()}"
    }

    override fun actionPerformed(e: AnActionEvent) = panel.expandNextLevel()
}

private class CollapseLevelAction(private val panel: MarginalisToolWindowPanel) :
    AnAction("Collapse", "Collapse the selected folder; each press one level further out, then every section", AllIcons.Actions.Collapseall) {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabled = panel.canCollapse()
        e.presentation.text = "Collapse ${panel.nextCollapseLevel()}"
    }

    override fun actionPerformed(e: AnActionEvent) = panel.collapseNextLevel()
}

internal enum class TreeFilter(
    val title: String,
    val empty: String,
    val matches: (CommentThread) -> Boolean,
) {
    ALL("All", "No margin threads yet", { true }),
    BLOCKERS("Blockers Only", "No blockers", { it.severity == Severity.BLOCKER }),
    AWAITING_USER("Awaiting You", "Nothing awaiting you", { it.owedTurn() == Turn.USER_OWES }),
    AWAITING_AGENT("Awaiting Agent", "Nothing awaiting the agent", { it.owedTurn() == Turn.AGENT_OWES }),
    FINDINGS("Findings", "No findings", { it.intent == Intent.FINDING }),
    GUIDANCE("Guidance", "No guidance", { it.intent == Intent.GUIDANCE }),
    QUESTIONS("Questions", "No questions", { it.intent == Intent.QUESTION }),
    FYI("FYI", "No FYIs", { it.intent == Intent.FYI }),
}

private class FilterMenuAction(private val panel: MarginalisToolWindowPanel) :
    DefaultActionGroup("Filter", "Filter the tree", AllIcons.General.Filter), DumbAware {
    init {
        isPopup = true
        templatePresentation.isPerformGroup = false
        TreeFilter.entries.forEach { lens ->
            add(object : ToggleAction(lens.title), DumbAware {
                override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

                override fun isSelected(e: AnActionEvent): Boolean = panel.filter == lens

                override fun setSelected(e: AnActionEvent, state: Boolean) {
                    if (state) panel.filter = lens
                }
            })
        }
    }
}

private class WalkthroughLayoutMenuAction(panel: MarginalisToolWindowPanel) :
    DefaultActionGroup(
        "Walkthrough Layout",
        "Lay out each walkthrough's steps by step number, by folder or by file",
        AllIcons.Actions.GroupBy,
    ),
    DumbAware {
    init {
        isPopup = true
        templatePresentation.isPerformGroup = false
        WalkthroughLayout.entries.forEach { add(LayoutChoice(panel, it)) }
        addSeparator()
        add(GroupConsecutiveStepsAction(panel))
    }
}

private class LayoutChoice(private val panel: MarginalisToolWindowPanel, private val layout: WalkthroughLayout) :
    ToggleAction(layout.title), DumbAware {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun isSelected(e: AnActionEvent): Boolean = panel.walkthroughLayout == layout

    override fun setSelected(e: AnActionEvent, state: Boolean) {
        if (state) panel.walkthroughLayout = layout
    }
}

private class GroupConsecutiveStepsAction(private val panel: MarginalisToolWindowPanel) :
    ToggleAction("Group Consecutive Steps by File", "Fold steps that follow one another in the same file under that file", null),
    DumbAware {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.EDT

    override fun isSelected(e: AnActionEvent): Boolean = panel.groupsConsecutiveSteps

    override fun setSelected(e: AnActionEvent, state: Boolean) {
        panel.groupsConsecutiveSteps = state
    }

    override fun update(e: AnActionEvent) {
        super.update(e)
        e.presentation.isEnabled = panel.walkthroughLayout == WalkthroughLayout.BY_STEP_NUMBER
    }
}

private fun resolveBlockerWarning(blockers: Int): String =
    if (blockers > 0) " $blockers of them are blockers — resolve only if their outcomes genuinely landed." else ""

private class ResolveAllAction : AnAction("Resolve All", "Mark every open thread resolved", AllIcons.Actions.Selectall) {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val project = e.project
        e.presentation.isEnabled = project != null &&
            MarginalisStore.getInstance(project).threads.all().any { it.status !is ThreadStatus.Resolved }
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val store = MarginalisStore.getInstance(project)
        val pending = store.threads.all().filter { it.status !is ThreadStatus.Resolved }
        if (pending.isEmpty()) return
        val blockers = pending.count { it.severity == Severity.BLOCKER }
        val blockerWarning = resolveBlockerWarning(blockers)
        val answer = Messages.showYesNoDialog(
            project,
            "Resolve all ${pending.size} open thread(s)?$blockerWarning Their gutter markers will be removed; " +
                "the threads remain in the Resolved log.",
            "Resolve All Margin Threads",
            if (blockers > 0) Messages.getWarningIcon() else Messages.getQuestionIcon(),
        )
        if (answer != Messages.YES) return
        for (thread in pending) {
            thread.resolve(Authors.user)
            store.threads.notifyChanged(thread)
        }
    }
}

private class ClearAllAction : AnAction("Delete All", "Delete all threads, including resolved ones", AllIcons.Actions.GC) {
    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        val project = e.project
        e.presentation.isEnabled = project != null && MarginalisStore.getInstance(project).threads.all().isNotEmpty()
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val store = MarginalisStore.getInstance(project)
        val count = store.threads.all().size
        if (count == 0) return
        val blockers = store.threads.all().count { it.status !is ThreadStatus.Resolved && it.severity == Severity.BLOCKER }
        val blockerWarning = if (blockers > 0) " $blockers open blocker(s) are among them." else ""
        val answer = Messages.showYesNoDialog(
            project,
            "Delete all $count margin thread(s), including the resolved log?$blockerWarning This cannot be undone." +
                if (store.threads.deletedRelays.isNotEmpty()) {
                    " Relayed threads you deleted from the margin can then come back the next time an agent relays their PR."
                } else {
                    ""
                },
            "Delete All Margin Threads",
            Messages.getWarningIcon(),
        )
        if (answer != Messages.YES) return
        store.clearAll() // marker cleanup happens in the store listener (deleted-thread branch)
    }
}

private sealed class NodeData {
    abstract val keyAcrossRebuilds: String

    class Section(
        val title: String,
        val count: Int,
        val blockers: Int = 0,
        val walkthrough: WalkthroughGroup? = null,
        override val keyAcrossRebuilds: String = "section:$title",
    ) : NodeData() {
        val isWalkthrough get() = walkthrough != null
    }

    class WalkthroughNode(val title: String, val count: Int, walkthroughId: String?) : NodeData() {
        override val keyAcrossRebuilds = walkthroughKey(walkthroughId)
    }

    class ProjectNode(val count: Int, val stepLabel: String? = null, val runStart: Int? = null) : NodeData() {
        override val keyAcrossRebuilds get() = Opened.ProjectThreads.keyAcrossRebuilds + runSuffix(runStart)
    }

    class DirNode(val name: String, val path: String, val count: Int) : NodeData() {
        override val keyAcrossRebuilds get() = keyOf(path)

        val keysOfItsFolders get() = path.split('/').runningReduce { parent, child -> "$parent/$child" }.map(::keyOf)

        private fun keyOf(path: String) = "dir:$path"
    }

    class FileNode(
        val name: String,
        val path: String,
        val threads: List<CommentThread>,
        val stepLabel: String? = null,
        val runStart: Int? = null,
    ) : NodeData() {
        override val keyAcrossRebuilds get() = Opened.File(path).keyAcrossRebuilds + runSuffix(runStart)
    }

    class ThreadNode(
        val thread: CommentThread,
        val walkthroughPrefix: String? = null,
        val namesItsFile: Boolean = false,
    ) : NodeData() {
        override val keyAcrossRebuilds get() = Opened.MarginThread(thread.id).keyAcrossRebuilds
    }

    fun standsFor(target: Opened): Boolean = when (this) {
        is FileNode -> target == Opened.File(path)
        is ProjectNode -> target == Opened.ProjectThreads
        is ThreadNode -> target == Opened.MarginThread(thread.id) || namesItsFile && target.isListedIn(listOf(thread))
        else -> false
    }
}

private fun runSuffix(runStart: Int?) = runStart?.let { "@$it" }.orEmpty()

private fun walkthroughKey(walkthroughId: String?) = "walkthrough:$walkthroughId"

private val Opened.keyAcrossRebuilds: String
    get() = when (this) {
        is Opened.MarginThread -> "thread:$id"
        is Opened.File -> "file:$path"
        Opened.ProjectThreads -> "project"
    }

internal sealed class Revealed(val why: String?) {
    data object Selected : Revealed(null)
    data object FilterReset : Revealed("Showing all threads: your filter was hiding this one.")
    class NotListed(why: String) : Revealed(why)
}

internal class MarginalisToolWindowPanel(private val project: Project) :
    JPanel(BorderLayout()), UiDataProvider, OccurenceNavigator, Disposable {

    private val tree = Tree(DefaultTreeModel(DefaultMutableTreeNode()))
    private val renderer = MarginalisTreeRenderer()
    private val expandedByBranch = mutableMapOf<Pair<String, String>, Boolean>()

    /** Must be declared before init: init calls rebuild(), which reads it. */
    var filter: TreeFilter = TreeFilter.ALL
        set(value) {
            field = value
            rebuild()
        }

    private val savedLayout get() = ProjectWalkthroughLayout.getInstance(project)

    var walkthroughLayout: WalkthroughLayout
        get() = savedLayout.layout
        set(value) {
            savedLayout.layout = value
            rebuild()
        }

    var groupsConsecutiveSteps: Boolean
        get() = savedLayout.groupsConsecutiveSteps
        set(value) {
            savedLayout.groupsConsecutiveSteps = value
            rebuild()
        }

    init {
        tree.isRootVisible = false
        tree.showsRootHandles = true
        tree.cellRenderer = renderer
        tree.emptyText.text = "No margin threads yet"
        tree.addTreeExpansionListener(object : TreeExpansionListener {
            override fun treeExpanded(event: TreeExpansionEvent) = remember(event.path, expanded = true)

            override fun treeCollapsed(event: TreeExpansionEvent) = remember(event.path, expanded = false)
        })
        tree.addMouseListener(object : MouseAdapter() {
            override fun mouseClicked(e: MouseEvent) {
                if (e.clickCount == 2) selectedThread()?.let { navigateTo(it) }
            }
        })
        tree.addMouseListener(object : PopupHandler() {
            override fun invokePopup(comp: java.awt.Component, x: Int, y: Int) {
                val path = rowPathAt(y) ?: return
                val node = path.lastPathComponent as? DefaultMutableTreeNode ?: return
                if (!tree.isPathSelected(path)) tree.selectionPath = path
                val selectedThreads = selectedThreads()
                // A section header keeps its own menu: it already acts on everything beneath it, Resolve Walkthrough included.
                val actsOnSelection = node.userObject !is NodeData.Section && tree.selectionCount > 1 && selectedThreads.size > 1
                val menu = if (actsOnSelection) severalThreadsMenu(selectedThreads) else buildContextMenu(node)
                menu?.show(comp, x, y)
            }
        })
        add(JBScrollPane(tree), BorderLayout.CENTER)

        ApplicationManager.getApplication().messageBus.connect(this)
            .subscribe(AvatarsListener.TOPIC, AvatarsListener { tree.repaint() })

        MarginalisStore.getInstance(project).threads.addListener {
            ApplicationManager.getApplication().invokeLater {
                if (!project.isDisposed) rebuild()
            }
        }
        rebuild()
    }

    /**
     * Empties the tree of everything ours: the AWT input method keeps the last focused component after the tool window
     * is gone, so a tree still holding our renderer, nodes or listeners would keep the plugin's class loader after an
     * unload.
     */
    override fun dispose() {
        val ours = javaClass.classLoader
        tree.mouseListeners.filter { it.javaClass.classLoader == ours }.forEach(tree::removeMouseListener)
        tree.treeExpansionListeners.filter { it.javaClass.classLoader == ours }.forEach(tree::removeTreeExpansionListener)
        tree.cellRenderer = DefaultTreeCellRenderer()
        tree.model = DefaultTreeModel(DefaultMutableTreeNode())
        // A fresh UI drops the renderer pane that still holds the last painted row's components.
        tree.updateUI()
        tree.parent?.remove(tree)
    }

    /** Powers F4 / Jump to Source. */
    override fun uiDataSnapshot(sink: DataSink) {
        val thread = selectedThread() ?: return
        sink[CommonDataKeys.NAVIGATABLE] = object : Navigatable {
            override fun navigate(requestFocus: Boolean) = navigateTo(thread)
            override fun canNavigate(): Boolean = true
            override fun canNavigateToSource(): Boolean = true
        }
    }

    val preferredFocus: JComponent get() = tree

    fun reveal(target: Opened): Revealed {
        if (!target.isListedIn(MarginalisStore.getInstance(project).threads.all())) return Revealed.NotListed(notListed(target))
        var revealed: Revealed = Revealed.Selected
        val node = nodeOf(target)
            ?: run {
                rebuild()
                nodeOf(target)
            }
            ?: run {
                if (filter == TreeFilter.ALL) return Revealed.NotListed(notListed(target))
                filter = TreeFilter.ALL
                revealed = Revealed.FilterReset
                nodeOf(target)
            }
            ?: return Revealed.NotListed(notListed(target))
        tree.expandPath(TreePath(node.path).parentPath)
        show(node)
        return revealed
    }

    private fun nodeOf(target: Opened): DefaultMutableTreeNode? {
        val root = tree.model.root as? DefaultMutableTreeNode ?: return null
        val matches = sections(root)
            .sortedByDescending { (it.userObject as NodeData.Section).isWalkthrough }
            .flatMap { section -> nodesUnder(section).filter { (it.userObject as NodeData).standsFor(target) } }
            .toList()
        return matches.firstOrNull { node -> threadsUnder(node).any { it.status is ThreadStatus.Open } } ?: matches.firstOrNull()
    }

    private fun notListed(target: Opened): String = when (target) {
        is Opened.File -> "No margin threads in ${target.path.substringAfterLast('/')}."
        is Opened.MarginThread -> "That thread is no longer in the margin."
        Opened.ProjectThreads -> "No project threads yet."
    }

    private fun sections(root: DefaultMutableTreeNode): Sequence<DefaultMutableTreeNode> =
        root.children().asSequence().filterIsInstance<DefaultMutableTreeNode>()

    private fun findUnder(node: DefaultMutableTreeNode, key: String): DefaultMutableTreeNode? =
        nodesUnder(node).firstOrNull { it.keyAcrossRebuilds == key }

    private fun nodesUnder(node: DefaultMutableTreeNode): Sequence<DefaultMutableTreeNode> =
        node.preorderEnumeration().asSequence().filterIsInstance<DefaultMutableTreeNode>()

    private fun show(node: DefaultMutableTreeNode) {
        val path = TreePath(node.path)
        tree.selectionPath = path
        tree.scrollPathToVisible(path)
    }

    private fun selectedThread(): CommentThread? {
        val node = tree.lastSelectedPathComponent as? DefaultMutableTreeNode ?: return null
        return (node.userObject as? NodeData.ThreadNode)?.thread
    }

    /** The row under `y` across the tree's full width; `getPathForLocation` misses the indent and the space after the text. */
    private fun rowPathAt(y: Int): TreePath? {
        val row = tree.getClosestRowForLocation(0, y)
        val bounds = tree.getRowBounds(row) ?: return null
        return if (y >= bounds.y && y < bounds.y + bounds.height) tree.getPathForRow(row) else null
    }

    /** The selected thread rows plus every thread under a selected file, folder or section row. */
    private fun selectedThreads(): List<CommentThread> =
        tree.selectionPaths.orEmpty()
            .mapNotNull { it.lastPathComponent as? DefaultMutableTreeNode }
            .flatMap(::threadsUnder)
            .distinctBy { it.id }

    private fun threadsUnder(node: DefaultMutableTreeNode): List<CommentThread> =
        node.preorderEnumeration().asSequence()
            .filterIsInstance<DefaultMutableTreeNode>()
            .mapNotNull { (it.userObject as? NodeData.ThreadNode)?.thread }
            .distinctBy { it.id }
            .toList()

    private fun buildContextMenu(node: DefaultMutableTreeNode): JPopupMenu? {
        val data = node.userObject as? NodeData ?: return null
        val menu = JPopupMenu()
        when (data) {
            is NodeData.ThreadNode -> {
                val thread = data.thread
                menu.add(JMenuItem("Navigate").apply { addActionListener { navigateTo(thread) } })
                markReadOrUnreadItem(listOf(thread))?.let(menu::add)
                menu.add(minimizeItem(listOf(thread)))
                if (thread.status is ThreadStatus.Resolved) {
                    menu.add(JMenuItem("Reopen").apply {
                        addActionListener {
                            thread.reopen()
                            MarginalisStore.getInstance(project).threads.notifyChanged(thread)
                        }
                    })
                } else {
                    menu.add(JMenuItem("Resolve").apply {
                        addActionListener {
                            thread.resolve(Authors.user)
                            MarginalisStore.getInstance(project).threads.notifyChanged(thread)
                        }
                    })
                }
                menu.add(JMenuItem("Delete…").apply { addActionListener { deleteThreads(listOf(thread)) } })
            }
            is NodeData.FileNode, is NodeData.DirNode -> {
                val threads = threadsUnder(node)
                if (data is NodeData.FileNode) {
                    threads.firstOrNull()?.file?.let { path ->
                        menu.add(JMenuItem("Comment on File").apply {
                            addActionListener { FileLevelThreads.startDraft(project, path) }
                        })
                    }
                }
                markReadOrUnreadItem(threads)?.let(menu::add)
                menu.add(minimizeItem(threads))
                addResolveAndDeleteAll(menu, threads)
            }
            is NodeData.Section -> {
                menu.add(minimizeItem(threadsUnder(node)))
                data.walkthrough?.let { walkthrough ->
                    menu.add(JMenuItem("Resolve Walkthrough").apply { addActionListener { resolveWalkthrough(walkthrough) } })
                }
            }
            else -> menu.add(minimizeItem(threadsUnder(node)))
        }
        return menu
    }

    private fun resolveWalkthrough(walkthrough: WalkthroughGroup) {
        val store = MarginalisStore.getInstance(project)
        val unresolved = store.threads.all()
            .filter { it.order != null && it.walkthroughId == walkthrough.walkthroughId && it.status !is ThreadStatus.Resolved }
        val open = unresolved.filter { it.status is ThreadStatus.Open }
        if (open.isNotEmpty()) {
            val blockers = unresolved.count { it.severity == Severity.BLOCKER }
            val answer = Messages.showYesNoDialog(
                project,
                "Resolve the ${open.size} open step(s) of ${walkthrough.title}?${resolveBlockerWarning(blockers)} " +
                    "The walkthrough moves to the Resolved log.",
                "Resolve Walkthrough",
                if (blockers > 0) Messages.getWarningIcon() else Messages.getQuestionIcon(),
            )
            if (answer != Messages.YES) return
        }
        for (step in unresolved) {
            step.resolve(Authors.user)
            store.threads.notifyChanged(step)
        }
    }

    private fun severalThreadsMenu(threads: List<CommentThread>): JPopupMenu {
        val menu = JPopupMenu()
        markReadOrUnreadItem(threads)?.let(menu::add)
        menu.add(minimizeItem(threads))
        addResolveAndDeleteAll(menu, threads)
        return menu
    }

    private fun minimizeItem(threads: List<CommentThread>): JMenuItem =
        JMenuItem("Minimize").apply { addActionListener { ThreadInlayManager.closeInEveryEditor(project, threads) } }

    private fun addResolveAndDeleteAll(menu: JPopupMenu, threads: List<CommentThread>) {
        val open = threads.filter { it.status !is ThreadStatus.Resolved }
        if (open.isNotEmpty()) {
            menu.add(JMenuItem("Resolve ${open.size} Open Thread(s)…").apply { addActionListener { resolveThreads(open) } })
        }
        menu.add(JMenuItem("Delete ${threads.size} Thread(s)…").apply { addActionListener { deleteThreads(threads) } })
    }

    private fun markReadOrUnreadItem(threads: List<CommentThread>): JMenuItem? {
        val mark = ReadMark.of(threads) ?: return null
        val store = MarginalisStore.getInstance(project)
        val text = when (mark) {
            ReadMark.READ -> "Mark as Read"
            ReadMark.UNREAD -> "Mark as Unread"
        }
        return JMenuItem(text).apply {
            addActionListener { threads.filter(mark::applyTo).forEach(store.threads::notifyChanged) }
        }
    }

    private fun resolveThreads(threads: List<CommentThread>) {
        val blockers = threads.count { it.severity == Severity.BLOCKER }
        val blockerWarning = resolveBlockerWarning(blockers)
        val answer = Messages.showYesNoDialog(
            project,
            "Resolve ${threads.size} open thread(s)?$blockerWarning",
            "Resolve Threads",
            if (blockers > 0) Messages.getWarningIcon() else Messages.getQuestionIcon(),
        )
        if (answer != Messages.YES) return
        val store = MarginalisStore.getInstance(project)
        for (thread in threads) {
            thread.resolve(Authors.user)
            store.threads.notifyChanged(thread)
        }
    }

    private fun deleteThreads(threads: List<CommentThread>) {
        val blockers = threads.count { it.status !is ThreadStatus.Resolved && it.severity == Severity.BLOCKER }
        val blockerWarning = if (blockers > 0) " $blockers open blocker(s) are among them." else ""
        val answer = Messages.showYesNoDialog(
            project,
            "Delete ${threads.size} thread(s)?$blockerWarning Unlike resolving, deletion keeps no record. " +
                "This cannot be undone." +
                if (threads.any { it.isRelayedRoot }) " $RELAYED_STAYS_DELETED" else "",
            "Delete Threads",
            Messages.getWarningIcon(),
        )
        if (answer != Messages.YES) return
        val store = MarginalisStore.getInstance(project)
        for (thread in threads) store.threads.delete(thread.id)
    }

    private fun arrows(): Arrows {
        val selected = tree.lastSelectedPathComponent as? DefaultMutableTreeNode
        val selectedThread = (selected?.userObject as? NodeData.ThreadNode)?.thread
        if (selected != null && selectedThread != null && selectedThread.order == null) {
            val comments = threadsUnder(sectionOf(selected)).filter { it.order == null }
            return Arrows.along(comments, comments.indexOfFirst { it.id == selectedThread.id })
        }
        val threads = MarginalisStore.getInstance(project).threads.all()
        val selectedStep = selectedThread?.let(StepMark::of)
        return if (selectedStep != null) Walkthrough.arrowsOn(threads, selectedStep)
        else Walkthrough.arrowsFrom(threads, LastStep.getInstance(project).mark)
    }

    private fun sectionOf(node: DefaultMutableTreeNode) = node.path[1] as DefaultMutableTreeNode

    private fun goTo(thread: CommentThread) {
        val target = Opened.MarginThread(thread.id)
        val selected = tree.lastSelectedPathComponent as? DefaultMutableTreeNode
        val selectedBefore = selected?.let(::keyPath)
        val node =
            if (thread.order == null) selected?.let { findUnder(sectionOf(it), target.keyAcrossRebuilds) }
            else nodeOf(target)
        if (node != null) show(node) else tree.clearSelection()
        WalkthroughNavigator.navigateTo(project, thread, onNotShown = { problem ->
            if (selectedBefore == null) tree.clearSelection() else restoreSelection(selectedBefore, keepInView = true)
            WalkthroughNavigator.warn(project, problem)
        })
    }

    private fun goAlong(arrows: Arrows, target: CommentThread?): OccurenceNavigator.OccurenceInfo? {
        target ?: return null
        goTo(target)
        return OccurenceNavigator.OccurenceInfo.position(arrows.walk.indexOf(target) + 1, arrows.walk.size)
    }

    override fun hasNextOccurence(): Boolean = arrows().next != null

    override fun hasPreviousOccurence(): Boolean = arrows().previous != null

    override fun goNextOccurence(): OccurenceNavigator.OccurenceInfo? = arrows().let { goAlong(it, it.next) }

    override fun goPreviousOccurence(): OccurenceNavigator.OccurenceInfo? = arrows().let { goAlong(it, it.previous) }

    override fun getNextOccurenceActionName(): String = "Next Step"

    override fun getPreviousOccurenceActionName(): String = "Previous Step"

    fun canGoFirst(): Boolean = arrows().first != null

    fun canGoLast(): Boolean = arrows().last != null

    fun goFirst() {
        arrows().first?.let(::goTo)
    }

    fun goLast() {
        arrows().last?.let(::goTo)
    }

    // Any thread change rebuilds the tree, and opening a step is one (it marks the step read); step navigation
    // walks from the selection, so it is carried over by key.
    fun rebuild() {
        val selection = (tree.lastSelectedPathComponent as? DefaultMutableTreeNode)?.let(::keyPath)
        val selectionInView = tree.selectionPath?.let(::isInView) == true
        val store = MarginalisStore.getInstance(project)
        store.syncLines()
        val allThreads = store.threads.all()
        tree.emptyText.text = filter.empty
        renderer.faces = Authors.faces

        val root = treeOf(allThreads.filter(filter.matches), allThreads)
        forgetFoldsMissingFrom(root, if (filter == TreeFilter.ALL) root else treeOf(allThreads, allThreads))
        tree.model = DefaultTreeModel(root)
        restoreFolds(root)
        selection?.let { restoreSelection(it, keepInView = selectionInView) }
    }

    private fun treeOf(threads: List<CommentThread>, everyThread: List<CommentThread>): DefaultMutableTreeNode {
        val root = DefaultMutableTreeNode()
        val listing = ThreadListing.of(threads, everyThread, WalkthroughNavigator.startTime())
        listing.walkthroughs.forEach { addWalkthroughSection(root, it) }
        addTreeSection(root, "Open", listing.open)
        addTreeSection(root, "Orphaned", listing.orphaned)
        addTreeSection(root, "Resolved", listing.resolved, listing.resolvedWalkthroughs)
        return root
    }

    private fun isInView(path: TreePath): Boolean =
        tree.getPathBounds(path)?.let { tree.visibleRect.intersects(it) } == true

    private val DefaultMutableTreeNode.keyAcrossRebuilds get() = (userObject as NodeData).keyAcrossRebuilds

    private fun keyPath(node: DefaultMutableTreeNode): List<String> =
        node.path.drop(1).map { (it as DefaultMutableTreeNode).keyAcrossRebuilds }

    private val DefaultMutableTreeNode.branchKey get() = foldScope to keyAcrossRebuilds

    private val DefaultMutableTreeNode.foldScope: String
        get() = path.drop(1).take(2).map { it as DefaultMutableTreeNode }
            .filter { it.userObject is NodeData.Section || it.userObject is NodeData.WalkthroughNode }
            .joinToString("/") { it.keyAcrossRebuilds }

    private fun DefaultMutableTreeNode.branches(): List<DefaultMutableTreeNode> =
        preorderEnumeration().asSequence().filterIsInstance<DefaultMutableTreeNode>().filter { !it.isLeaf }.toList()

    private val treeRoot: DefaultMutableTreeNode get() = tree.model.root as DefaultMutableTreeNode

    private fun isExpanded(node: DefaultMutableTreeNode): Boolean = tree.isExpanded(TreePath(node.path))

    private fun remember(path: TreePath, expanded: Boolean) {
        val node = path.lastPathComponent as DefaultMutableTreeNode
        if (node.userObject is NodeData) expandedByBranch[node.branchKey] = expanded
    }

    private fun forgetFoldsMissingFrom(shown: DefaultMutableTreeNode, everyThread: DefaultMutableTreeNode) {
        val listed = (sections(shown) + sections(everyThread)).flatMap { it.branches() }
        expandedByBranch.keys.retainAll(listed.flatMap(::foldKeysWorthKeeping).toSet())
    }

    private fun foldKeysWorthKeeping(branch: DefaultMutableTreeNode): List<Pair<String, String>> {
        val foldScope = branch.branchKey.first
        val folder = branch.userObject as? NodeData.DirNode ?: return listOf(branch.branchKey)
        return folder.keysOfItsFolders.map { foldScope to it }
    }

    private fun restoreFolds(root: DefaultMutableTreeNode) {
        val (open, folded) = sections(root).flatMap { it.branches() }.partition { node ->
            expandedByBranch[node.branchKey] ?: !startsFolded(node)
        }
        open.forEach { tree.expandPath(TreePath(it.path)) }
        collapseDeepestFirst(folded)
    }

    private fun startsFolded(node: DefaultMutableTreeNode): Boolean =
        (sectionOf(node).userObject as NodeData.Section).let { it.title == "Resolved" && !it.isWalkthrough }

    // JTree expands every parent of a path it expands or collapses.
    private fun collapseDeepestFirst(branches: List<DefaultMutableTreeNode>) =
        branches.sortedByDescending { it.level }.forEach { tree.collapsePath(TreePath(it.path)) }

    private fun levelsOutFromSelection(): List<DefaultMutableTreeNode> {
        val selected = tree.lastSelectedPathComponent as? DefaultMutableTreeNode ?: return emptyList()
        return selected.path.reversed().filterIsInstance<DefaultMutableTreeNode>().filter {
            it.userObject is NodeData.DirNode || it.userObject is NodeData.ProjectNode || it.userObject is NodeData.Section ||
                it.userObject is NodeData.WalkthroughNode || (it.userObject as? NodeData.FileNode)?.runStart != null
        }
    }

    private fun isFullyExpanded(node: DefaultMutableTreeNode): Boolean = node.branches().all(::isExpanded)

    private fun collapseTarget(): DefaultMutableTreeNode? = levelsOutFromSelection().firstOrNull(::isExpanded)

    private fun expandTarget(): DefaultMutableTreeNode? = levelsOutFromSelection().firstOrNull { !isFullyExpanded(it) }

    fun nextCollapseLevel(): String = levelName(collapseTarget())

    fun nextExpandLevel(): String = levelName(expandTarget())

    private fun levelName(target: DefaultMutableTreeNode?): String = when (target?.userObject) {
        null -> "All Sections"
        is NodeData.Section -> "Section"
        is NodeData.ProjectNode -> "Project"
        is NodeData.WalkthroughNode -> "Walkthrough"
        is NodeData.FileNode -> "File"
        else -> "Folder"
    }

    fun canCollapse(): Boolean = collapseTarget() != null || sections(treeRoot).any(::isExpanded)

    fun canExpand(): Boolean = expandTarget() != null || sections(treeRoot).any { !isFullyExpanded(it) }

    fun collapseNextLevel() {
        val target = collapseTarget()
        if (target == null) sections(treeRoot).forEach(::collapseRecursively) else collapseRecursively(target)
    }

    fun expandNextLevel() {
        val target = expandTarget()
        if (target == null) sections(treeRoot).forEach(::expandRecursively) else expandRecursively(target)
    }

    private fun collapseRecursively(node: DefaultMutableTreeNode) = collapseDeepestFirst(node.branches())

    private fun restoreSelection(keyPath: List<String>, keepInView: Boolean) {
        val root = tree.model.root as DefaultMutableTreeNode
        val node = nodeAt(root, keyPath) ?: sameThreadInSameSection(root, keyPath) ?: return
        if (keepInView) show(node) else tree.selectionPath = TreePath(node.path)
    }

    private fun nodeAt(root: DefaultMutableTreeNode, keyPath: List<String>): DefaultMutableTreeNode? =
        keyPath.fold<String, DefaultMutableTreeNode?>(root) { parent, key ->
            parent?.children()?.asSequence()?.filterIsInstance<DefaultMutableTreeNode>()
                ?.firstOrNull { it.keyAcrossRebuilds == key }
        }

    private fun sameThreadInSameSection(root: DefaultMutableTreeNode, keyPath: List<String>): DefaultMutableTreeNode? {
        val threadKey = keyPath.last().takeIf { it.startsWith("thread:") } ?: return null
        val section = root.children().asSequence().filterIsInstance<DefaultMutableTreeNode>()
            .firstOrNull { it.keyAcrossRebuilds == keyPath.first() } ?: return null
        return section.preorderEnumeration().asSequence().filterIsInstance<DefaultMutableTreeNode>()
            .firstOrNull { it.keyAcrossRebuilds == threadKey }
    }

    private fun addWalkthroughSection(root: DefaultMutableTreeNode, walkthrough: WalkthroughGroup) {
        val section = DefaultMutableTreeNode(
            NodeData.Section(
                walkthrough.title,
                walkthrough.steps.size,
                walkthrough.steps.count { it.status !is ThreadStatus.Resolved && it.severity == Severity.BLOCKER },
                walkthrough = walkthrough,
                keyAcrossRebuilds = walkthroughKey(walkthrough.walkthroughId),
            ),
        )
        addSteps(section, walkthrough)
        root.add(section)
    }

    private fun addSteps(section: DefaultMutableTreeNode, walkthrough: WalkthroughGroup) {
        val prefixFor = { thread: CommentThread -> "(${thread.order}/${walkthrough.total})" }
        val steps = walkthrough.steps
        when (walkthroughLayout) {
            WalkthroughLayout.BY_STEP_NUMBER ->
                if (groupsConsecutiveSteps) addStepRuns(section, steps, prefixFor)
                else steps.forEach { section.add(stepRow(it, prefixFor, namesItsFile = true)) }
            WalkthroughLayout.BY_FOLDER -> {
                addProjectNode(section, steps.filter { it.isProjectLevel }, prefixFor)
                emitTrie(PathTrie().apply { steps.forEach(::insert) }, section, prefixFor)
            }
            WalkthroughLayout.BY_FILE -> steps.groupBy { it.file }.values.forEach { section.add(stepGroup(it, prefixFor)) }
        }
    }

    private fun addStepRuns(section: DefaultMutableTreeNode, steps: List<CommentThread>, prefixFor: (CommentThread) -> String) {
        for (run in StepRuns.of(steps, CommentThread::file)) {
            val lone = run.singleOrNull()
            val node = if (lone != null) stepRow(lone, prefixFor, namesItsFile = true) else stepGroup(run, prefixFor, run.first().order)
            section.add(node)
        }
    }

    private fun stepGroup(steps: List<CommentThread>, prefixFor: (CommentThread) -> String, runStart: Int? = null): DefaultMutableTreeNode {
        val label = StepNumbers.label(steps.mapNotNull { it.order })
        val path = steps.first().file
        val group = DefaultMutableTreeNode(
            if (path == null) NodeData.ProjectNode(steps.size, label, runStart)
            else NodeData.FileNode(path.substringAfterLast('/'), path, steps, label, runStart),
        )
        steps.forEach { group.add(stepRow(it, prefixFor)) }
        return group
    }

    private fun stepRow(step: CommentThread, prefixFor: (CommentThread) -> String, namesItsFile: Boolean = false) =
        DefaultMutableTreeNode(NodeData.ThreadNode(step, prefixFor(step), namesItsFile))

    private fun addTreeSection(
        root: DefaultMutableTreeNode,
        title: String,
        threads: List<CommentThread>,
        walkthroughs: List<WalkthroughGroup> = emptyList(),
    ) {
        val listed = walkthroughs.flatMap { it.steps } + threads
        if (listed.isEmpty()) return
        val blockers = listed.count { it.status !is ThreadStatus.Resolved && it.severity == Severity.BLOCKER }
        val section = DefaultMutableTreeNode(NodeData.Section(title, listed.size, blockers))
        for (walkthrough in walkthroughs) {
            val group = DefaultMutableTreeNode(
                NodeData.WalkthroughNode(walkthrough.title, walkthrough.steps.size, walkthrough.walkthroughId),
            )
            addSteps(group, walkthrough)
            section.add(group)
        }
        addProjectNode(section, threads.filter { it.isProjectLevel })
        val trie = PathTrie().apply { threads.forEach(::insert) }
        emitTrie(trie, section)
        root.add(section)
    }

    private fun addProjectNode(
        section: DefaultMutableTreeNode,
        threads: List<CommentThread>,
        prefixFor: ((CommentThread) -> String)? = null,
    ) {
        if (threads.isEmpty()) return
        val node = DefaultMutableTreeNode(NodeData.ProjectNode(threads.size))
        val ordered =
            if (prefixFor != null) threads.sortedWith(Walkthrough.byStepNumber)
            else threads.sortedWith(ThreadOrder.byAnchor)
        for (thread in ordered) {
            node.add(DefaultMutableTreeNode(NodeData.ThreadNode(thread, prefixFor?.invoke(thread))))
        }
        section.add(node)
    }

    private fun emitTrie(
        trie: PathTrie,
        parent: DefaultMutableTreeNode,
        prefixFor: ((CommentThread) -> String)? = null,
        folder: String = "",
    ) {
        val dirEntries =
            if (prefixFor != null) trie.dirs.entries.sortedBy { it.value.minOrder() }
            else trie.dirs.entries.toList()
        for ((name, child) in dirEntries) {
            var display = name
            var node = child
            while (node.files.isEmpty() && node.dirs.size == 1) {
                val (nextName, next) = node.dirs.entries.first()
                display = "$display/$nextName"
                node = next
            }
            val path = folder + display
            val dirTreeNode = DefaultMutableTreeNode(NodeData.DirNode(display, path, node.threadCount()))
            parent.add(dirTreeNode)
            emitTrie(node, dirTreeNode, prefixFor, folder = "$path/")
        }
        val fileEntries =
            if (prefixFor != null) {
                trie.files.entries.sortedBy { e -> e.value.mapNotNull { it.order }.minOrNull() ?: Int.MAX_VALUE }
            } else {
                trie.files.entries.toList()
            }
        for ((fileName, fileThreads) in fileEntries) {
            val fileNode = DefaultMutableTreeNode(NodeData.FileNode(fileName, folder + fileName, fileThreads))
            val ordered =
                if (prefixFor != null) fileThreads.sortedWith(Walkthrough.byStepNumber)
                else fileThreads.sortedWith(ThreadOrder.byAnchor)
            for (thread in ordered) {
                fileNode.add(DefaultMutableTreeNode(NodeData.ThreadNode(thread, prefixFor?.invoke(thread))))
            }
            parent.add(fileNode)
        }
    }

    private fun expandRecursively(node: DefaultMutableTreeNode) {
        tree.expandPath(TreePath(node.path))
        for (i in 0 until node.childCount) {
            expandRecursively(node.getChildAt(i) as DefaultMutableTreeNode)
        }
    }

    private fun navigateTo(thread: CommentThread) = WalkthroughNavigator.navigateTo(project, thread)
}

private class MarginalisTreeRenderer : TreeCellRenderer {
    var faces: Faces = Authors.faces
    private val words = RowWords()
    private val participants = JBLabel().apply {
        iconTextGap = JBUI.scale(2)
        border = JBUI.Borders.emptyLeft(6)
    }
    private val yourMove = turnLabel(Turn.USER_OWES)
    private val agentsMove = turnLabel(Turn.AGENT_OWES)
    private val cell = BorderLayoutPanel().addToCenter(words).addToRight(
        BorderLayoutPanel().addToLeft(participants).addToCenter(yourMove).addToRight(agentsMove).andTransparent(),
    )

    override fun getTreeCellRendererComponent(
        tree: JTree,
        value: Any?,
        selected: Boolean,
        expanded: Boolean,
        leaf: Boolean,
        row: Int,
        hasFocus: Boolean,
    ): Component {
        words.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, hasFocus)
        val data = (value as? DefaultMutableTreeNode)?.userObject
        val spokenTurn = showTurnSignals(data)
        val spokenParticipants = showParticipants(data, RenderingUtil.getBackground(tree, selected))
        cell.accessibleContext.accessibleName =
            listOfNotNull(words.accessibleContext.accessibleName, spokenTurn, spokenParticipants)
                .filter { it.isNotBlank() }
                .joinToString(", ")
        val foreground = RenderingUtil.getForeground(tree, selected)
        yourMove.foreground = foreground
        agentsMove.foreground = foreground
        participants.foreground = if (selected) foreground else UIUtil.getContextHelpForeground()
        cell.isOpaque = words.isOpaque
        cell.background = words.background
        return cell
    }

    private fun showTurnSignals(data: Any?): String? = when (data) {
        is NodeData.FileNode -> {
            val tally = TurnTally.signalled(data.threads)
            yourMove.showCount(tally.user)
            agentsMove.showCount(tally.agent)
            TurnSignal.spoken(tally)
        }
        is NodeData.ThreadNode -> {
            yourMove.isVisible = false
            agentsMove.isVisible = false
            ThreadSignal.of(data.thread)?.spoken
        }
        else -> {
            yourMove.isVisible = false
            agentsMove.isVisible = false
            null
        }
    }

    private fun showParticipants(data: Any?, rowBackground: Color): String? {
        val stack = (data as? NodeData.ThreadNode)?.thread?.let(faces::participants)
        participants.isVisible = !stack?.faces.isNullOrEmpty()
        if (stack == null || stack.faces.isEmpty()) return null
        participants.icon = ParticipantStackIcon(stack.faces) { rowBackground }
        participants.text = if (stack.more > 0) "+${stack.more}" else null
        val names = stack.faces.map { it.name } + listOfNotNull(stack.more.takeIf { it > 0 }?.let { "$it more" })
        return "with ${names.joinToString(", ")}"
    }

    private fun turnLabel(turn: Turn) = JBLabel(MarginalisIcons.turnSignal(turn)).apply {
        iconTextGap = JBUI.scale(2)
        border = JBUI.Borders.emptyLeft(6)
    }

    private fun JBLabel.showCount(count: Int) {
        isVisible = count > 0
        text = count.toString()
    }
}

private class RowWords : ColoredTreeCellRenderer() {
    override fun customizeCellRenderer(
        tree: JTree,
        value: Any?,
        selected: Boolean,
        expanded: Boolean,
        leaf: Boolean,
        row: Int,
        hasFocus: Boolean,
    ) {
        val node = value as? DefaultMutableTreeNode ?: return
        when (val data = node.userObject) {
            is NodeData.Section -> {
                append(data.title, SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
                append("  ${data.count}", SimpleTextAttributes.GRAYED_ATTRIBUTES)
                if (data.blockers > 0) {
                    append("  ·  ${data.blockers} blocker${if (data.blockers > 1) "s" else ""}", SimpleTextAttributes.ERROR_ATTRIBUTES)
                }
            }
            is NodeData.WalkthroughNode -> {
                append(data.title, SimpleTextAttributes.REGULAR_ATTRIBUTES)
                append("  ${data.count}", SimpleTextAttributes.GRAYED_ATTRIBUTES)
            }
            is NodeData.ProjectNode -> {
                icon = MarginalisIcons.ProjectMark
                append("Project", SimpleTextAttributes.REGULAR_ATTRIBUTES)
                append("  ${data.stepLabel ?: data.count}", SimpleTextAttributes.GRAYED_ATTRIBUTES)
            }
            is NodeData.DirNode -> {
                icon = AllIcons.Nodes.Folder
                append(data.name, SimpleTextAttributes.REGULAR_ATTRIBUTES)
                append("  ${data.count}", SimpleTextAttributes.GRAYED_ATTRIBUTES)
            }
            is NodeData.FileNode -> {
                icon = FileTypeManager.getInstance().getFileTypeByFileName(data.name).icon
                    ?: AllIcons.FileTypes.Any_type
                append(data.name, SimpleTextAttributes.REGULAR_ATTRIBUTES)
                data.stepLabel?.let { append("  $it", SimpleTextAttributes.GRAYED_ATTRIBUTES) }
            }
            is NodeData.ThreadNode -> {
                val thread = data.thread
                icon = MarginalisIcons.withLeadingSignal(MarginalisIcons.markOf(listOf(thread)), ThreadSignal.of(thread))
                if (data.walkthroughPrefix != null) {
                    append("${data.walkthroughPrefix}  ", SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES)
                }
                val line = thread.line?.let { "L${it + 1}" }
                val where = when {
                    thread.isProjectLevel -> "project"
                    data.namesItsFile -> listOfNotNull(thread.file?.substringAfterLast('/'), line).joinToString(" ")
                    else -> line ?: "file"
                }
                append("$where  ", SimpleTextAttributes.GRAYED_ATTRIBUTES)
                val preview = MarkdownRenderer.previewText(thread.messages.firstOrNull()?.body ?: "")
                append(
                    StringUtil.shortenTextWithEllipsis(preview, 70, 0),
                    if (thread.severity == Severity.NIT) SimpleTextAttributes.GRAYED_ATTRIBUTES
                    else SimpleTextAttributes.REGULAR_ATTRIBUTES,
                )
            }
            else -> {}
        }
    }
}

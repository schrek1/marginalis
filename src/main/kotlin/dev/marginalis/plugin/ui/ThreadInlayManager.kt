package dev.marginalis.plugin.ui

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.Inlay
import com.intellij.openapi.editor.ex.EditorEx
import com.intellij.openapi.editor.ex.util.EditorUtil
import com.intellij.openapi.editor.impl.EditorEmbeddedComponentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.Key
import com.intellij.util.ui.JBUI
import dev.marginalis.core.CommentThread
import dev.marginalis.core.Message
import dev.marginalis.core.PanelWidth
import dev.marginalis.core.ThreadStatus
import dev.marginalis.plugin.store.MarginalisStore

object ThreadInlayManager {

    private val OPEN_INLAYS = Key.create<MutableMap<String, Pair<Inlay<*>, ThreadPanel>>>("marginalis.open.inlays")
    private val STORE_SUBSCRIPTION = Key.create<Disposable>("marginalis.store.subscription")
    private val PAGE_AT_BOTTOM_BEFORE = Key.create<Boolean>("marginalis.page.at.bottom.before")

    val SHOWN_THREADS = Key.create<ShownThreads>("marginalis.shown.threads")

    // Kept only while the IDE runs: a restart brings every panel back to its default width.
    private val draggedWidths = mutableMapOf<String, Int>()

    fun toggle(project: Project, editor: Editor, thread: CommentThread) {
        val open = openInlays(editor)
        open.remove(thread.id)?.let { (inlay, _) ->
            // A document reload disposes inlays behind our back; a stale
            // entry is not an open panel.
            val wasOpen = inlay.isValid
            Disposer.dispose(inlay)
            if (wasOpen) return
        }
        openPanel(project, editor, thread, ensureStored = {})
    }

    fun open(project: Project, editor: Editor, thread: CommentThread, revealing: Message? = null) {
        val panel = openPanel(project, editor, thread, ensureStored = {}) ?: return
        panel.markReadWhatWasMarkedUnread()
        revealing?.let { ApplicationManager.getApplication().invokeLater { panel.reveal(it) } }
    }

    fun restore(project: Project, editor: Editor, thread: CommentThread) {
        if (openPanelOf(editor, thread) == null) addPanel(project, editor, thread, ensureStored = {})
    }

    fun openThreadIds(editor: Editor): List<String> =
        editor.getUserData(OPEN_INLAYS)?.filterValues { (inlay, _) -> inlay.isValid }?.keys?.toList().orEmpty()

    fun isOpenInAnyEditor(project: Project, thread: CommentThread): Boolean =
        editorsOf(project).any { thread.id in openThreadIds(it) }

    fun closeInEveryEditor(project: Project, threads: List<CommentThread>) {
        for (editor in editorsOf(project)) threads.forEach { close(editor, it.id) }
    }

    private fun editorsOf(project: Project): List<Editor> =
        EditorFactory.getInstance().allEditors.filter { it.project == project }

    /** @param markerDocument the file's document the thread anchors to; a review diff editor shows a copy of it */
    fun openDraft(project: Project, editor: Editor, thread: CommentThread, markerDocument: Document = editor.document) {
        openPanel(project, editor, thread) {
            val store = MarginalisStore.getInstance(project)
            if (store.threads.byId(thread.id) == null) {
                MarginalisMarkers.attach(project, thread, markerDocument)
                store.threads.add(thread)
            }
        }
    }

    private fun openInlays(editor: Editor): MutableMap<String, Pair<Inlay<*>, ThreadPanel>> =
        editor.getUserData(OPEN_INLAYS) ?: mutableMapOf<String, Pair<Inlay<*>, ThreadPanel>>()
            .also { editor.putUserData(OPEN_INLAYS, it) }

    private fun openPanel(project: Project, editor: Editor, thread: CommentThread, ensureStored: () -> Unit): ThreadPanel? {
        LastStep.getInstance(project).landedOn(thread)
        return openPanelOf(editor, thread)
            ?: addPanel(project, editor, thread, ensureStored)?.also { panel ->
                ApplicationManager.getApplication().invokeLater { panel.focusDefault() }
            }
    }

    private fun openPanelOf(editor: Editor, thread: CommentThread): ThreadPanel? {
        val open = openInlays(editor)
        val (inlay, panel) = open[thread.id] ?: return null
        // Document reloads dispose inlays behind our back; a stale entry
        // must not veto reopening.
        if (inlay.isValid) return panel
        open.remove(thread.id)
        return null
    }

    private fun addPanel(project: Project, editor: Editor, thread: CommentThread, ensureStored: () -> Unit): ThreadPanel? {
        val line = lineOf(project, editor, thread)?.coerceAtMost(editor.document.lineCount - 1) ?: return null
        val panel = ThreadPanel(
            project,
            editor,
            thread,
            ensureStored,
            onClose = { close(editor, thread.id) },
            hostWidth = { inlayWidth(editor, draggedWidths[thread.id]) },
            onWidthDragged = { dragged -> draggedWidths[thread.id] = inlayWidth(editor, dragged) },
        )
        val aboveFirstLine = thread.isFileLevel
        val offset =
            if (aboveFirstLine) editor.document.getLineStartOffset(0)
            else belowCollapsedFolds(editor, editor.document.getLineEndOffset(line.coerceAtLeast(0)))
        val inlay = EditorEmbeddedComponentManager.getInstance().addComponent(
            editor as EditorEx,
            panel,
            EditorEmbeddedComponentManager.Properties(
                EditorEmbeddedComponentManager.ResizePolicy.none(),
                null,
                true, // relatesToPrecedingText
                aboveFirstLine, // showAbove
                0,
                offset,
            ),
        ) ?: return null
        keepScrollRoomBelow(editor, inlay)
        // The panel sizes from the live viewport width; scrolling fires this
        // too, with the width unchanged.
        editor.scrollingModel.addVisibleAreaListener(
            { event ->
                if (event.newRectangle.width != event.oldRectangle?.width) panel.refresh()
            },
            inlay,
        )
        openInlays(editor)[thread.id] = inlay to panel
        installStoreListener(project, editor)
        return panel
    }

    /**
     * A panel near the end of a short file would otherwise end at the editor's bottom edge, under any toolbar floating
     * there; a page of scroll room below the last line lets it rise clear. The editor's own setting comes back once its
     * last panel closes.
     */
    private fun keepScrollRoomBelow(editor: Editor, inlay: Inlay<*>) {
        val settings = editor.settings
        if (editor.getUserData(PAGE_AT_BOTTOM_BEFORE) == null) {
            editor.putUserData(PAGE_AT_BOTTOM_BEFORE, settings.isAdditionalPageAtBottom)
            settings.isAdditionalPageAtBottom = true
        }
        Disposer.register(inlay) {
            if (editor.isDisposed || openInlays(editor).values.any { (other, _) -> other !== inlay && other.isValid }) return@register
            editor.getUserData(PAGE_AT_BOTTOM_BEFORE)?.let { before -> settings.isAdditionalPageAtBottom = before }
            editor.putUserData(PAGE_AT_BOTTOM_BEFORE, null)
        }
    }

    /**
     * The platform paints no block inlay anchored inside a collapsed fold, nor at its start; the end of the fold's last
     * line puts the panel right under the line the fold joins.
     */
    private tailrec fun belowCollapsedFolds(editor: Editor, lineEnd: Int): Int {
        val fold = editor.foldingModel.allFoldRegions
            .firstOrNull { !it.isExpanded && it.startOffset <= lineEnd && lineEnd < it.endOffset }
            ?: return lineEnd
        return belowCollapsedFolds(editor, editor.document.getLineEndOffset(editor.document.getLineNumber(fold.endOffset)))
    }

    private fun lineOf(project: Project, editor: Editor, thread: CommentThread): Int? {
        val shown = editor.getUserData(SHOWN_THREADS)
        return if (shown != null) shown.lineOf(thread) else MarginalisStore.getInstance(project).syncLine(thread) ?: 0
    }

    private fun close(editor: Editor, threadId: String) {
        val open = editor.getUserData(OPEN_INLAYS) ?: return
        open.remove(threadId)?.let { (inlay, _) -> Disposer.dispose(inlay) }
    }

    /**
     * Editor user data outlives the plugin's classloader — anything of ours
     * left behind (panels, inlays, even Key values) pins it after a dynamic unload.
     */
    fun disposeAll() {
        for (editor in EditorFactory.getInstance().allEditors) {
            editor.getUserData(OPEN_INLAYS)?.values?.forEach { (inlay, _) -> Disposer.dispose(inlay) }
            editor.putUserData(OPEN_INLAYS, null)
            editor.putUserData(PAGE_AT_BOTTOM_BEFORE, null)
            editor.getUserData(STORE_SUBSCRIPTION)?.let(Disposer::dispose)
            editor.putUserData(SHOWN_THREADS, null)
        }
    }

    private fun inlayWidth(editor: Editor, dragged: Int?): Int =
        PanelWidth(margin = JBUI.scale(120), narrowest = JBUI.scale(360), widest = JBUI.scale(800))
            .of(editor.scrollingModel.visibleArea.width, dragged)

    private fun installStoreListener(project: Project, editor: Editor) {
        if (editor.getUserData(STORE_SUBSCRIPTION) != null) return
        val store = MarginalisStore.getInstance(project)
        val listening = store.threads.observe { thread ->
            ApplicationManager.getApplication().invokeLater {
                if (editor.isDisposed) return@invokeLater
                if (store.threads.byId(thread.id) == null || thread.status is ThreadStatus.Resolved) {
                    close(editor, thread.id)
                }
            }
        }
        val subscription = Disposable {
            listening.close()
            editor.putUserData(STORE_SUBSCRIPTION, null)
        }
        editor.putUserData(STORE_SUBSCRIPTION, subscription)
        EditorUtil.disposeWithEditor(editor, subscription)
    }
}

class ShownThreads private constructor(val file: String, val showsThreads: Boolean, val lineOf: (CommentThread) -> Int?) {
    companion object {
        fun at(file: String, lineOf: (CommentThread) -> Int?) = ShownThreads(file, showsThreads = true, lineOf)

        fun none(file: String) = ShownThreads(file, showsThreads = false) { null }
    }
}

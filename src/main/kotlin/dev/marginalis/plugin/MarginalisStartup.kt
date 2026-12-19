package dev.marginalis.plugin

import com.intellij.ide.ActivityTracker
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.Document
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.editor.impl.DocumentMarkupModel
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.startup.ProjectActivity
import com.intellij.openapi.util.TextRange
import com.intellij.openapi.vfs.VirtualFile
import dev.marginalis.core.AnchorPolicy
import dev.marginalis.core.CommentThread
import dev.marginalis.core.ThreadStatus
import dev.marginalis.plugin.actions.FileThreadsTabRowAction
import dev.marginalis.plugin.store.MarginalisPersistence
import dev.marginalis.plugin.store.MarginalisStore
import dev.marginalis.plugin.ui.CoalescedEdtRunner
import dev.marginalis.plugin.ui.FileTurn
import dev.marginalis.plugin.ui.MarginalisMarkers
import dev.marginalis.plugin.ui.tab.ProjectTab

class MarginalisStartup : ProjectActivity {

    override suspend fun execute(project: Project) {
        ApplicationManager.getApplication().invokeLater { FileThreadsTabRowAction.attachToTabRow() }
        val store = MarginalisStore.getInstance(project)

        store.threads.addListener { thread ->
            ApplicationManager.getApplication().invokeLater {
                if (project.isDisposed) return@invokeLater
                syncMarker(project, thread)
                thread.file?.let { FileTurn.track(project, it) }
            }
            store.scheduleSave()
        }
        refreshTabOnChange(project, store)
        orphanOnEdit(project, store)
        store.onLiveChange(store) {
            ApplicationManager.getApplication().invokeLater {
                if (!project.isDisposed) refreshAllIcons(project, store)
            }
        }
        val saved = MarginalisPersistence.load(project)
        store.handBack.restore(saved.handedBackAt)
        store.threads.restoreDeletedRelays(saved.deletedRelays)
        val persisted = saved.threads
        if (persisted.isEmpty()) {
            store.markSavedThreadsRead()
        } else {
            ApplicationManager.getApplication().invokeLater {
                if (project.isDisposed) return@invokeLater
                for (thread in persisted) {
                    rehydrate(project, thread)
                    store.rehydrate(thread)
                }
                store.markSavedThreadsRead()
                // Attach assigns solo icons; group shared lines per file.
                val files = persisted.mapNotNull { it.file }.distinct()
                files.forEach { MarginalisMarkers.refreshIcons(project, it) }
                files.forEach { FileTurn.track(project, it) }
                // One notification after the silent bulk load refreshes every UI surface.
                persisted.lastOrNull()?.let { store.threads.notifyChanged(it) }
            }
        }
        ApplicationManager.getApplication().invokeLater {
            if (!project.isDisposed) ProjectTab.openOnStartup(project)
        }
    }

    private fun refreshAllIcons(project: Project, store: MarginalisStore) {
        store.threads.all().mapNotNull { it.file }.distinct().forEach { MarginalisMarkers.refreshIcons(project, it) }
    }

    private fun orphanOnEdit(project: Project, store: MarginalisStore) {
        val orphanCheck = CoalescedEdtRunner(project) { store.orphanThreadsWhoseCodeIsGone() }
        EditorFactory.getInstance().eventMulticaster.addDocumentListener(
            object : DocumentListener {
                override fun documentChanged(event: DocumentEvent) {
                    if (store.hasMarkerIn(event.document)) orphanCheck.request()
                }
            },
            store,
        )
    }

    private fun refreshTabOnChange(project: Project, store: MarginalisStore) {
        val refresh = CoalescedEdtRunner(project) {
            ProjectTab.refreshPresentation(project)
            ActivityTracker.getInstance().inc()
        }
        store.threads.addListener { refresh.request() }
    }

    // EDT. An orphaned line thread stays orphaned: moving a line anchor is the
    // agent's call (comment_reanchor), not a guess made at startup.
    private fun rehydrate(project: Project, thread: CommentThread) {
        val path = thread.file ?: return
        val vFile = project.guessProjectDir()?.findFileByRelativePath(path)
        if (thread.isFileLevel) {
            when {
                vFile == null -> thread.markOrphaned()
                thread.status is ThreadStatus.Orphaned -> thread.reopen()
            }
            return
        }
        if (thread.status !is ThreadStatus.Open) return
        reanchor(project, thread, vFile)
    }

    private fun reanchor(project: Project, thread: CommentThread, vFile: VirtualFile?) {
        val document = vFile?.let { FileDocumentManager.getInstance().getDocument(it) }
        if (document == null) {
            thread.markOrphaned()
            return
        }
        val found = AnchorPolicy.findAnchor(
            lineCount = document.lineCount,
            lineTextAt = { lineText(document, it) },
            nearLine = thread.line ?: 0,
            anchorText = thread.anchorText ?: "",
            segment = thread.segment,
        )
        if (found == null) {
            thread.markOrphaned()
            return
        }
        thread.line = found.line
        MarginalisMarkers.attach(project, thread, document)
    }

    private fun lineText(document: Document, line: Int): String =
        document.getText(TextRange(document.getLineStartOffset(line), document.getLineEndOffset(line)))

    // Resolved threads carry no marker: after edits a stale checkmark drifts
    // onto unrelated lines. Always refresh icons — with several threads on a
    // line, the combined icon's owner may have changed.
    private fun syncMarker(project: Project, thread: CommentThread) {
        val store = MarginalisStore.getInstance(project)
        val marker = store.markerOf(thread)
        when {
            store.threads.byId(thread.id) == null || thread.status is ThreadStatus.Resolved -> {
                if (store.threads.byId(thread.id) == null) {
                    store.drafts.remove(thread.id)
                    store.forgetFoldView(thread.id)
                }
                if (marker != null) {
                    if (marker.isValid) {
                        DocumentMarkupModel.forDocument(marker.document, project, false)
                            ?.removeHighlighter(marker)
                    }
                    store.removeMarker(thread)
                }
            }

            thread.line == null -> {}

            store.orphanIfItsCodeIsGone(thread) -> store.threads.notifyChanged(thread)

            thread.status is ThreadStatus.Open && marker == null -> {
                val base = project.guessProjectDir() ?: return
                val vFile = thread.file?.let { base.findFileByRelativePath(it) } ?: return
                val document = FileDocumentManager.getInstance().getDocument(vFile) ?: return
                MarginalisMarkers.attach(project, thread, document)
            }
        }
        if (store.markerOf(thread) == null) MarginalisMarkers.removeSelectionBlock(project, thread)
        val recoloured = if (store.threads.byId(thread.id) == null && thread.order != null) store.threads.all().mapNotNull { it.file } else emptyList()
        (listOfNotNull(thread.file) + recoloured).distinct().forEach { MarginalisMarkers.refreshIcons(project, it) }
    }
}

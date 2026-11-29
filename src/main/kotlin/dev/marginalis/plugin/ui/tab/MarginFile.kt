package dev.marginalis.plugin.ui.tab

import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.fileEditor.impl.EditorHistoryManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectCloseListener
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.testFramework.LightVirtualFile
import java.util.concurrent.ConcurrentHashMap

// The tab's file is a plain platform file, told apart by its user data: the platform keeps closed files around (recent
// files, Reopen Closed Tab, type caches), and a file of our own class would keep the plugin's class loader after an
// unload. A platform file can't be found again by URL, so ProjectTab reopens the tab itself after a restart.
object MarginFile {

    private val MARGIN_TAB = Key.create<Boolean>("marginalis.marginTab")

    private val tabsByProject = ConcurrentHashMap<String, LightVirtualFile>()

    fun of(project: Project): VirtualFile = tabsByProject.computeIfAbsent(project.locationHash) { newTab() }

    fun isMargin(file: VirtualFile?): Boolean = file?.getUserData(MARGIN_TAB) == true

    fun withdraw() {
        tabsByProject.values.forEach(::retire)
        tabsByProject.clear()
    }

    private fun newTab() = LightVirtualFile("Margin").apply {
        isWritable = false
        putUserData(MARGIN_TAB, true)
        forgetStackTraces()
    }

    private fun retire(tab: LightVirtualFile) {
        tab.putUserData(MARGIN_TAB, null)
        tab.isValid = false
        tab.forgetStackTraces()
    }

    // The platform notes the stack that created or invalidated a light file in its user data (since 2026.x), and such a
    // stack names our classes. Key names are not unique, so every key is checked for a Throwable. The registry drops keys
    // nothing refers to and leaves gaps, so the scan runs up to the newest key's index, which a new key's hash code is.
    private fun LightVirtualFile.forgetStackTraces() {
        val newestIndex = Key.create<Any>("marginalis.newestKey").hashCode()
        for (index in 0..newestIndex) {
            val key = Key.getKeyByIndex<Any>(index) ?: continue
            if (getUserData(key) is Throwable) putUserData(key, null)
        }
    }

    class ProjectClosed : ProjectCloseListener {
        override fun projectClosed(project: Project) {
            tabsByProject.remove(project.locationHash)?.let(::retire)
        }
    }

    class ListedOnceInRecentFiles : FileEditorManagerListener {
        override fun fileOpened(source: FileEditorManager, file: VirtualFile) {
            if (!isMargin(file)) return
            val history = EditorHistoryManager.getInstance(source.project)
            history.fileList.filter(::isMargin).dropLast(1).forEach(history::removeFile)
        }
    }
}

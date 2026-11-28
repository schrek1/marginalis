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
        forgetCreationTrace()
    }

    // Since 2026.x a light file keeps the stack it was created on, and that stack names our classes. The key is found by
    // its name, as the floor has neither the key nor a setter; should the name change, only the leak comes back.
    @Suppress("UNCHECKED_CAST")
    private fun LightVirtualFile.forgetCreationTrace() {
        (Key.findKeyByName("CREATION_TRACE") as Key<Any>?)?.let { putUserData(it, "the Marginalis Margin tab") }
    }

    private fun retire(tab: LightVirtualFile) {
        tab.putUserData(MARGIN_TAB, null)
        tab.isValid = false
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

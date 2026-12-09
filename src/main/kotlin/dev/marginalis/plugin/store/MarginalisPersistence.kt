package dev.marginalis.plugin.store

import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.vfs.toNioPathOrNull
import dev.marginalis.core.ThreadsCodec
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

object MarginalisPersistence {
    private val log = logger<MarginalisPersistence>()

    private fun storageFile(project: Project): Path? =
        project.guessProjectDir()?.toNioPathOrNull()?.resolve(".idea")?.resolve("marginalis.json")

    @Synchronized
    fun save(project: Project, document: ThreadsCodec.Document) {
        val path = storageFile(project) ?: return
        try {
            Files.createDirectories(path.parent)
            writeWhole(path, ThreadsCodec.encode(document.threads, document.handedBackAt, document.deletedRelays))
        } catch (e: Exception) {
            log.warn("Failed to save margin threads to $path", e)
        }
    }

    // Written in place, the file is empty for a moment: a reader then, or a crash, loses every thread.
    private fun writeWhole(path: Path, text: String) {
        val written = Files.createTempFile(path.parent, path.fileName.toString(), ".tmp")
        try {
            Files.writeString(written, text)
            try {
                Files.move(written, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(written, path, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(written)
        }
    }

    fun load(project: Project): ThreadsCodec.Document {
        val path = storageFile(project) ?: return ThreadsCodec.Document.EMPTY
        if (!Files.exists(path)) return ThreadsCodec.Document.EMPTY
        return try {
            ThreadsCodec.decodeDocument(Files.readString(path))
        } catch (e: Exception) {
            log.warn("Failed to load margin threads from $path — starting empty", e)
            ThreadsCodec.Document.EMPTY
        }
    }
}

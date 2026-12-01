package dev.marginalis.plugin

import com.google.gson.JsonParser
import com.intellij.testFramework.replaceService
import dev.marginalis.plugin.store.MarginalisStore
import dev.marginalis.plugin.testing.PluginUnload
import dev.marginalis.plugin.testing.SavedProjectTestCase
import java.nio.file.Files

class UnloadingSavesTest : SavedProjectTestCase() {

    fun testUpdatingThePluginSavesWhereEachThreadSitsNow() {
        openShop()
        val id = agent.addOnLine(12, "body" to "check the bounds")
        waitForSave(id)
        editInIde({ it.insertString(0, "// header\n".repeat(25)) })

        assertNull(PluginUnload.forUpdate())

        val saved = JsonParser.parseString(Files.readString(shop.savedThreads)).asJsonObject
            .getAsJsonArray("threads").map { it.asJsonObject }.single { it["id"].asString == id }
        assertEquals(36, saved["line"].asInt)

        reopen()

        assertEquals("open", agent.thread(id).string("status"))
        assertEquals(37, agent.thread(id)["line"].asInt)
    }

    fun testUnloadingBeforeTheMarginLoadedKeepsTheSavedThreads() {
        openShop()
        val id = agent.addOnLine(12, "body" to "check the bounds")
        waitForSave(id)
        // What the platform hands a re-enabled plugin: a new store its startup has not filled from the file yet.
        shop.project.replaceService(MarginalisStore::class.java, MarginalisStore(shop.project), testRootDisposable)

        assertNull(PluginUnload.forUpdate())

        val saved = Files.readString(shop.savedThreads)
        assertTrue("the unload overwrote the saved threads: $saved", saved.contains(id))
    }
}

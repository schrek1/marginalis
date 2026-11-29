package dev.marginalis.plugin

import com.intellij.icons.AllIcons
import com.intellij.ide.plugins.PluginManagerCore
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VirtualFile
import dev.marginalis.plugin.testing.PluginUnload
import dev.marginalis.plugin.ui.TurnSignalIconPatcher
import dev.marginalis.plugin.ui.tab.MarginFile
import dev.marginalis.plugin.ui.tab.MarginTabTestCase

class UnloadingThePluginTest : MarginTabTestCase() {

    private val base = AllIcons.FileTypes.Text

    private fun badge(): Any {
        val file = project.guessProjectDir()!!.findFileByRelativePath(SAMPLE)!!
        return TurnSignalIconPatcher().patchIcon(base, file, 0, project)
    }

    fun testUpdatingThePluginWithTheTabOpenTakesItsMarksPanelsBadgesAndTabOutOfTheIde() {
        showTheTabWhenAProjectOpens()
        sample()
        val thread = agent.addOnLine(5, "body" to "Still open in the editor")
        agent.add("file" to SAMPLE, "body" to "About the whole file")
        user.open(thread)
        tab.settle()
        assertNotNull(user.gutterIcon(SAMPLE, 5))
        assertEquals(1, user.gutterIconsOnLine(SAMPLE, 1).size)
        assertEquals(1, user.panels().size)
        assertNotSame(base, badge())
        var badgeWhileUnloading: Any? = null
        val tabFile = tab.file

        val failure = tab.unloadPluginForUpdate {
            badgeWhileUnloading = badge()
        }

        assertNull(failure)
        assertSame(base, badgeWhileUnloading)
        assertFalse(MarginFile.isMargin(tabFile))
        assertFalse(tab.isOpen)
        assertEquals(emptyList<Any>(), user.gutterIconsOnLine(SAMPLE, 5))
        assertEquals(emptyList<Any>(), user.gutterIconsOnLine(SAMPLE, 1))
        assertEquals(emptyList<Any>(), user.panels())
    }

    fun testUpdatingThePluginTakesEveryProjectsTabOutOfTheIde() {
        showTheTabWhenAProjectOpens()
        withTwin { _, there ->
            val files = listOf(tab.file, there.file)

            val failure = tab.unloadPluginForUpdate()
            there.settle()

            assertNull(failure)
            assertEquals(emptyList<VirtualFile>(), tab.marginTabs())
            assertEquals(emptyList<VirtualFile>(), there.marginTabs())
            assertTrue(files.none { it.isValid })
        }
    }

    fun testUpdatingThePluginClearsAStackTheIdeNotedOnTheTabFileWhereverItsKeyIsRegistered() {
        // The IDE's key registry drops keys nothing refers to, so a long-running IDE has gaps below the key it uses.
        repeat(2000) { Key.create<Any>("test.discardedKey$it") }
        System.gc()
        val stackNotedByTheIde = Key.create<Throwable>("test.stackNotedByTheIde")
        val tabFile = tab.file
        tabFile.putUserData(stackNotedByTheIde, Throwable())

        val failure = tab.unloadPluginForUpdate()

        assertNull(failure)
        assertNull(tabFile.getUserData(stackNotedByTheIde))
    }

    fun testUpdatingThePluginWithTheTabInOnlyOneHalfOfASplitTakesItOutOfTheIde() {
        // GIVEN - the Margin tab is open beside a file, and that file alone is split off into a second half
        sample()
        tab.open()
        tab.openFileInFront(SAMPLE)
        tab.splitOffWithout(SAMPLE)
        assertEquals(listOf(1, 0), tab.marginTabsInEachHalf())

        // WHEN - the plugin unloads for an update
        val failure = tab.unloadPluginForUpdate()

        // THEN - the half without the tab is no reason to fail, and the tab is gone from the IDE
        assertNull(failure)
        assertFalse(tab.isOpen)
    }

    fun testUnloadingAnotherPluginLeavesTheMarginAsItWas() {
        sample()
        val thread = agent.addOnLine(5, "body" to "Still open in the editor")
        user.open(thread)

        val failure = PluginUnload.forUpdate(of = PluginManagerCore.getPlugin(PluginManagerCore.CORE_ID)!!)
        tab.settle()

        assertNull(failure)
        assertTrue(tab.isOpen)
        assertNotNull(user.gutterIcon(SAMPLE, 5))
        assertEquals(1, user.panels().size)
        assertNotSame(base, badge())
    }
}

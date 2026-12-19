package dev.marginalis.plugin.actions

import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.testFramework.PlatformTestUtil
import dev.marginalis.plugin.testing.PluginUnload
import dev.marginalis.plugin.testing.SavedProjectTestCase

class PillInTheTabRowTest : SavedProjectTestCase() {

    private val actions get() = ActionManager.getInstance()
    private var standInRegistered = false

    private val tabRow: DefaultActionGroup get() = actions.getAction(TAB_ROW) as DefaultActionGroup
    private val pill get() = actions.getAction("marginalis.fileThreadsTabRow")

    override fun setUp() {
        super.setUp()
        if (actions.getAction(TAB_ROW) == null) {
            actions.registerAction(TAB_ROW, DefaultActionGroup())
            standInRegistered = true
        }
        FileThreadsTabRowAction.detachFromTabRow()
    }

    override fun tearDown() {
        try {
            if (standInRegistered) actions.unregisterAction(TAB_ROW) else FileThreadsTabRowAction.attachToTabRow()
        } catch (e: Throwable) {
            addSuppressedException(e)
        } finally {
            super.tearDown()
        }
    }

    fun testThePillJoinsTheTabRowWhenAProjectOpensAndLeavesItWhenThePluginUnloads() {
        assertFalse(tabRow.containsAction(pill))

        openShop()
        PlatformTestUtil.waitWithEventsDispatching("the pill never joined the tab row", { tabRow.containsAction(pill) }, 10)

        assertNull(PluginUnload.forUpdate())
        assertFalse(tabRow.containsAction(pill))
    }

    private companion object {
        const val TAB_ROW = "EditorTabsToolbarActions"
    }
}

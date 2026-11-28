package dev.marginalis.plugin.sandbox.scenarios

import dev.marginalis.plugin.sandbox.Agent
import dev.marginalis.plugin.sandbox.Sandbox
import dev.marginalis.plugin.sandbox.SandboxScenario
import dev.marginalis.plugin.sandbox.SandboxUi
import dev.marginalis.plugin.sandbox.UnifiedDiffUi
import dev.marginalis.plugin.sandbox.readUntil
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import kotlin.io.path.readText

/** MARG-285: thread icons show in a diff switched to Unified view, for a revision's copy and for Local Changes alike. */
class UnifiedDiffIconsTest : SandboxScenario("unified_diff_icons") {

    private lateinit var onParse: String

    @BeforeAll
    fun seedThreads() {
        SandboxUi.showToolWindow()
        onParse = Agent.agentAddsLineThread(FILE, 2, "On parse's split")
        Agent.agentAddsLineThread(FILE, 6, "On total's sum")
        Thread.sleep(1_000)
    }

    @Test
    @Order(1)
    fun revisionCopy() = case("revision_copy") {
        SandboxUi.closeAllEditors()
        UnifiedDiffUi.openRevisionDiff(FILE, BASE, CHANGED)
        checkIconsAndClick("a commit diff")
    }

    @Test
    @Order(2)
    fun localChanges() = case("local_changes") {
        SandboxUi.closeAllEditors()
        UnifiedDiffUi.openLocalDiff(FILE, CHANGED)
        checkIconsAndClick("a Local Changes diff")
    }

    private fun checkIconsAndClick(diff: String) {
        val texts = readUntil("thread icons on the unified lines $ANCHORED", read = { UnifiedDiffUi.iconLineTexts() }) { it == ANCHORED }
        check("$diff in Unified view shows the threads' icons on their lines", texts == ANCHORED, texts)
        shot(diff.replace(' ', '_'))
        UnifiedDiffUi.clickIcon(ANCHORED.first { "split" in it })
        val open = readUntil("thread $onParse open in the unified diff", read = { UnifiedDiffUi.threadIdsOpen() }) { onParse in it }
        check("clicking an icon in $diff opens its thread there", onParse in open, open)
    }

    private companion object {
        const val FILE = "src/review_target.py"
        val BASE = Sandbox.harness.resolve("project-template").resolve(FILE).readText().replace("\r\n", "\n")

        /** The other side: an import added on top, legacy_helper removed; the threads' lines stay unchanged. */
        val CHANGED = "import csv\n\n\n" + BASE.substringBefore("def legacy_helper").trimEnd() + "\n"

        val ANCHORED = listOf("    return sum(values)", "    return text.split(\",\")").sorted()
    }
}

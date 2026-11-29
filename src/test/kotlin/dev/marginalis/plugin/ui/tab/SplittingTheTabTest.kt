package dev.marginalis.plugin.ui.tab

class SplittingTheTabTest : MarginTabTestCase() {

    override fun setUp() {
        super.setUp()
        showTheTabWhenAProjectOpens()
    }

    fun testAPinOnEitherHalfOfASplitSurvivesAReload() {
        tab.open()
        tab.openInASplit(pinned = true)

        tab.reloadPlugin()

        assertTrue(tab.isPinned)
    }
}

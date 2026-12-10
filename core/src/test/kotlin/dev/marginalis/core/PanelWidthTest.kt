package dev.marginalis.core

import io.kotest.matchers.shouldBe
import kotlin.test.Test

class PanelWidthTest {

    private val width = PanelWidth(margin = 120, narrowest = 360, widest = 800)

    @Test
    fun `an undragged panel fills the editor up to the cap`() {
        width.of(visibleWidth = 700, dragged = null) shouldBe 580
        width.of(visibleWidth = 1600, dragged = null) shouldBe 800
        width.of(visibleWidth = 300, dragged = null) shouldBe 360
    }

    @Test
    fun `a dragged panel goes past the cap up to the editor's visible width`() {
        width.of(visibleWidth = 1600, dragged = 1100) shouldBe 1100
        width.of(visibleWidth = 1600, dragged = 2000) shouldBe 1480
    }

    @Test
    fun `a panel dragged narrower stops at the narrowest width`() {
        width.of(visibleWidth = 1600, dragged = 100) shouldBe 360
    }

    @Test
    fun `a dragged panel narrows with the editor and widens back to what was dragged`() {
        width.of(visibleWidth = 900, dragged = 1100) shouldBe 780
        width.of(visibleWidth = 1600, dragged = 1100) shouldBe 1100
    }
}

package dev.marginalis.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SegmentCaptureTest {

    private val code = """
        def fib(n):
            if n < 2:
                return n
            return fib(n - 1) + fib(n - 2)
    """.trimIndent()

    private fun selecting(from: String, to: String): Segment? {
        val start = code.indexOf(from)
        return Segment.capture(code, start, code.indexOf(to, start) + to.length)
    }

    @Test
    fun `capture_selectionWithinOneLine_quotesSpanWithItsContextAndNoBlock`() {
        val segment = selecting("n < 2", "n < 2")

        assertEquals(Segment("n < 2", prefix = "    if ", suffix = ":"), segment)
    }

    @Test
    fun `capture_selectionOverSeveralLines_carriesWholeBlockWhileExactStaysOnFirstLine`() {
        val segment = selecting("if n < 2", "return n")

        assertEquals(Segment("if n < 2:", prefix = "    ", selection = "if n < 2:\n        return n"), segment)
    }

    @Test
    fun `capture_wholeLinesSelectedUpToNextLineStart_leavesNextLineOutOfBlock`() {
        val start = code.indexOf("    if")
        val end = code.indexOf("    return fib")

        val segment = Segment.capture(code, start, end)

        assertEquals("    if n < 2:\n        return n", segment?.selection)
    }

    @Test
    fun `capture_selectionLongerThanTheCap_keepsItsFirstLinesOnly`() {
        val longFile = (1..AnchorPolicy.SELECTION_MAX_LINES + 50).joinToString("\n") { "line $it" }

        val segment = Segment.capture(longFile, 0, longFile.length)

        assertEquals((1..AnchorPolicy.SELECTION_MAX_LINES).joinToString("\n") { "line $it" }, segment?.selection)
    }

    @Test
    fun `capture_selectionOneLineOverTheCap_dropsItsLastLine`() {
        val oneOver = (1..AnchorPolicy.SELECTION_MAX_LINES + 1).joinToString("\n") { "line $it" }

        val segment = Segment.capture(oneOver, 0, oneOver.length)

        assertEquals((1..AnchorPolicy.SELECTION_MAX_LINES).joinToString("\n") { "line $it" }, segment?.selection)
    }

    @Test
    fun `capture_selectionOfExactlyTheCap_keepsEveryLine`() {
        val atTheCap = (1..AnchorPolicy.SELECTION_MAX_LINES).joinToString("\n") { "line $it" }

        assertEquals(atTheCap, Segment.capture(atTheCap, 0, atTheCap.length)?.selection)
    }

    @Test
    fun `capture_blankFirstLinePart_makesNoSegment`() {
        val start = code.indexOf(":\n    if") + 1

        assertNull(Segment.capture(code, start, code.indexOf("return n")))
    }
}

package dev.marginalis.core

/**
 * Width of a thread panel in the editor. Without a width the user dragged, it fills the editor's visible width up to
 * [widest]; a dragged width may go wider, but never past the visible width, so the editor never scrolls sideways.
 *
 * @param margin room kept free right of the panel
 * @param narrowest the panel never gets narrower, even in a narrower editor
 * @param widest cap of the width the user did not choose
 */
class PanelWidth(private val margin: Int, private val narrowest: Int, private val widest: Int) {

    fun of(visibleWidth: Int, dragged: Int?): Int {
        val room = (visibleWidth - margin).coerceAtLeast(narrowest)
        return dragged?.coerceIn(narrowest, room) ?: room.coerceAtMost(widest)
    }
}

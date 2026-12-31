package com.inkreader.settings

/** What a tap on the page does, by where it lands: two ready layouts, both with a big "forward". */
enum class TapZones(val label: String, private val menu: Zone) {
    /** Menu in the middle, as in most phone readers and on Boox. */
    CENTER("Меню в центре", Zone(0.34f, 0.25f, 0.74f, 0.65f)),
    /** Menu along the top edge, as on Kindle and in KOReader. */
    TOP("Меню сверху", Zone(0f, 0f, 1f, 0.15f));

    enum class Action { PREV, NEXT, MENU }

    /** Fractions of the page. */
    data class Zone(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        operator fun contains(p: Pair<Float, Float>) = p.first >= left && p.first < right && p.second >= top && p.second < bottom
    }

    /** The zones to draw, in the order they win; whatever is left turns forward. */
    fun zones(mirror: Boolean): List<Pair<Zone, Action>> = listOf(menu to Action.MENU, BACK to Action.PREV)
        .map { (z, a) -> (if (mirror) z.copy(left = 1f - z.right, right = 1f - z.left) else z) to a }

    /** Action for a tap at [x], [y] (fractions of the page); [mirror] swaps left and right. */
    fun action(x: Float, y: Float, mirror: Boolean): Action =
        zones(mirror).firstOrNull { (z, _) -> (x to y) in z }?.second ?: Action.NEXT

    companion object {
        private val BACK = Zone(0f, 0f, 0.28f, 1f)
    }
}

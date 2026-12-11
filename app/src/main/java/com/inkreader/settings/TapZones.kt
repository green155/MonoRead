package com.inkreader.settings

/**
 * Taps on the page: a 3×3 grid, row by row from the top-left, one letter per cell:
 * P — previous page, N — next page, M — menu.
 */
object TapZones {
    enum class Action(val code: Char, val label: String) {
        PREV('P', "Назад"), NEXT('N', "Вперёд"), MENU('M', "Меню");
        companion object { fun of(c: Char) = entries.firstOrNull { it.code == c } ?: MENU }
    }

    /** Left third back, right third forward, bottom middle forward, centre and top middle menu. */
    const val DEFAULT = "PMN" + "PMN" + "PNN"

    fun valid(z: String) = z.length == 9 && z.all { c -> Action.entries.any { it.code == c } }

    /** Action for a tap at column [col] and row [row] (0..2); [mirror] swaps left and right. */
    fun action(zones: String, col: Int, row: Int, mirror: Boolean): Action {
        val z = if (valid(zones)) zones else DEFAULT
        val c = if (mirror) 2 - col else col
        return Action.of(z[row.coerceIn(0, 2) * 3 + c.coerceIn(0, 2)])
    }

    /** [zones] with cell [index] switched to the next action. */
    fun cycle(zones: String, index: Int): String {
        val z = if (valid(zones)) zones else DEFAULT
        val next = Action.entries[(Action.of(z[index]).ordinal + 1) % Action.entries.size]
        return z.substring(0, index) + next.code + z.substring(index + 1)
    }
}

package com.inkreader.engine

/** Text taken from laid-out pages. */
object TextFix {
    // A letter, a hyphen at the end of a line, a lowercase letter on the next one.
    private val BROKEN = Regex("(\\p{L})[-­‐‑]\\s*\\n\\s*(\\p{Ll})")

    /**
     * Joins words broken at line ends by hyphenation ("сно-\nска" -> "сноска"), so footnotes,
     * selections, search snippets and read-aloud get whole words.
     */
    fun dehyphenate(s: String): String = s.replace(BROKEN, "$1$2")
}

package com.inkreader.engine

import java.io.File

/**
 * Fonts for reflowable books (EPUB, FB2, TXT...). MuPDF has three of its own (serif, sans,
 * mono); others come as font files through CSS @font-face: Android's system fonts and fonts
 * the user added (copied into [userDir]).
 */
class BookFonts(val userDir: File, private val bundledDir: File? = null) {
    /** [faces]: regular, bold, italic, bold italic file (only regular is required). */
    data class Font(
        val id: String,
        val name: String,
        val cssFamily: String? = null,
        val faces: List<String?> = emptyList(),
        val user: Boolean = false,
    )

    fun all(): List<Font> = listOfNotNull(literata()) + builtIn + system() + user()

    fun find(id: String): Font = all().firstOrNull { it.id == id } ?: builtIn.first()

    /** Literata (SIL OFL), drawn for reading on screens; shipped in the app. */
    private fun literata(): Font? {
        val dir = bundledDir ?: return null
        fun f(style: String) = File(dir, "Literata-$style.ttf").takeIf { it.canRead() }?.path
        val regular = f("Regular") ?: return null
        return Font(LITERATA, "Literata", faces = listOf(regular, f("Bold"), f("Italic"), f("BoldItalic")))
    }

    private fun system(): List<Font> = listOfNotNull(
        systemFont("noto-serif", "Noto Serif", "NotoSerif"),
        systemFont("roboto", "Roboto", "Roboto"),
    )

    private fun systemFont(id: String, name: String, base: String): Font? {
        fun f(style: String) = File("/system/fonts/$base-$style.ttf").takeIf { it.canRead() }?.path
        val regular = f("Regular") ?: return null
        return Font(id, name, faces = listOf(regular, f("Bold"), f("Italic"), f("BoldItalic")))
    }

    /** User fonts, grouped by family: "Literata-Bold.ttf" goes with "Literata-Regular.ttf". */
    private fun user(): List<Font> {
        val files = userDir.listFiles { f -> f.extension.lowercase() in EXTENSIONS }.orEmpty().sortedBy { it.name }
        return files.groupBy { familyOf(it.nameWithoutExtension) }.mapNotNull { (family, group) ->
            fun pick(style: String) = group.firstOrNull { styleOf(it.nameWithoutExtension) == style }?.path
            val regular = pick("regular") ?: group.first().path
            Font("user:$family", family, faces = listOf(regular, pick("bold"), pick("italic"), pick("bolditalic")), user = true)
        }
    }

    /** Deletes a user font family (all its files). */
    fun delete(font: Font) {
        if (!font.user) return
        font.faces.filterNotNull().forEach { File(it).delete() }
    }

    companion object {
        val EXTENSIONS = setOf("ttf", "otf")
        private const val BOOK = "book"
        const val LITERATA = "literata"
        val BUNDLED = listOf("Literata-Regular.ttf", "Literata-Bold.ttf", "Literata-Italic.ttf", "Literata-BoldItalic.ttf")

        val builtIn = listOf(
            Font(BOOK, "Как в книге"),
            Font("serif", "С засечками", cssFamily = "serif"),
            Font("sans", "Без засечек", cssFamily = "sans-serif"),
            Font("mono", "Моноширинный", cssFamily = "monospace"),
        )

        private val STYLE = Regex("[-_ ]?(regular|book|roman|bold ?italic|bolditalic|bold|italic|oblique)$", RegexOption.IGNORE_CASE)

        fun familyOf(name: String) = name.replace(STYLE, "").ifBlank { name }

        fun styleOf(name: String): String {
            val s = STYLE.find(name)?.groupValues?.get(1)?.lowercase()?.replace(" ", "") ?: return "regular"
            return when (s) {
                "bold" -> "bold"
                "italic", "oblique" -> "italic"
                "bolditalic" -> "bolditalic"
                else -> "regular"
            }
        }

        /**
         * The user CSS for a reflowable book. MuPDF's own page margins are removed (the reader
         * draws its own), [lineSpacing] is forced, paragraphs are justified or left-aligned,
         * and the font replaces the book's own unless it is "as in the book".
         */
        fun css(lineSpacing: Float, font: Font, justify: Boolean, indent: Boolean = false, hyphens: Boolean = false): String = buildString {
            val family = when {
                font.faces.isNotEmpty() -> {
                    val descriptors = listOf("", "font-weight:bold;", "font-style:italic;", "font-weight:bold;font-style:italic;")
                    font.faces.forEachIndexed { i, path ->
                        if (path != null) append("@font-face{font-family:'MonoReadFont';${descriptors[i]}src:url('${path.replace("'", "\\'")}')}\n")
                    }
                    "'MonoReadFont'"
                }
                else -> font.cssFamily
            }
            append("@page { margin: 0 !important; }\n")
            append("html, body { margin: 0 !important; padding: 0 !important; }\n")
            append("body, p, div, li, blockquote { line-height: ${"%.2f".format(java.util.Locale.US, lineSpacing)} !important; }\n")
            append(if (justify) "p { text-align: justify; }\n" else "p { text-align: left !important; }\n")
            if (indent) append("p { text-indent: 1.5em !important; }\n")
            append(if (hyphens) "body, p, div, li, blockquote { hyphens: auto; }\n" else "body, p, div, li, blockquote { hyphens: manual !important; }\n")
            if (family != null) {
                append("body, p, div, span, a, li, blockquote, em, strong, i, b, h1, h2, h3, h4, h5, h6, td, th { font-family: $family !important; }\n")
                // Code keeps a fixed-width font whatever the text font is.
                append("pre, code, tt, kbd, samp { font-family: monospace !important; }\n")
            }
        }
    }
}

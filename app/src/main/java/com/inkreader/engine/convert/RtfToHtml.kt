package com.inkreader.engine.convert

import java.nio.charset.Charset

/**
 * Small RTF reader: paragraphs, line breaks, bold/italic, \uN unicode and \'hh
 * bytes in the document code page (\ansicpgNNNN, e.g. 1251 for Cyrillic).
 * Skips font/colour/style tables, pictures and other destinations.
 */
object RtfToHtml {
    private val SKIP_DESTINATIONS = setOf(
        "fonttbl", "colortbl", "stylesheet", "info", "pict", "header", "footer", "headerl", "headerr",
        "footerl", "footerr", "footnote", "listtable", "listoverridetable", "rsidtbl", "generator",
        "xmlnstbl", "themedata", "colorschememapping", "datastore", "latentstyles", "object", "fldinst",
    )

    private class State(var bold: Boolean = false, var italic: Boolean = false, var skip: Boolean = false, var uc: Int = 1)

    fun convert(rtf: ByteArray, title: String?): String {
        var charset: Charset = Charsets.ISO_8859_1
        val out = StringBuilder()
        val para = StringBuilder()
        val bytes = java.io.ByteArrayOutputStream() // pending \'hh bytes
        val stack = ArrayDeque<State>()
        var st = State()
        var skipChars = 0
        var openB = false; var openI = false

        fun flushBytes() {
            if (bytes.size() > 0) { para.appendEscaped(String(bytes.toByteArray(), charset)); bytes.reset() }
        }
        fun syncFormat() {
            if (openB == st.bold && openI == st.italic) return
            flushBytes()
            if (openI && !st.italic) { para.append("</i>"); openI = false }
            if (openB && !st.bold) { para.append("</b>"); openB = false }
            if (!openB && st.bold) { para.append("<b>"); openB = true }
            if (!openI && st.italic) { para.append("<i>"); openI = true }
        }
        fun endPara() {
            flushBytes()
            if (openI) { para.append("</i>"); openI = false }
            if (openB) { para.append("</b>"); openB = false }
            out.append("<p>").append(para).append("</p>\n")
            para.setLength(0)
        }
        fun text(c: Char) {
            if (st.skip) return
            if (skipChars > 0) { skipChars--; return }
            syncFormat(); flushBytes(); para.appendEscaped(c.toString())
        }

        var i = 0
        val n = rtf.size
        while (i < n) {
            val c = rtf[i].toInt().toChar()
            when (c) {
                '{' -> { flushBytes(); stack.addLast(st); st = State(st.bold, st.italic, st.skip, st.uc); i++ }
                '}' -> { flushBytes(); st = stack.removeLastOrNull() ?: State(); i++ }
                '\\' -> {
                    i++
                    if (i >= n) break
                    val ch = rtf[i].toInt().toChar()
                    when {
                        ch == '\'' -> { // hex byte
                            if (i + 2 < n && !st.skip) {
                                val hex = String(rtf, i + 1, 2, Charsets.ISO_8859_1).toIntOrNull(16)
                                if (skipChars > 0) skipChars-- else if (hex != null) { syncFormat(); bytes.write(hex) }
                            }
                            i += 3
                        }
                        ch == '*' -> { st.skip = true; i++ }
                        ch == '\\' || ch == '{' || ch == '}' -> { text(ch); i++ }
                        ch == '~' -> { text(' '); i++ }
                        ch == '-' || ch == '_' -> { if (ch == '_') text('-'); i++ }
                        ch == '\n' || ch == '\r' -> { if (!st.skip) endPara(); i++ }
                        ch.isLetter() -> {
                            val start = i
                            while (i < n && rtf[i].toInt().toChar().isLetter()) i++
                            val word = String(rtf, start, i - start, Charsets.ISO_8859_1)
                            var param: Int? = null
                            val ps = i
                            if (i < n && (rtf[i].toInt().toChar() == '-' || rtf[i].toInt().toChar().isDigit())) {
                                i++
                                while (i < n && rtf[i].toInt().toChar().isDigit()) i++
                                param = String(rtf, ps, i - ps, Charsets.ISO_8859_1).toIntOrNull()
                            }
                            if (i < n && rtf[i].toInt().toChar() == ' ') i++ // delimiter space
                            when (word) {
                                "ansicpg" -> param?.let { cp -> runCatching { Charset.forName("windows-$cp") }.getOrNull()?.let { charset = it } }
                                "par", "sect", "page" -> if (!st.skip) endPara()
                                "line" -> if (!st.skip) { flushBytes(); para.append("<br/>") }
                                "tab" -> text('\t')
                                "emdash" -> text('—'); "endash" -> text('–')
                                "lquote" -> text('‘'); "rquote" -> text('’')
                                "ldblquote" -> text('“'); "rdblquote" -> text('”')
                                "bullet" -> text('•')
                                "b" -> st.bold = param != 0
                                "i" -> st.italic = param != 0
                                "plain" -> { st.bold = false; st.italic = false }
                                "uc" -> st.uc = param ?: 1
                                "u" -> if (!st.skip && param != null) {
                                    flushBytes()
                                    val cp = if (param < 0) param + 65536 else param
                                    syncFormat(); para.append(cp.toChar().toString().let { StringBuilder().appendEscaped(it) })
                                    skipChars = st.uc
                                }
                                else -> if (word in SKIP_DESTINATIONS) st.skip = true
                            }
                        }
                        else -> i++
                    }
                }
                '\r', '\n' -> i++
                else -> {
                    if (!st.skip) {
                        if (skipChars > 0) skipChars-- else {
                            syncFormat()
                            bytes.write(rtf[i].toInt() and 0xFF)
                        }
                    }
                    i++
                }
            }
        }
        if (para.isNotEmpty() || bytes.size() > 0) endPara()
        return htmlDocument(title, out.toString())
    }
}

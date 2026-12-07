package com.inkreader.engine.convert

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream

/**
 * OpenDocument Text (content.xml) to HTML: headings, paragraphs, lists, bold/italic
 * (from automatic styles), line breaks, tables and images (src relative to the ODT zip).
 */
object OdtToHtml {
    private const val TEXT = "urn:oasis:names:tc:opendocument:xmlns:text:1.0"
    private const val STYLE = "urn:oasis:names:tc:opendocument:xmlns:style:1.0"
    private const val FO = "urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0"
    private const val DRAW = "urn:oasis:names:tc:opendocument:xmlns:drawing:1.0"
    private const val TABLE = "urn:oasis:names:tc:opendocument:xmlns:table:1.0"
    private const val XLINK = "http://www.w3.org/1999/xlink"

    /** [image] returns the bytes of a picture referenced from the document (e.g. "Pictures/1.png"), or null. */
    fun convert(contentXml: InputStream, title: String?, image: (String) -> ByteArray? = { null }): String {
        val p = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }.newPullParser()
        p.setInput(contentXml, "UTF-8")

        val bold = mutableSetOf<String>()
        val italic = mutableSetOf<String>()
        var currentStyle: String? = null
        val out = StringBuilder()
        val closers = ArrayDeque<String>()
        var inBody = false

        fun styleTags(styleName: String?): Pair<String, String> {
            styleName ?: return "" to ""
            val o = StringBuilder(); val c = StringBuilder()
            if (styleName in bold) { o.append("<b>"); c.insert(0, "</b>") }
            if (styleName in italic) { o.append("<i>"); c.insert(0, "</i>") }
            return o.toString() to c.toString()
        }

        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> {
                    val ns = p.namespace; val name = p.name
                    if (ns == STYLE && name == "style") currentStyle = p.getAttributeValue(STYLE, "name")
                    if (ns == STYLE && name == "text-properties" && currentStyle != null) {
                        if (p.getAttributeValue(FO, "font-weight") == "bold") bold += currentStyle!!
                        if (p.getAttributeValue(FO, "font-style") == "italic") italic += currentStyle!!
                    }
                    if (ns == "urn:oasis:names:tc:opendocument:xmlns:office:1.0" && name == "body") inBody = true
                    if (!inBody) continue
                    val style = p.getAttributeValue(TEXT, "style-name")
                    val (open, close) = styleTags(style)
                    val tag: Pair<String, String>? = when {
                        ns == TEXT && name == "h" -> {
                            val lvl = (p.getAttributeValue(TEXT, "outline-level")?.toIntOrNull() ?: 1).coerceIn(1, 6)
                            "<h$lvl>" to "</h$lvl>"
                        }
                        ns == TEXT && name == "p" -> "<p>$open" to "$close</p>"
                        ns == TEXT && name == "span" -> open to close
                        ns == TEXT && name == "list" -> "<ul>" to "</ul>"
                        ns == TEXT && name == "list-item" -> "<li>" to "</li>"
                        ns == TEXT && name == "line-break" -> "<br/>" to ""
                        ns == TEXT && name == "tab" -> "&#160;&#160;&#160;&#160;" to ""
                        ns == TEXT && name == "s" -> {
                            val n = p.getAttributeValue(TEXT, "c")?.toIntOrNull() ?: 1
                            "&#160;".repeat(n.coerceIn(1, 50)) to ""
                        }
                        ns == TABLE && name == "table" -> "<table border=\"1\">" to "</table>"
                        ns == TABLE && name == "table-row" -> "<tr>" to "</tr>"
                        ns == TABLE && name == "table-cell" -> "<td>" to "</td>"
                        ns == DRAW && name == "image" -> {
                            // Embedded as data: URI so MuPDF needs no archive to resolve it.
                            val href = p.getAttributeValue(XLINK, "href")
                            val bytes = href?.let(image)
                            if (bytes != null) "<img src=\"data:${mimeOf(href)};base64,${java.util.Base64.getEncoder().encodeToString(bytes)}\"/>" to ""
                            else "" to ""
                        }
                        else -> null
                    }
                    out.append(tag?.first ?: "")
                    closers.addLast(tag?.second ?: "")
                }
                XmlPullParser.END_TAG -> {
                    if (p.namespace == STYLE && p.name == "style") currentStyle = null
                    if (inBody) out.append(closers.removeLastOrNull() ?: "")
                }
                XmlPullParser.TEXT -> if (inBody) out.appendEscaped(p.text)
            }
        }
        return htmlDocument(title, out.toString())
    }

    private fun mimeOf(name: String) = when (name.substringAfterLast('.').lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "svg" -> "image/svg+xml"
        "bmp" -> "image/bmp"
        else -> "image/png"
    }
}

package com.inkreader.engine

/** Every format the reader understands, with how it is opened. */
enum class BookFormat(val label: String, val extensions: List<String>) {
    // MuPDF natively
    PDF("PDF", listOf("pdf")),
    XPS("XPS", listOf("xps", "oxps")),
    EPUB("EPUB", listOf("epub")),
    FB2("FB2", listOf("fb2")),
    MOBI("MOBI", listOf("mobi", "prc", "azw", "azw3", "kf8")),
    CBZ("CBZ", listOf("cbz", "cbt")),
    TXT("TXT", listOf("txt", "text", "log")),
    HTML("HTML", listOf("html", "htm", "xhtml", "xhtm", "xml")),
    MARKDOWN("Markdown", listOf("md", "markdown")),
    SVG("SVG", listOf("svg")),
    DOCX("DOCX", listOf("docx")),
    XLSX("XLSX", listOf("xlsx")),
    PPTX("PPTX", listOf("pptx")),
    IMAGE("Изображение", listOf("png", "jpg", "jpeg", "tif", "tiff", "bmp", "gif", "webp", "jxr", "pnm", "pbm", "pgm", "ppm")),
    // Converted / handled by us
    FB2_ZIP("FB2.ZIP", listOf("fbz", "fb2.zip")),
    ODT("ODT", listOf("odt")),
    RTF("RTF", listOf("rtf")),
    CBR("CBR", listOf("cbr", "rar")),
    CB7("CB7", listOf("cb7", "7z")),
    ZIP("ZIP", listOf("zip")),
    DJVU("DjVu", listOf("djvu", "djv")),
    ;

    companion object {
        /** All supported extensions, longest first so "fb2.zip" wins over "zip". */
        private val byExt: List<Pair<String, BookFormat>> =
            entries.flatMap { f -> f.extensions.map { it to f } }.sortedByDescending { it.first.length }

        fun fromName(name: String): BookFormat? {
            val n = name.lowercase()
            return byExt.firstOrNull { (ext, _) -> n.endsWith(".$ext") }?.second
        }

        /** Detects the format from the first bytes when the name is not enough. */
        fun fromMagic(head: ByteArray): BookFormat? {
            fun starts(vararg b: Int) = head.size >= b.size && b.indices.all { head[it] == b[it].toByte() }
            val text = head.decodeToString().trimStart('﻿', ' ', '\n', '\r', '\t')
            return when {
                starts(0x25, 0x50, 0x44, 0x46) -> PDF                                  // %PDF
                starts(0x41, 0x54, 0x26, 0x54) -> DJVU                                 // AT&T
                starts(0x52, 0x61, 0x72, 0x21) -> CBR                                  // Rar!
                starts(0x37, 0x7A, 0xBC, 0xAF) -> CB7                                  // 7z
                starts(0x7B, 0x5C, 0x72, 0x74, 0x66) -> RTF                            // {\rtf
                head.size > 68 && head.copyOfRange(60, 68).decodeToString() == "BOOKMOBI" -> MOBI
                starts(0x50, 0x4B, 0x03, 0x04) -> ZIP                                  // refined by opener
                text.startsWith("<?xml") && text.contains("FictionBook") -> FB2
                text.startsWith("<svg") -> SVG
                text.startsWith("<!DOCTYPE html", true) || text.startsWith("<html", true) -> HTML
                else -> null
            }
        }
    }
}

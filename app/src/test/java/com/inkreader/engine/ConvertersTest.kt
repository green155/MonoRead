package com.inkreader.engine

import com.inkreader.engine.convert.OdtToHtml
import com.inkreader.engine.convert.RtfToHtml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConvertersTest {

    @Test fun rtfCyrillicCodepageAndFormatting() {
        // "Привет" in windows-1251 as \'hh escapes, then bold "мир".
        val rtf = "{\\rtf1\\ansi\\ansicpg1251{\\fonttbl{\\f0 Times;}}\\f0 \\'cf\\'f0\\'e8\\'e2\\'e5\\'f2, {\\b \\'ec\\'e8\\'f0}!\\par Line2\\line X}"
        val html = RtfToHtml.convert(rtf.toByteArray(Charsets.ISO_8859_1), "t")
        assertTrue(html, html.contains("<p>Привет, <b>мир</b>!</p>"))
        assertTrue(html, html.contains("<p>Line2<br/>X</p>"))
        assertTrue("font table must be skipped: $html", !html.contains("Times"))
    }

    @Test fun rtfUnicodeEscapesSkipFallback() {
        val rtf = "{\\rtf1\\uc1 \\u1046?\\u1091?k\\par}"
        val html = RtfToHtml.convert(rtf.toByteArray(), null)
        assertTrue(html, html.contains("<p>Жуk</p>"))
    }

    @Test fun rtfEscapesHtml() {
        val html = RtfToHtml.convert("{\\rtf1 a<b & c\\par}".toByteArray(), null)
        assertTrue(html, html.contains("a&lt;b &amp; c"))
    }

    @Test fun odtHeadingsParagraphsBold() {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
<office:document-content xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
 xmlns:style="urn:oasis:names:tc:opendocument:xmlns:style:1.0"
 xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0"
 xmlns:fo="urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0">
 <office:automatic-styles>
  <style:style style:name="T1" style:family="text"><style:text-properties fo:font-weight="bold"/></style:style>
 </office:automatic-styles>
 <office:body><office:text>
  <text:h text:outline-level="2">Глава</text:h>
  <text:p>Это <text:span text:style-name="T1">жирный</text:span> текст<text:s text:c="2"/>и&lt;тег&gt;</text:p>
  <text:list><text:list-item><text:p>пункт</text:p></text:list-item></text:list>
 </office:text></office:body>
</office:document-content>"""
        val html = OdtToHtml.convert(xml.byteInputStream(), "Doc")
        assertTrue(html, html.contains("<h2>Глава</h2>"))
        assertTrue(html, html.contains("<p>Это <b>жирный</b> текст&#160;&#160;и&lt;тег&gt;</p>"))
        assertTrue(html, html.contains("<ul><li><p>пункт</p></li></ul>"))
        assertTrue(html, html.contains("<title>Doc</title>"))
    }

    @Test fun formatFromName() {
        assertEquals(BookFormat.FB2_ZIP, BookFormat.fromName("Война и мир.fb2.zip"))
        assertEquals(BookFormat.FB2, BookFormat.fromName("book.FB2"))
        assertEquals(BookFormat.MOBI, BookFormat.fromName("x.azw3"))
        assertEquals(BookFormat.CBR, BookFormat.fromName("comic.cbr"))
        assertEquals(BookFormat.DJVU, BookFormat.fromName("scan.djvu"))
        assertEquals(null, BookFormat.fromName("noext"))
    }

    @Test fun formatFromMagic() {
        assertEquals(BookFormat.PDF, BookFormat.fromMagic("%PDF-1.7".toByteArray()))
        assertEquals(BookFormat.RTF, BookFormat.fromMagic("{\\rtf1".toByteArray()))
        assertEquals(BookFormat.FB2, BookFormat.fromMagic("<?xml version=\"1.0\"?><FictionBook>".toByteArray()))
        assertEquals(BookFormat.DJVU, BookFormat.fromMagic("AT&TFORM".toByteArray()))
        assertEquals(BookFormat.ZIP, BookFormat.fromMagic(byteArrayOf(0x50, 0x4B, 0x03, 0x04)))
        val mobi = ByteArray(80).also { "BOOKMOBI".toByteArray().copyInto(it, 60) }
        assertEquals(BookFormat.MOBI, BookFormat.fromMagic(mobi))
    }

    @Test fun naturalSortOfComicPages() {
        val sorted = listOf("p10.jpg", "p2.jpg", "p1.jpg", "p02b.jpg").sortedWith(ImageArchiveDocument.naturalOrder)
        assertEquals(listOf("p1.jpg", "p2.jpg", "p02b.jpg", "p10.jpg"), sorted)
    }
}

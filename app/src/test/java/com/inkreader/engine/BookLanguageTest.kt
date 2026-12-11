package com.inkreader.engine

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class BookLanguageTest {
    @Test fun fb2BodiesGetTheLanguage() {
        val src = "<FictionBook><description><title-info><lang>ru</lang></title-info></description><body><p>Текст</p></body><body name=\"notes\"></body></FictionBook>"
        val out = String(BookLanguage.fb2(src.toByteArray()))
        assertEquals(2, Regex("<body xml:lang=\"ru\" lang=\"ru\"").findAll(out).count())
        assertTrue(out.contains("Текст"))
    }

    @Test fun fb2WithoutLanguageOrAlreadyMarkedIsUnchanged() {
        val none = "<FictionBook><body><p>x</p></body></FictionBook>".toByteArray()
        assertArrayEquals(none, BookLanguage.fb2(none))
        val marked = "<FictionBook><lang>en</lang><body lang=\"en\"><p>x</p></body></FictionBook>".toByteArray()
        assertArrayEquals(marked, BookLanguage.fb2(marked))
    }

    @Test fun windows1251PassesThrough() {
        val text = "<?xml version=\"1.0\" encoding=\"windows-1251\"?><FictionBook><lang>ru</lang><body><p>Привет</p></body></FictionBook>"
        val bytes = text.toByteArray(charset("windows-1251"))
        val out = String(BookLanguage.fb2(bytes), charset("windows-1251"))
        assertTrue(out.contains("<body xml:lang=\"ru\" lang=\"ru\"><p>Привет"))
    }

    @Test fun epubChaptersGetTheLanguage() {
        val dir = Files.createTempDirectory("epub").toFile()
        val src = File(dir, "a.epub")
        ZipOutputStream(src.outputStream()).use { z ->
            fun put(n: String, t: String) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() }
            put("mimetype", "application/epub+zip")
            put("OEBPS/content.opf", "<package><metadata><dc:language>ru-RU</dc:language></metadata></package>")
            put("OEBPS/ch1.xhtml", "<html xmlns=\"http://www.w3.org/1999/xhtml\"><body>Глава</body></html>")
        }
        val out = File(dir, "b.epub")
        assertTrue(BookLanguage.epub(src, out))
        ZipFile(out).use { z ->
            assertEquals("mimetype", z.entries().nextElement().name)
            assertEquals(ZipEntry.STORED, z.getEntry("mimetype").method)
            val ch = z.getInputStream(z.getEntry("OEBPS/ch1.xhtml")).use { String(it.readBytes()) }
            assertTrue(ch, ch.startsWith("<html lang=\"ru\" xml:lang=\"ru\" xmlns="))
        }
        // Already marked: nothing to do.
        assertFalse(BookLanguage.epub(out, File(dir, "c.epub")))
        dir.deleteRecursively()
    }
}

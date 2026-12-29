package com.inkreader.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZipBooksTest {
    @Test fun booksWithoutReadmeAndCovers() = assertEquals(
        listOf("a/Том 2.epub", "a/Том 10.fb2", "b.fb2.zip"),
        ZipBooks.pickBooks(listOf("readme.txt", "a/Том 10.fb2", "cover.jpg", "a/Том 2.epub", "b.fb2.zip", "__MACOSX/a/x.epub", ".hidden.fb2", "in.zip")))

    @Test fun plainTextWhenNothingElse() = assertEquals(listOf("1.txt", "2.txt"), ZipBooks.pickBooks(listOf("2.txt", "1.txt")))
    @Test fun comicIsNotAShelf() = assertTrue(ZipBooks.pickBooks(listOf("01.jpg", "02.jpg", "info.txt")).isEmpty())
    @Test fun epubNamedZip() = assertTrue(
        ZipBooks.pickBooks(listOf("mimetype", "META-INF/container.xml", "OEBPS/1.html")).isEmpty())

    @Test fun russianNames() {
        val s = "Война и мир.fb2"
        assertEquals(s, ZipBooks.decodeName(s.toByteArray()))
        assertEquals(s, ZipBooks.decodeName(s.toByteArray(charset("IBM866"))))
    }
}

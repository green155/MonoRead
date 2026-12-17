package com.inkreader.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookSeriesTest {
    @Test fun fb2Sequence() {
        val fb2 = """<?xml version="1.0" encoding="utf-8"?><FictionBook><description><title-info>
            <book-title>Кровь эльфов</book-title><sequence name="Ведьмак" number="3"/></title-info>
            <publish-info><sequence name="Серия издательства" number="12"/></publish-info></description></FictionBook>"""
        assertEquals(BookSeries("Ведьмак", 3f), BookSeries.fromFb2(fb2))
    }

    @Test fun fb2WithoutSequence() = assertNull(BookSeries.fromFb2("<title-info><book-title>X</book-title></title-info>"))

    @Test fun calibreSeries() {
        val opf = """<metadata><meta name="calibre:series" content="Dune &amp; Co"/><meta name="calibre:series_index" content="2.0"/></metadata>"""
        assertEquals(BookSeries("Dune & Co", 2f), BookSeries.fromOpf(opf))
    }

    @Test fun epub3Collection() {
        val opf = """<metadata><meta property="belongs-to-collection" id="c01">Discworld</meta>
            <meta refines="#c01" property="collection-type">series</meta><meta refines="#c01" property="group-position">7</meta></metadata>"""
        assertEquals(BookSeries("Discworld", 7f), BookSeries.fromOpf(opf))
    }

    @Test fun cp1251Fb2() {
        val text = """<?xml version="1.0" encoding="windows-1251"?><FictionBook><title-info><sequence name="Тёмная башня" number="1"/></title-info>"""
        val s = BookSeries.read(BookFormat.FB2, text.toByteArray(charset("windows-1251")).inputStream())
        assertEquals(BookSeries("Тёмная башня", 1f), s)
    }

    @Test fun labels() {
        assertEquals("Ведьмак, №3", BookSeries.label("Ведьмак", 3f))
        assertEquals("Ведьмак", BookSeries.label("Ведьмак", 0f))
        assertEquals("X, №2.5", BookSeries.label("X", 2.5f))
    }
}

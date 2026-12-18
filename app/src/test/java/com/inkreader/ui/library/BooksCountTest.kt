package com.inkreader.ui.library

import org.junit.Assert.assertEquals
import org.junit.Test

class BooksCountTest {
    @Test fun russianPlurals() {
        assertEquals("1 книга", booksCount(1))
        assertEquals("3 книги", booksCount(3))
        assertEquals("5 книг", booksCount(5))
        assertEquals("11 книг", booksCount(11))
        assertEquals("21 книга", booksCount(21))
        assertEquals("114 книг", booksCount(114))
    }
}

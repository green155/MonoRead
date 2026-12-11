package com.inkreader.settings

import com.inkreader.display.DisplayProfile
import com.inkreader.ui.reader.ReadAloud
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetTest {
    @Test fun roundTripKeepsThemeAndCrop() {
        val t = TextSettings.default(DisplayProfile.EINK).copy(fontSizePt = 9.5f, font = "sans", darkness = 2, indent = true, hyphens = false)
        val list = Preset.decode(Preset.encode(listOf(Preset("Ночь", t))), DisplayProfile.EINK)
        assertEquals("Ночь", list.single().name)
        val current = TextSettings.default(DisplayProfile.EINK).copy(theme = PageTheme.NIGHT, crop = true)
        val applied = list.single().applyTo(current)
        assertEquals(9.5f, applied.fontSizePt)
        assertEquals("sans", applied.font)
        assertEquals(PageTheme.NIGHT, applied.theme)
        assertTrue(applied.crop)
    }

    @Test fun shelfStatus() {
        val b = RecentBook("u", "T", 0)
        assertEquals(Shelf.NONE, b.status)
        assertEquals(Shelf.WANT, b.copy(shelf = RecentBook.SHELF_WANT).status)
        assertEquals(Shelf.READING, b.copy(shelf = RecentBook.SHELF_WANT, progress = 0.2f).status)
        assertEquals(Shelf.DONE, b.copy(progress = 0.999f).status)
        assertEquals(Shelf.DONE, b.copy(shelf = RecentBook.SHELF_DONE, progress = 0.3f).status)
    }

    @Test fun speechChunks() {
        val text = "Пере-\nнос слова. Второе предложение!\n\nТретье?"
        val c = ReadAloud.chunks(text)
        assertEquals(listOf("Перенос слова. Второе предложение! Третье?"), c)
        val long = ("Предложение номер один. ").repeat(400)
        val parts = ReadAloud.chunks(long)
        assertTrue(parts.size > 1 && parts.all { it.length <= 3000 })
    }
}

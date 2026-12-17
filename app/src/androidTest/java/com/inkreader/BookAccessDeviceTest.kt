package com.inkreader

import android.content.ContentValues
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import com.inkreader.engine.BookAccess
import com.inkreader.engine.DocumentOpener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A book the app may read now but not keep (no persistable grant) is copied in and opens later. */
class BookAccessDeviceTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun readableButNotKeepableIsCopied() {
        val bytes = File("/data/local/tmp/books/02-fb2.fb2").readBytes()
        val resolver = ctx.contentResolver
        val src = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "access-test-${System.nanoTime()}.fb2")
        })!!
        try {
            resolver.openOutputStream(src)!!.use { it.write(bytes) }
            val kept = BookAccess.keep(ctx, src, emptyList())
            assertEquals("file", kept.scheme)
            assertTrue(BookAccess.isOwnCopy(ctx, kept))
            assertTrue(File(kept.path!!).readBytes().contentEquals(bytes))
            assertEquals("an equal copy is reused", kept, BookAccess.keep(ctx, src, emptyList()))
            DocumentOpener.open(ctx, kept).use { assertTrue(it.pageCount > 0) }
            File(kept.path!!).delete()
        } finally {
            resolver.delete(src, null, null)
        }
    }

    @Test fun deniedIsRecognised() {
        val e = RuntimeException("wrap", SecurityException("Permission Denial"))
        assertTrue(BookAccess.isDenied(e))
    }
}

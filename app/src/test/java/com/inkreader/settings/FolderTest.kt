package com.inkreader.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderTest {
    @Test fun plainPaths() {
        assertTrue(isInFolder("file:///storage/emulated/0/Books/a.fb2", "file:///storage/emulated/0/Books"))
        assertTrue(isInFolder("file:///storage/emulated/0/Books/sub/a.fb2", "file:///storage/emulated/0/Books"))
        assertFalse(isInFolder("file:///storage/emulated/0/Books2/a.fb2", "file:///storage/emulated/0/Books"))
    }

    @Test fun documentTrees() {
        val tree = "content://com.android.externalstorage.documents/tree/primary%3ABooks"
        assertTrue(isInFolder("$tree/document/primary%3ABooks%2Fa.fb2", tree))
        assertFalse(isInFolder("content://com.android.externalstorage.documents/tree/primary%3ABooks2/document/x", tree))
    }
}

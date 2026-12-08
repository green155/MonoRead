package com.inkreader

import android.app.Application
import com.inkreader.settings.SettingsRepository
import com.inkreader.ui.library.LibraryScanner
import com.inkreader.sync.SyncManager

class InkReaderApp : Application() {
    lateinit var settings: SettingsRepository
        private set
    lateinit var scanner: LibraryScanner
        private set
    lateinit var sync: SyncManager
        private set
    /** Fonts for reflowable books: MuPDF's own, Android's, and those the user added. */
    val fonts by lazy { com.inkreader.engine.BookFonts(java.io.File(filesDir, "fonts")) }

    override fun onCreate() {
        super.onCreate()
        settings = SettingsRepository(this)
        scanner = LibraryScanner(this, settings)
        sync = SyncManager(this, settings)
        // New files in library folders, and metadata of books added last time.
        scanner.refresh()
    }
}

package com.inkreader

import android.app.Application
import com.inkreader.settings.SettingsRepository
import com.inkreader.ui.library.LibraryScanner

class InkReaderApp : Application() {
    lateinit var settings: SettingsRepository
        private set
    lateinit var scanner: LibraryScanner
        private set

    override fun onCreate() {
        super.onCreate()
        settings = SettingsRepository(this)
        scanner = LibraryScanner(this, settings)
        // New files in library folders, and metadata of books added last time.
        scanner.refresh()
    }
}

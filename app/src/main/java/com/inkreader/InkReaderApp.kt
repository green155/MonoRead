package com.inkreader

import android.app.Application
import com.inkreader.settings.SettingsRepository

class InkReaderApp : Application() {
    lateinit var settings: SettingsRepository
        private set

    override fun onCreate() {
        super.onCreate()
        settings = SettingsRepository(this)
    }
}

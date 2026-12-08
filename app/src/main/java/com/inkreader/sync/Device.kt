package com.inkreader.sync

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings

/** This device in the sync file: a stable id and a name people recognise ("Palma"). */
object Device {
    @SuppressLint("HardwareIds")
    fun id(context: Context): String =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: Build.MODEL

    val name: String get() = Build.MODEL.ifBlank { Build.DEVICE }
}

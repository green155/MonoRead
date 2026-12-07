package com.inkreader.display

import android.os.Build

/** How the app looks and behaves: e-ink (monochrome) or regular color phone screen. */
enum class DisplayProfile { EINK, COLOR }

/** User preference. AUTO resolves via [DisplayDetector]. */
enum class DisplayMode { AUTO, EINK, COLOR }

object DisplayDetector {
    private val einkManufacturers = setOf(
        "onyx", "boox", "hisense", "bigme", "meebook", "boyue", "likebook",
        "pocketbook", "tolino", "rakuten kobo", "kobo", "mobiscribe", "fossibot",
    )

    val isOnyx: Boolean
        get() = Build.MANUFACTURER.equals("onyx", ignoreCase = true) ||
            Build.BRAND.equals("onyx", ignoreCase = true)

    fun isEinkDevice(): Boolean {
        val m = Build.MANUFACTURER.lowercase()
        val b = Build.BRAND.lowercase()
        return einkManufacturers.any { m.contains(it) || b.contains(it) }
    }

    fun resolve(mode: DisplayMode): DisplayProfile = when (mode) {
        DisplayMode.EINK -> DisplayProfile.EINK
        DisplayMode.COLOR -> DisplayProfile.COLOR
        DisplayMode.AUTO -> if (isEinkDevice()) DisplayProfile.EINK else DisplayProfile.COLOR
    }
}

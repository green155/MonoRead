package com.inkreader.display

import android.util.Log
import android.view.View

/**
 * Controls e-ink panel refresh. On color screens it is [NoOp].
 *
 * Refresh policy for reading: fast partial updates on each page turn and a
 * full (flashing) refresh every N pages to clear ghosting.
 */
interface EinkController {
    /** Normal quality update for a reading page. */
    fun pageUpdate(view: View) {}
    /** Full flashing refresh that clears ghosting. */
    fun fullRefresh(view: View) {}
    /** Fast low-quality mode (menus, scrolling); [enabled]=false returns to default. */
    fun fastMode(view: View, enabled: Boolean) {}
    /** True if this controller flashes the panel by itself (no app-level black frame needed). */
    val handlesFullRefresh: Boolean get() = false

    object NoOp : EinkController

    companion object {
        fun create(profile: DisplayProfile): EinkController = when {
            profile == DisplayProfile.COLOR -> NoOp
            DisplayDetector.isOnyx -> OnyxEinkController.tryCreate() ?: GenericEinkController
            else -> GenericEinkController
        }
    }
}

/**
 * Unknown e-ink device: no vendor API. Full refresh is emulated by the UI
 * (one black frame, then the page), see ReaderScreen.
 */
object GenericEinkController : EinkController

/**
 * Onyx Boox via the Onyx SDK (com.onyx.android.sdk:onyxsdk-device), called by
 * reflection so the app builds and runs without the SDK on other devices.
 * Add the SDK dependency (repo.boox.com) to activate it; until then [tryCreate]
 * returns null and the generic controller is used.
 */
class OnyxEinkController private constructor(
    private val epd: Class<*>,
    private val updateMode: Class<*>,
) : EinkController {

    override val handlesFullRefresh = true

    private fun mode(name: String): Any? =
        updateMode.enumConstants?.firstOrNull { (it as Enum<*>).name == name }

    private fun call(method: String, view: View, modeName: String) {
        runCatching {
            val m = epd.getMethod(method, View::class.java, updateMode)
            m.invoke(null, view, mode(modeName))
        }.onFailure { Log.w(TAG, "$method($modeName) failed", it) }
    }

    override fun pageUpdate(view: View) = call("invalidate", view, "GU")
    override fun fullRefresh(view: View) = call("invalidate", view, "GC")
    override fun fastMode(view: View, enabled: Boolean) {
        if (enabled) call("setViewDefaultUpdateMode", view, "DU")
        else runCatching {
            epd.getMethod("resetViewUpdateMode", View::class.java).invoke(null, view)
        }.onFailure { Log.w(TAG, "resetViewUpdateMode failed", it) }
    }

    companion object {
        private const val TAG = "OnyxEink"
        fun tryCreate(): OnyxEinkController? = runCatching {
            OnyxEinkController(
                Class.forName("com.onyx.android.sdk.api.device.epd.EpdController"),
                Class.forName("com.onyx.android.sdk.api.device.epd.UpdateMode"),
            )
        }.getOrNull()
    }
}

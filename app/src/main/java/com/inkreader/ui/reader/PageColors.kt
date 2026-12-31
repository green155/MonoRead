package com.inkreader.ui.reader

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import com.inkreader.display.DisplayProfile
import com.inkreader.settings.NightTone
import com.inkreader.settings.PageTheme

/**
 * Colours of a reading page. Pages are rendered black-on-white by the engines and
 * recoloured on screen with a colour matrix that maps white -> [background] and black -> [ink].
 */
data class PageColors(val background: Color, val ink: Color, val dark: Boolean, private val pictureLight: Color = Color(0xFFC8C8C8)) {
    /** null for plain day mode: no recolouring at all. */
    val filter: ColorFilter? =
        if (background == Color.White && ink == Color.Black) null
        else ColorFilter.colorMatrix(ColorMatrix(if (dark) remapGrey(background, ink) else remap(background, ink)))

    /** Pictures that keep their colours at night, a little dimmer than by day. */
    val pictureFilter: ColorFilter = ColorFilter.tint(pictureLight, BlendMode.Modulate)

    /** By brightness only: coloured text and blue links stay in the night tone instead of turning yellow. */
    private fun remapGrey(bg: Color, fg: Color): FloatArray {
        fun row(b: Float, f: Float) = floatArrayOf((b - f) * 0.299f, (b - f) * 0.587f, (b - f) * 0.114f, 0f, f * 255f)
        return row(bg.red, fg.red) + row(bg.green, fg.green) + row(bg.blue, fg.blue) + floatArrayOf(0f, 0f, 0f, 1f, 0f)
    }

    private fun remap(bg: Color, fg: Color): FloatArray {
        // out = fg + (in/255) * (bg - fg) per channel, i.e. scale (bg-fg) and offset fg*255.
        fun row(i: Int, b: Float, f: Float) = FloatArray(5).also { it[i] = b - f; it[4] = f * 255f }
        return row(0, bg.red, fg.red) + row(1, bg.green, fg.green) + row(2, bg.blue, fg.blue) +
            floatArrayOf(0f, 0f, 0f, 1f, 0f)
    }

    companion object {
        private val DAY = PageColors(Color.White, Color.Black, dark = false)
        private val SEPIA = PageColors(Color(0xFFF4ECD8), Color(0xFF3B2F20), dark = false)
        // Pure black: an OLED panel switches those pixels off. Text is not pure white, which would glare.
        private val NIGHT_COLOR = NightTone.entries.associateWith { PageColors(Color.Black, inkOf(it, DisplayProfile.COLOR), dark = true) }
        private val NIGHT_EINK = NightTone.entries.associateWith {
            PageColors(Color.Black, inkOf(it, DisplayProfile.EINK), dark = true, pictureLight = Color(0xFF909090))
        }

        /** The three night tones: colours on a phone, steps of brightness on e-ink. */
        fun inkOf(tone: NightTone, profile: DisplayProfile) = if (profile == DisplayProfile.EINK) when (tone) {
            NightTone.GREY -> Color.White
            NightTone.WARM -> Color(0xFFB4B4B4)
            NightTone.AMBER -> Color(0xFF808080)
        } else when (tone) {
            NightTone.GREY -> Color(0xFFC4C4C4)
            NightTone.WARM -> Color(0xFFD0B998)
            NightTone.AMBER -> Color(0xFFB37A3C)
        }

        /** Whether [theme] means night right now (AUTO follows the phone's dark theme and its schedule). */
        @Composable
        fun isNight(theme: PageTheme): Boolean = when (theme) {
            PageTheme.NIGHT -> true
            PageTheme.AUTO -> isSystemInDarkTheme()
            else -> false
        }

        @Composable
        fun of(theme: PageTheme, profile: DisplayProfile, tone: NightTone): PageColors {
            val night = isNight(theme)
            return when {
                night -> (if (profile == DisplayProfile.EINK) NIGHT_EINK else NIGHT_COLOR).getValue(tone)
                theme == PageTheme.SEPIA && profile == DisplayProfile.COLOR -> SEPIA
                else -> DAY
            }
        }
    }
}

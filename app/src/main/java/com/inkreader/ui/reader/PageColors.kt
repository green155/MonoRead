package com.inkreader.ui.reader

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import com.inkreader.display.DisplayProfile
import com.inkreader.settings.PageTheme

/**
 * Colours of a reading page. Pages are rendered black-on-white by the engines and
 * recoloured on screen with a colour matrix that maps white -> [background] and black -> [ink].
 */
data class PageColors(val background: Color, val ink: Color, val dark: Boolean) {
    /** null for plain day mode: no recolouring at all. */
    val filter: ColorFilter? =
        if (background == Color.White && ink == Color.Black) null
        else ColorFilter.colorMatrix(ColorMatrix(remap(background, ink)))

    private fun remap(bg: Color, fg: Color): FloatArray {
        // out = fg + (in/255) * (bg - fg) per channel, i.e. scale (bg-fg) and offset fg*255.
        fun row(i: Int, b: Float, f: Float) = FloatArray(5).also { it[i] = b - f; it[4] = f * 255f }
        return row(0, bg.red, fg.red) + row(1, bg.green, fg.green) + row(2, bg.blue, fg.blue) +
            floatArrayOf(0f, 0f, 0f, 1f, 0f)
    }

    companion object {
        private val DAY = PageColors(Color.White, Color.Black, dark = false)
        private val SEPIA = PageColors(Color(0xFFF4ECD8), Color(0xFF3B2F20), dark = false)
        private val NIGHT_COLOR = PageColors(Color(0xFF121212), Color(0xFFC8C8C8), dark = true)
        // E-ink has no greys to spare: night is a pure inversion.
        private val NIGHT_EINK = PageColors(Color.Black, Color.White, dark = true)

        @Composable
        fun of(theme: PageTheme, profile: DisplayProfile): PageColors {
            val night = when (theme) {
                PageTheme.NIGHT -> true
                PageTheme.AUTO -> isSystemInDarkTheme()
                else -> false
            }
            return when {
                night -> if (profile == DisplayProfile.EINK) NIGHT_EINK else NIGHT_COLOR
                theme == PageTheme.SEPIA && profile == DisplayProfile.COLOR -> SEPIA
                else -> DAY
            }
        }
    }
}

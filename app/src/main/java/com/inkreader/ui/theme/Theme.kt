package com.inkreader.ui.theme

import android.os.Build
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.inkreader.display.DisplayProfile
import com.inkreader.display.EinkController

val LocalDisplayProfile = staticCompositionLocalOf { DisplayProfile.COLOR }
/** The app is in its night theme on a colour screen. */
val LocalNight = staticCompositionLocalOf { false }
val LocalEink = staticCompositionLocalOf<EinkController> { EinkController.NoOp }

/** Pure black on white: no greys, no tints, no shadows. */
private val EinkColors = lightColorScheme(
    primary = Color.Black, onPrimary = Color.White,
    primaryContainer = Color.White, onPrimaryContainer = Color.Black,
    secondary = Color.Black, onSecondary = Color.White,
    secondaryContainer = Color.White, onSecondaryContainer = Color.Black,
    tertiary = Color.Black, onTertiary = Color.White,
    background = Color.White, onBackground = Color.Black,
    surface = Color.White, onSurface = Color.Black,
    surfaceVariant = Color.White, onSurfaceVariant = Color.Black,
    surfaceContainer = Color.White, surfaceContainerLow = Color.White,
    surfaceContainerHigh = Color.White, surfaceContainerHighest = Color.White,
    surfaceContainerLowest = Color.White, surfaceTint = Color.White,
    outline = Color.Black, outlineVariant = Color.Black,
    inverseSurface = Color.Black, inverseOnSurface = Color.White,
)

/** Night on a phone: everything pure black (OLED pixels off), text and controls in the page's night tone. */
private fun nightColors(ink: Color) = Color(0xFF1C1C1C).let { raised ->
    darkColorScheme(
        primary = ink, onPrimary = Color.Black,
        primaryContainer = Color(0xFF333333), onPrimaryContainer = ink,
        secondary = ink, onSecondary = Color.Black,
        secondaryContainer = Color(0xFF333333), onSecondaryContainer = ink,
        tertiary = ink, onTertiary = Color.Black,
        background = Color.Black, onBackground = ink,
        surface = Color.Black, onSurface = ink,
        surfaceVariant = raised, onSurfaceVariant = ink,
        surfaceDim = Color.Black, surfaceBright = raised,
        surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0E0E0E),
        surfaceContainer = Color(0xFF121212), surfaceContainerHigh = Color(0xFF161616),
        surfaceContainerHighest = Color(0xFF161616), surfaceTint = Color.Black,
        outline = Color(0xFF5A5A5A), outlineVariant = Color(0xFF303030),
        inverseSurface = ink, inverseOnSurface = Color.Black,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTheme(
    profile: DisplayProfile,
    eink: EinkController,
    /** The night text colour when the app is in its night theme, else null. Colour screens only. */
    nightInk: Color? = null,
    content: @Composable () -> Unit,
) {
    val colors = when (profile) {
        DisplayProfile.EINK -> EinkColors
        DisplayProfile.COLOR -> {
            val ctx = LocalContext.current
            if (nightInk != null) remember(nightInk) { nightColors(nightInk) }
            else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) dynamicLightColorScheme(ctx)
            else lightColorScheme()
        }
    }
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(
            LocalDisplayProfile provides profile,
            LocalEink provides eink,
            LocalNight provides (profile == DisplayProfile.COLOR && nightInk != null),
            // No ripples on e-ink: every animated frame is a visible panel update.
            LocalRippleConfiguration provides
                if (profile == DisplayProfile.EINK) null else LocalRippleConfiguration.current,
        ) { content() }
    }
}

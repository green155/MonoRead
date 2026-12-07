package com.inkreader.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.inkreader.display.DisplayProfile
import com.inkreader.display.EinkController

val LocalDisplayProfile = staticCompositionLocalOf { DisplayProfile.COLOR }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTheme(
    profile: DisplayProfile,
    eink: EinkController,
    content: @Composable () -> Unit,
) {
    val colors = when (profile) {
        DisplayProfile.EINK -> EinkColors
        DisplayProfile.COLOR -> {
            val dark = isSystemInDarkTheme()
            val ctx = LocalContext.current
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
            } else if (dark) darkColorScheme() else lightColorScheme()
        }
    }
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(
            LocalDisplayProfile provides profile,
            LocalEink provides eink,
            // No ripples on e-ink: every animated frame is a visible panel update.
            LocalRippleConfiguration provides
                if (profile == DisplayProfile.EINK) null else LocalRippleConfiguration.current,
        ) { content() }
    }
}

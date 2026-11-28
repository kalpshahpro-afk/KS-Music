package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

val LocalStudioLighting = staticCompositionLocalOf { DynamicAccentPalette() }
val LocalReduceEffects = staticCompositionLocalOf { false }

/**
 * Provides the Nocturnal Studio Glass theme without animating colors through
 * [staticCompositionLocalOf] (which previously forced ~40 full-tree recompositions
 * on every track change). Smooth ambient cross-fades happen in [StudioAmbientBackground]
 * via GPU [graphicsLayer] alpha instead.
 */
@Composable
fun KsMusicTheme(
    lightingPalette: DynamicAccentPalette = DynamicAccentPalette(),
    reduceEffects: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = remember(lightingPalette) {
        darkColorScheme(
            primary = lightingPalette.primaryGlow,
            onPrimary = ObsidianCanvas,
            primaryContainer = lightingPalette.secondaryGlow,
            onPrimaryContainer = LuminousWhite,
            secondary = lightingPalette.specularHighlight,
            onSecondary = ObsidianCanvas,
            secondaryContainer = ElevatedGlassSurface,
            onSecondaryContainer = LuminousWhite,
            tertiary = lightingPalette.primaryGlow,
            background = ObsidianCanvas,
            onBackground = LuminousWhite,
            surface = MidnightSlate,
            onSurface = LuminousWhite,
            surfaceVariant = ElevatedGlassSurface,
            onSurfaceVariant = SecondaryInk,
            outline = SubtleBorderTint,
            error = DangerRose,
            onError = Color.White
        )
    }

    CompositionLocalProvider(
        LocalStudioLighting provides lightingPalette,
        LocalReduceEffects provides reduceEffects
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}

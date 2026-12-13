package com.kyrope.ahr.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import com.kyrope.ahr.data.ThemeMode
import com.kyrope.ahr.data.ProgressBarStyle
import com.kyrope.ahr.data.ThinkingOrbStyle
import com.kyrope.ahr.data.ThemePalette
import com.kyrope.ahr.data.CustomColorSettings
import com.kyrope.ahr.ui.effects.core.LocalEffectDarkTheme

val LocalProgressBarStyle = staticCompositionLocalOf { ProgressBarStyle.SQUIGGLY }
val LocalThinkingOrb = staticCompositionLocalOf { ThinkingOrbStyle.RIBBON }

/** Chat density, line spacing and side margin from Appearance settings. */
val LocalChatLayout = androidx.compose.runtime.compositionLocalOf { com.kyrope.ahr.data.ChatLayoutStyle() }

/**
 * App theme: Conduit's monochrome light/dark palette, bundled Space Grotesk typography and
 * calm standard motion.
 *
 * Dynamic color, wallpaper palettes and the old glass experiment are deliberately
 * not part of the remastered shell; all controls continue to use the same semantic
 * Material roles, now backed by Conduit's neutral tokens.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HarnessTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = true,
    progressBarStyle: ProgressBarStyle = ProgressBarStyle.SQUIGGLY,
    thinkingOrb: ThinkingOrbStyle = ThinkingOrbStyle.RIBBON,
    colorPalette: ThemePalette = ThemePalette.BLUE,
    customPalette: com.kyrope.ahr.data.CustomThemePalette? = null,
    customColors: CustomColorSettings = CustomColorSettings(),
    canvasSeed: Long? = null,
    glassEnabled: Boolean = false,
    liquidGlass: Boolean = false,
    glassTransparency: Float = .5f,
    motionBlurEnabled: Boolean = false,
    motionBlurIntensity: Float = .5f,
    chatLayout: com.kyrope.ahr.data.ChatLayoutStyle = com.kyrope.ahr.data.ChatLayoutStyle(),
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.AMOLED -> true
    }
    // The visual remaster deliberately replaces wallpaper-derived and user-palette
    // colors with Conduit's neutral theme. Explicit Custom colors overrides are
    // applied afterward; the older palette settings remain persisted for restore.
    val base = if (dark) DarkColors else LightColors
    val themed = if (themeMode == ThemeMode.AMOLED) base.amoledSurfaces() else base
    val colorScheme = themed.withCustomColors(customColors)
    // Glass belongs to the former Material You shell. Conduit uses opaque grouped
    // surfaces, so the experiment is intentionally inactive in this visual language.
    val glass = HarnessGlassStyle(HarnessGlassMode.OFF, colorScheme.surface, glassTransparency)

    CompositionLocalProvider(
        LocalStatusColors provides (if (dark) StatusDark else StatusLight),
        LocalProgressBarStyle provides progressBarStyle,
        // The vendored effects read their `auto` theme from this, including the assistant's glow.
        LocalEffectDarkTheme provides dark,
        LocalThinkingOrb provides thinkingOrb,
        LocalChatLayout provides chatLayout,
        LocalMotionBlur provides MotionBlurStyle(motionBlurEnabled, motionBlurIntensity),
    ) {
        MaterialTheme(
            colorScheme = if (glass.mode == HarnessGlassMode.OFF) colorScheme else colorScheme.copy(
                background = androidx.compose.ui.graphics.Color.Transparent,
                surface = androidx.compose.ui.graphics.Color.Transparent,
            ),
            typography = HarnessTypography,
            shapes = HarnessShapes,
            motionScheme = MotionScheme.standard(),
            content = { HarnessGlassRoot(glass, content) },
        )
    }
}

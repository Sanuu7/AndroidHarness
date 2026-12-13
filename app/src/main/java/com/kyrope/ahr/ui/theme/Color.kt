package com.kyrope.ahr.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.kyrope.ahr.data.CustomColorSettings

/**
 * Conduit's monochrome palette.
 *
 * The greys are intentionally neutral: the UI uses contrast, spacing and hierarchy rather
 * than a Material You accent. These values mirror Conduit's light and dark theme registry.
 */
internal val LightColors = lightColorScheme(
    primary = Color(0xFF000000),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFECECEC),
    onPrimaryContainer = Color(0xFF000000),
    inversePrimary = Color(0xFFECECEC),
    secondary = Color(0xFFF4F4F4),
    onSecondary = Color(0xFF000000),
    secondaryContainer = Color(0xFFF4F4F4),
    onSecondaryContainer = Color(0xFF000000),
    tertiary = Color(0xFFF4F4F4),
    onTertiary = Color(0xFF000000),
    tertiaryContainer = Color(0xFFECECEC),
    onTertiaryContainer = Color(0xFF000000),
    error = Color(0xFFEF4444),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF450A0A),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF000000),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF000000),
    surfaceTint = Color.Transparent,
    surfaceVariant = Color(0xFFF4F4F4),
    onSurfaceVariant = Color(0xFF6E6E73),
    outline = Color(0xFF8E8E93),
    outlineVariant = Color(0xFFE5E5E5),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFAFAFA),
    surfaceContainer = Color(0xFFF4F4F4),
    surfaceContainerHigh = Color(0xFFEFEFEF),
    surfaceContainerHighest = Color(0xFFECECEC),
    inverseSurface = Color(0xFF000000),
    inverseOnSurface = Color(0xFFFFFFFF),
    scrim = Color(0xFF000000),
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFFECECEC),
    onPrimary = Color(0xFF000000),
    primaryContainer = Color(0xFF2B2B2F),
    onPrimaryContainer = Color(0xFFECECEC),
    inversePrimary = Color(0xFF000000),
    secondary = Color(0xFF1B1B1E),
    onSecondary = Color(0xFFECECEC),
    secondaryContainer = Color(0xFF1B1B1E),
    onSecondaryContainer = Color(0xFFECECEC),
    tertiary = Color(0xFF1B1B1E),
    onTertiary = Color(0xFFECECEC),
    tertiaryContainer = Color(0xFF2B2B2F),
    onTertiaryContainer = Color(0xFFECECEC),
    error = Color(0xFFEF4444),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFF450A0A),
    onErrorContainer = Color(0xFFFEE2E2),
    background = Color(0xFF111113),
    onBackground = Color(0xFFECECEC),
    surface = Color(0xFF111113),
    onSurface = Color(0xFFECECEC),
    surfaceTint = Color.Transparent,
    surfaceVariant = Color(0xFF1B1B1E),
    onSurfaceVariant = Color(0xFFA0A0A7),
    outline = Color(0xFF77777E),
    outlineVariant = Color(0xFF2A2A2E),
    surfaceContainerLowest = Color(0xFF0B0B0D),
    surfaceContainerLow = Color(0xFF151517),
    surfaceContainer = Color(0xFF19191C),
    surfaceContainerHigh = Color(0xFF202024),
    surfaceContainerHighest = Color(0xFF29292E),
    inverseSurface = Color(0xFFECECEC),
    inverseOnSurface = Color(0xFF000000),
    scrim = Color(0xFF000000),
)

/** AMOLED keeps the dark scheme's neutral surfaces while removing the last grey lift. */
internal fun ColorScheme.amoledSurfaces(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceVariant = Color(0xFF101010),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF050505),
    surfaceContainer = Color(0xFF0A0A0A),
    surfaceContainerHigh = Color(0xFF121212),
    surfaceContainerHighest = Color(0xFF1A1A1A),
    outlineVariant = Color(0xFF1E1E1E),
)

/**
 * Applies the user's exact colors while deriving readable container and muted-text roles.
 * A missing override keeps the selected theme's corresponding role.
 */
internal fun ColorScheme.withCustomColors(custom: CustomColorSettings): ColorScheme {
    if (!custom.enabled) return this
    val accent = custom.accent?.let(::Color) ?: primary
    val customBackground = custom.background?.let(::Color) ?: background
    val customSurface = custom.surface?.let(::Color) ?: customBackground
    val customText = custom.text?.let(::Color) ?: onSurface
    val accentForeground = readableForeground(accent)
    val mutedText = blend(customText, customBackground, .48f)
    val accentContainer = blend(customSurface, accent, .18f)
    val secondaryContainer = blend(customSurface, accent, .10f)
    val tertiaryContainer = blend(customSurface, accent, .22f)
    return copy(
        primary = accent,
        onPrimary = accentForeground,
        primaryContainer = accentContainer,
        onPrimaryContainer = readableForeground(accentContainer),
        inversePrimary = blend(accent, customBackground, .55f),
        secondary = accent,
        onSecondary = accentForeground,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = readableForeground(secondaryContainer),
        tertiary = accent,
        onTertiary = accentForeground,
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = readableForeground(tertiaryContainer),
        background = customBackground,
        onBackground = customText,
        surface = customSurface,
        onSurface = customText,
        surfaceVariant = blend(customSurface, customText, .08f),
        onSurfaceVariant = mutedText,
        outline = blend(customText, customBackground, .55f),
        outlineVariant = blend(customText, customBackground, .20f),
        surfaceContainerLowest = blend(customBackground, customText, .03f),
        surfaceContainerLow = blend(customSurface, customBackground, .45f),
        surfaceContainer = blend(customSurface, customText, .045f),
        surfaceContainerHigh = blend(customSurface, customText, .10f),
        surfaceContainerHighest = blend(customSurface, customText, .18f),
        inverseSurface = customText,
        inverseOnSurface = customBackground,
        scrim = Color.Black,
    )
}

private fun readableForeground(color: Color): Color =
    if (color.luminance() >= .18f) Color(0xFF111111) else Color(0xFFFFFFFF)

private fun blend(from: Color, to: Color, amount: Float): Color {
    val fraction = amount.coerceIn(0f, 1f)
    return Color(
        red = from.red + (to.red - from.red) * fraction,
        green = from.green + (to.green - from.green) * fraction,
        blue = from.blue + (to.blue - from.blue) * fraction,
        alpha = 1f,
    )
}

/** Semantic status colors shared by the light and dark Conduit themes. */
class StatusColors(val success: Color, val warning: Color)

internal val StatusLight = StatusColors(
    success = Color(0xFF10A37F),
    warning = Color(0xFFF59E0B),
)

internal val StatusDark = StatusColors(
    success = Color(0xFF10A37F),
    warning = Color(0xFFF59E0B),
)

val LocalStatusColors = staticCompositionLocalOf { StatusLight }

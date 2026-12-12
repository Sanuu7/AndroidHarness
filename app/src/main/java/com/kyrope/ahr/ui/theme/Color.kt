package com.kyrope.ahr.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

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
    primaryContainer = Color(0xFF232323),
    onPrimaryContainer = Color(0xFFECECEC),
    inversePrimary = Color(0xFF000000),
    secondary = Color(0xFF1A1A1A),
    onSecondary = Color(0xFFECECEC),
    secondaryContainer = Color(0xFF1A1A1A),
    onSecondaryContainer = Color(0xFFECECEC),
    tertiary = Color(0xFF1A1A1A),
    onTertiary = Color(0xFFECECEC),
    tertiaryContainer = Color(0xFF232323),
    onTertiaryContainer = Color(0xFFECECEC),
    error = Color(0xFFEF4444),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFF450A0A),
    onErrorContainer = Color(0xFFFEE2E2),
    background = Color(0xFF000000),
    onBackground = Color(0xFFECECEC),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFECECEC),
    surfaceTint = Color.Transparent,
    surfaceVariant = Color(0xFF1A1A1A),
    onSurfaceVariant = Color(0xFF98989F),
    outline = Color(0xFF6E6E73),
    outlineVariant = Color(0xFF1E1E1E),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF0D0D0D),
    surfaceContainer = Color(0xFF141414),
    surfaceContainerHigh = Color(0xFF1A1A1A),
    surfaceContainerHighest = Color(0xFF232323),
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

package com.kyrope.ahr.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.kyrope.ahr.R

/**
 * Space Grotesk, bundled locally so the app looks the same on every device. The static
 * cuts cover the weights the Material scale asks for, including the emphasized roles.
 */
val HarnessSans = FontFamily(
    Font(R.font.space_grotesk_light, FontWeight.Light),
    Font(R.font.space_grotesk_regular, FontWeight.Normal),
    Font(R.font.space_grotesk_medium, FontWeight.Medium),
    Font(R.font.space_grotesk_semibold, FontWeight.SemiBold),
    Font(R.font.space_grotesk_bold, FontWeight.Bold),
)

/** Noto Sans Mono remains the dedicated face for code, paths, diffs and numbers. */
val HarnessMono = FontFamily(Font(R.font.noto_sans_mono_variable))

internal val HarnessTypography: Typography = run {
    val base = Typography()
    fun t(
        source: TextStyle,
        weight: FontWeight? = null,
        size: androidx.compose.ui.unit.TextUnit? = null,
        lineHeight: androidx.compose.ui.unit.TextUnit? = null,
    ) = TextStyle(
        fontFamily = HarnessSans,
        fontWeight = weight ?: source.fontWeight,
        fontSize = size ?: source.fontSize,
        lineHeight = lineHeight ?: source.lineHeight,
        letterSpacing = 0.sp,
    )

    Typography(
        displayLarge = t(base.displayLarge, FontWeight.Normal, 57.sp, 64.sp),
        displayMedium = t(base.displayMedium, FontWeight.Normal, 45.sp, 52.sp),
        displaySmall = t(base.displaySmall, FontWeight.Normal, 36.sp, 44.sp),
        headlineLarge = t(base.headlineLarge, FontWeight.Normal, 32.sp, 40.sp),
        headlineMedium = t(base.headlineMedium, FontWeight.Normal, 28.sp, 36.sp),
        headlineSmall = t(base.headlineSmall, FontWeight.Normal, 24.sp, 32.sp),
        titleLarge = t(base.titleLarge, FontWeight.Normal, 22.sp, 28.sp),
        titleMedium = t(base.titleMedium, FontWeight.Medium, 16.sp, 24.sp),
        titleSmall = t(base.titleSmall, FontWeight.Medium, 14.sp, 20.sp),
        bodyLarge = t(base.bodyLarge, FontWeight.Normal, 16.sp, 24.sp),
        bodyMedium = t(base.bodyMedium, FontWeight.Normal, 14.sp, 20.sp),
        bodySmall = t(base.bodySmall, FontWeight.Normal, 13.sp, 18.sp),
        labelLarge = t(base.labelLarge, FontWeight.Medium, 14.sp, 20.sp),
        labelMedium = t(base.labelMedium, FontWeight.Medium, 13.sp, 18.sp),
        labelSmall = t(base.labelSmall, FontWeight.Medium, 12.sp, 16.sp),
        displaySmallEmphasized = t(base.displaySmallEmphasized, FontWeight.Medium, 36.sp, 44.sp),
        headlineLargeEmphasized = t(base.headlineLargeEmphasized, FontWeight.Medium, 32.sp, 40.sp),
        headlineMediumEmphasized = t(base.headlineMediumEmphasized, FontWeight.Medium, 28.sp, 36.sp),
        headlineSmallEmphasized = t(base.headlineSmallEmphasized, FontWeight.Medium, 24.sp, 32.sp),
        titleLargeEmphasized = t(base.titleLargeEmphasized, FontWeight.Medium, 22.sp, 28.sp),
        titleMediumEmphasized = t(base.titleMediumEmphasized, FontWeight.Medium, 16.sp, 24.sp),
        titleSmallEmphasized = t(base.titleSmallEmphasized, FontWeight.Medium, 14.sp, 20.sp),
        bodyLargeEmphasized = t(base.bodyLargeEmphasized, FontWeight.Medium, 16.sp, 24.sp),
        bodyMediumEmphasized = t(base.bodyMediumEmphasized, FontWeight.Medium, 14.sp, 20.sp),
        bodySmallEmphasized = t(base.bodySmallEmphasized, FontWeight.Medium, 13.sp, 18.sp),
        labelLargeEmphasized = t(base.labelLargeEmphasized, FontWeight.SemiBold, 14.sp, 20.sp),
        labelMediumEmphasized = t(base.labelMediumEmphasized, FontWeight.SemiBold, 13.sp, 18.sp),
        labelSmallEmphasized = t(base.labelSmallEmphasized, FontWeight.SemiBold, 12.sp, 16.sp),
    )
}

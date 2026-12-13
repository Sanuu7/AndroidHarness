package com.kyrope.ahr.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.kyrope.ahr.data.AppSettings
import com.kyrope.ahr.data.CustomColorSettings
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CustomColorsTest {
    @Test fun `normal dark uses a charcoal background while AMOLED stays black`() {
        assertNotEquals(Color.Black, DarkColors.background)
        assertNotEquals(Color.Black, DarkColors.surface)
        assertEquals(Color.Black, DarkColors.amoledSurfaces().background)
        assertEquals(Color.Black, DarkColors.amoledSurfaces().surface)
    }

    @Test fun `custom colors override the theme and keep readable foregrounds`() {
        val custom = CustomColorSettings(
            enabled = true,
            accent = 0xFF6750A4,
            background = 0xFF101014,
            surface = 0xFF19191E,
            text = 0xFFF5F5F7,
        )
        val scheme = DarkColors.withCustomColors(custom)
        assertEquals(Color(0xFF6750A4), scheme.primary)
        assertEquals(Color(0xFF101014), scheme.background)
        assertEquals(Color(0xFF19191E), scheme.surface)
        assertEquals(Color(0xFFF5F5F7), scheme.onSurface)

        listOf(
            scheme.onPrimary to scheme.primary,
            scheme.onSurface to scheme.surface,
            scheme.onSurfaceVariant to scheme.background,
        ).forEach { (foreground, background) ->
            val light = maxOf(foreground.luminance(), background.luminance())
            val dark = minOf(foreground.luminance(), background.luminance())
            assertTrue((light + .05f) / (dark + .05f) >= 4.49f)
        }
    }

    @Test fun `custom colors round trip in settings and old settings keep them disabled`() {
        val old = Json.decodeFromString<AppSettings>("{}")
        assertEquals(CustomColorSettings(), old.customColors)
        val custom = CustomColorSettings(enabled = true, accent = 0xFF17A2B8, background = 0xFF101014)
        val saved = old.copy(customColors = custom)
        assertEquals(saved, Json.decodeFromString<AppSettings>(Json.encodeToString(saved)))
    }
}

package com.kyrope.ahr.ui.chat

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** The colour names a reply may use, and the colours they map to. */
class MarkdownColorsTest {
    @Test fun everyNamedToneHasAColour() {
        for (name in listOf("red", "green", "yellow", "amber", "orange", "blue",
            "purple", "violet", "pink", "teal", "cyan", "gray", "grey", "white", "black")) {
            assertNotNull("$name should have a colour", MarkdownColors.color(name))
        }
    }

    @Test fun aHexValueIsAccepted() {
        assertEquals(Color(0xFFFF8800.toInt()), MarkdownColors.color("#ff8800"))
        assertEquals(Color(0xFFFF8800.toInt()), MarkdownColors.color("#FF8800"))
        assertNull(MarkdownColors.color("#ff88"))
        assertNull(MarkdownColors.color("chartreuse"))
    }

    @Test fun aColourRunIsFoundAtItsStart() {
        val text = "plain {{red:stop}} more"
        val span = MarkdownColors.spanAt(text, 6)
        assertNotNull(span)
        assertEquals(12, span!!.contentStart)
        assertEquals(16, span.contentEnd)
        assertEquals(Color(0xFFE5484D.toInt()), span.color)
    }

    @Test fun anUnknownColourIsNotARun() {
        assertNull(MarkdownColors.spanAt("{{chartreuse:x}}", 0))
        assertNull(MarkdownColors.spanAt("{{red}}", 0))
        assertNull(MarkdownColors.spanAt("plain text", 0))
    }
}

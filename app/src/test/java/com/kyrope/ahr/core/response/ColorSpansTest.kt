package com.kyrope.ahr.core.response

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Coloured runs: `{{red:important}}`. */
class ColorSpansTest {
    @Test fun aColourRunIsFoundAtItsStart() {
        val span = ColorSpans.parse("plain {{red:stop}} more", 6)
        assertEquals("red", span?.name)
        assertEquals(12, span?.contentStart)
        assertEquals(16, span?.contentEnd)
        assertEquals("stop", "plain {{red:stop}} more".substring(span!!.contentStart, span.contentEnd))
    }

    @Test fun onlyKnownColoursAndHexValuesCount() {
        assertNull(ColorSpans.parse("{{chartreuse:no}}", 0))
        assertNull(ColorSpans.parse("{{red}}", 0))
        assertNull(ColorSpans.parse("{{:empty}}", 0))
        assertTrue(ColorSpans.isColor("red"))
        assertTrue(ColorSpans.isColor("#ff8800"))
        assertTrue(ColorSpans.isColor("#ff8800cc"))
        assertFalse(ColorSpans.isColor("#ff88"))
        assertFalse(ColorSpans.isColor("nonsense"))
    }

    @Test fun markersAreStrippedForPlainText() {
        assertEquals("stop now", ColorSpans.strip("{{red:stop}} now"))
        assertEquals("plain", ColorSpans.strip("plain"))
        // An unknown colour is left alone: it may be the model's own braces.
        assertEquals("{{chartreuse:x}}", ColorSpans.strip("{{chartreuse:x}}"))
    }

    @Test fun plainTextDropsTheMarkersButKeepsTheWords() {
        assertEquals("stop now", RichResponse.plainText("{{red:stop}} now"))
        assertEquals("stop now", RichResponse.markdownText("{{red:stop}} now"))
    }
}

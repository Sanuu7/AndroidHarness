package com.kyrope.ahr.core.response

/**
 * Coloured runs of text: `{{red:important}}`.
 *
 * The colour name is one of the tones below or a hex value such as `#ff8800`.
 * A coloured run may hold any other inline markup. The app renders the run in
 * that colour; plain-text views drop the markers and keep the words.
 */
object ColorSpans {
    /** The colour names a reply may use. */
    val NAMES = setOf(
        "red", "green", "yellow", "amber", "orange", "blue", "purple", "violet",
        "pink", "teal", "cyan", "gray", "grey", "white", "black",
    )

    /** One coloured run inside a text. */
    data class Span(val name: String, val contentStart: Int, val contentEnd: Int)

    /** The coloured run that starts at [start], or null when there is none. */
    fun parse(text: String, start: Int): Span? {
        if (!text.startsWith("{{", start)) return null
        val close = text.indexOf("}}", start + 2)
        if (close < 0) return null
        val body = text.substring(start + 2, close)
        val colon = body.indexOf(':')
        if (colon <= 0) return null
        val name = body.substring(0, colon).trim()
        if (!isColor(name)) return null
        return Span(name, start + 2 + colon + 1, close)
    }

    /** Whether a colour name or hex value is one the app understands. */
    fun isColor(name: String): Boolean {
        val key = name.trim().lowercase()
        if (key in NAMES) return true
        if (!key.startsWith("#")) return false
        val hex = key.removePrefix("#")
        return (hex.length == 6 || hex.length == 8) && hex.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
    }

    /** The text without the colour markers, for plain-text views and titles. */
    fun strip(text: String): String {
        if (!text.contains("{{")) return text
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val span = parse(text, i)
            if (span != null) {
                out.append(text, span.contentStart, span.contentEnd)
                i = span.contentEnd + 2
            } else {
                out.append(text[i]); i++
            }
        }
        return out.toString()
    }
}

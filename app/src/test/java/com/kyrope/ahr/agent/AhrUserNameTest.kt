package com.kyrope.ahr.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The hidden system prompt may tell the assistant what to call the user. */
class AhrUserNameTest {
    @Test fun aNameBecomesALineInThePrompt() {
        val line = AhrAppPrompt.userLine("Sam")
        assertTrue(line.contains("Sam"))
        assertTrue(line.contains("name"))
    }

    @Test fun noNameMeansNoLine() {
        assertEquals("", AhrAppPrompt.userLine(""))
        assertEquals("", AhrAppPrompt.userLine("   "))
    }

    @Test fun theNameIsKeptShortAndTidy() {
        val line = AhrAppPrompt.userLine("  Sam   Rivera  ")
        assertTrue(line.contains("Sam Rivera"))
        assertTrue(AhrAppPrompt.userLine("x".repeat(200)).length < 200)
    }
}

package com.androidharness.app

import com.androidharness.app.agent.PromptImprover
import com.androidharness.app.data.PromptImproveStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptImproverTest {
    @Test
    fun plainTextIsUnchanged() {
        assertEquals("Fix the login crash on Android 16.",
            PromptImprover.clean("  Fix the login crash on Android 16.  "))
    }

    @Test
    fun codeFenceIsRemoved() {
        assertEquals("Summarize README.md in three bullet points.",
            PromptImprover.clean("```text\nSummarize README.md in three bullet points.\n```"))
    }

    @Test
    fun wrappingQuotesAreRemoved() {
        assertEquals("Rewrite the settings screen copy.",
            PromptImprover.clean("\"Rewrite the settings screen copy.\""))
    }

    @Test
    fun innerQuotesAndCodeStayIntact() {
        val prompt = "Run `./gradlew test` and tell me why \"MainActivity\" fails."
        assertEquals(prompt, PromptImprover.clean(prompt))
    }

    @Test
    fun backticksInsideOneLineSurvive() {
        assertEquals("Use `adb shell dumpsys battery`.", PromptImprover.clean("Use `adb shell dumpsys battery`."))
    }

    @Test
    fun echoedLabelsAreRemoved() {
        assertEquals("Fix the crash.", PromptImprover.clean("Rewrite: Fix the crash."))
        assertEquals("修复设置页的崩溃。", PromptImprover.clean("改写：修复设置页的崩溃。"))
    }

    @Test
    fun customInstructionsAppendToTheBuiltInPrompt() {
        val prompt = PromptImprover.systemPrompt(PromptImproveStyle.BALANCED, "Use British English.")
        assertTrue(prompt.startsWith(PromptImprover.PROMPT))
        assertTrue(prompt.contains("Use British English."))
        assertTrue(prompt.contains("hard rules above still win"))
    }

    @Test
    fun replacingKeepsOnlyTheCustomPrompt() {
        val prompt = PromptImprover.systemPrompt(PromptImproveStyle.STRUCTURED, "Only this.", replaceInstructions = true)
        assertEquals("Only this.", prompt)
    }

    @Test
    fun blankCustomFallsBackToTheBuiltInPrompt() {
        val prompt = PromptImprover.systemPrompt(PromptImproveStyle.SHORTER, "   ", replaceInstructions = true)
        assertTrue(prompt.contains(PromptImprover.styleRule(PromptImproveStyle.SHORTER)))
    }

    @Test
    fun eachStyleAddsItsOwnRule() {
        val balanced = PromptImprover.styleRule(PromptImproveStyle.BALANCED)
        val shorter = PromptImprover.styleRule(PromptImproveStyle.SHORTER)
        val structured = PromptImprover.styleRule(PromptImproveStyle.STRUCTURED)
        assertTrue(balanced.contains("length"))
        assertTrue(shorter.contains("shorter") && shorter.contains("requirement"))
        assertTrue(structured.contains("list"))
        assertEquals(3, setOf(balanced, shorter, structured).size)
    }
}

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

    @Test
    fun aLabelThePersonWroteIsKept() {
        assertEquals("Prompt: write a haiku about rain.",
            PromptImprover.clean("Prompt: write a haiku about rain.", draft = "prompt: write haiku about rain pls"))
    }

    @Test
    fun anEchoedLabelIsStillRemoved() {
        assertEquals("Fix the login crash.",
            PromptImprover.clean("Improved prompt: Fix the login crash.", draft = "pls fix login crash"))
    }

    @Test
    fun aLongDraftGetsRoomForAFullRewrite() = kotlinx.coroutines.runBlocking {
        var asked = 0
        val provider = object : com.androidharness.app.llm.LlmProvider {
            override fun streamChat(config: com.androidharness.app.llm.ProviderConfig, apiKey: String, systemPrompt: String,
                messages: List<com.androidharness.app.core.ChatMessage>, tools: List<com.androidharness.app.llm.ToolSchema>,
                options: com.androidharness.app.llm.RequestOptions) = kotlinx.coroutines.flow.flow {
                asked = options.maxOutputTokens
                emit(com.androidharness.app.llm.StreamEvent.TextDelta("Done."))
                emit(com.androidharness.app.llm.StreamEvent.Done("stop"))
            }
        }
        val config = com.androidharness.app.llm.ProviderConfig("fixture", "Fixture",
            com.androidharness.app.llm.ProviderType.OPENAI_COMPAT, "https://example.invalid", "fixture")
        PromptImprover.improve(provider, config, "key", "x".repeat(PromptImprover.MAX_INPUT_CHARS))
        // 6,000 characters of Hindi or Chinese can take well over 1,500 tokens to say again.
        assertTrue("reply limit was $asked", asked >= 4_000)
    }
}

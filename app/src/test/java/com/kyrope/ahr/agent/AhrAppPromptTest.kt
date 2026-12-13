package com.kyrope.ahr.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shared app context must present AHR as a general-purpose assistant, not a coding agent. */
class AhrAppPromptTest {
    @Test fun appContextDescribesTheAppWithoutACodingAgentIdentity() {
        val prompt = AhrAppPrompt.BASE
        assertTrue(prompt.contains("AHR"))
        assertTrue(prompt.contains("general-purpose"))
        assertTrue(prompt.contains("When asked what app this is"))
        assertFalse(prompt.contains("autonomous coding agent"))
        assertFalse(prompt.contains("You are AndroidHarness"))
    }

    @Test fun appContextNamesTheCapabilitiesModelsActuallyHave() {
        val prompt = AhrAppPrompt.BASE
        assertTrue(prompt.contains("Chat supports ordinary Markdown"))
        assertTrue(prompt.contains("knowledge"))
        assertTrue(prompt.contains("Use only the tools that are actually present"))
    }
}

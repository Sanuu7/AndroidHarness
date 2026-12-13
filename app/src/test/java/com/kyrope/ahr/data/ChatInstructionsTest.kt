package com.kyrope.ahr.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The global Chat instructions ship with the app and can be replaced. */
class ChatInstructionsTest {
    @Test fun theShippedInstructionsSetTheVoiceAndTheFormatting() {
        val text = ChatInstructions.DEFAULT
        assertTrue(text.contains("warm tone"))
        assertTrue(text.contains("Formatting"))
        assertTrue(text.contains("color parts of text"))
        assertTrue(text.contains("Never use emojis"))
        assertTrue(text.length in 4_000..8_000)
    }

    @Test fun theDefaultFitsTheInstructionLimit() {
        assertTrue(ChatInstructions.DEFAULT.length <= ConversationConfig.MAX_INSTRUCTIONS_CHARS)
    }

    @Test fun aFreshInstallStartsWithTheShippedInstructions() {
        assertEquals(ChatInstructions.DEFAULT, AppSettings().chatInstructions)
    }
}

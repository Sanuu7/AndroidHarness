package com.kyrope.ahr.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A chat's own space only exposes its uploads and the context buffer. */
class ChatFilesTest {
    @Test fun uploadsAndTheContextBufferAreReadable() {
        assertTrue(ChatFiles.isReadable("uploads/report.pdf"))
        assertTrue(ChatFiles.isReadable("uploads/nested/name.txt"))
        assertTrue(ChatFiles.isReadable("context.md"))
        assertTrue(ChatFiles.isReadable("./context.md"))
    }

    @Test fun otherPathsAndTraversalAreRefused() {
        assertFalse(ChatFiles.isReadable(""))
        assertFalse(ChatFiles.isReadable("uploads"))
        assertFalse(ChatFiles.isReadable("uploads/"))
        assertFalse(ChatFiles.isReadable("notes.md"))
        assertFalse(ChatFiles.isReadable("../secret.txt"))
        assertFalse(ChatFiles.isReadable("uploads/../secret.txt"))
        assertFalse(ChatFiles.isReadable(".harness/context-state.json"))
    }

    @Test fun uploadNamesKeepTheExtensionAndStayUnique() {
        val name = ChatFiles.uniqueName("my report (final).pdf", "abcdef123456")
        assertTrue(name.endsWith("my report (final).pdf"))
        assertTrue(name.contains("abcdef12"))
        assertFalse(name == ChatFiles.uniqueName("my report (final).pdf", "9876543210"))
    }
}

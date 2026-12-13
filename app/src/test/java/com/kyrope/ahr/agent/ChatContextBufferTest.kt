package com.kyrope.ahr.agent

import com.kyrope.ahr.core.ChatMessage
import com.kyrope.ahr.core.Role
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rolling buffer keeps the live conversation inside 80% of the model's window. */
class ChatContextBufferTest {
    private fun user(id: String, text: String) = ChatMessage(role = Role.USER, text = text, id = id)

    @Test fun liveWindowIsFourFifthsOfTheContextWindow() {
        assertEquals(800, ChatContextBuffer.liveLimit(1_000))
        assertEquals(200_000, ChatContextBuffer.liveLimit(250_000))
        assertEquals(1, ChatContextBuffer.liveLimit(0))
    }

    @Test fun theNewestUserMessageAndEverythingAfterItStayLive() {
        val messages = listOf(user("a", "one"), user("b", "two"), user("c", "three"))
        assertEquals(2, ChatContextBuffer.keepFrom(messages))
        assertEquals(1, ChatContextBuffer.keepFrom(listOf(ChatMessage(role = Role.ASSISTANT, text = "hi"))))
    }

    @Test fun onlyConversationMessagesMoveToTheBuffer() {
        assertTrue(ChatContextBuffer.movable(user("a", "hi")))
        assertTrue(ChatContextBuffer.movable(ChatMessage(role = Role.ASSISTANT, text = "hello")))
        assertFalse(ChatContextBuffer.movable(ChatMessage(role = Role.SYSTEM, text = "notice")))
        assertFalse(ChatContextBuffer.movable(ChatMessage(role = Role.TOOL, text = "output")))
        assertFalse(ChatContextBuffer.movable(ChatMessage(role = Role.ASSISTANT, text = "call", toolCalls = listOf(
            com.kyrope.ahr.core.ToolCallData("id", "tool", "{}")))))
    }

    @Test fun aBufferEntryKeepsTheSpeakerAndTheText() {
        val entry = ChatContextBuffer.entry(user("a", "What is in the uploads folder?"))
        assertTrue(entry.contains("User"))
        assertTrue(entry.contains("What is in the uploads folder?"))
    }

    @Test fun thePromptNoteNamesTheFileAndTheNumberOfMovedMessages() {
        val note = ChatContextBuffer.note(12)
        assertTrue(note.contains("12 earlier messages"))
        assertTrue(note.contains("context.md"))
        assertTrue(note.contains("read_chat_file"))
        assertTrue(ChatContextBuffer.note(1).contains("1 earlier message"))
    }

    @Test fun trimmingDropsTheOldestMessagesAndNeverRewritesWhatAlreadyMoved() {
        val history = listOf(user("a", "one"), user("b", "two"), user("c", "three"), user("d", "four"))
        val used = ChatContextBuffer.tokens(history) + 100
        // "a" and "b" already sit in context.md; they leave the window without moving again.
        val trim = ChatContextBuffer.trim(history, setOf("a", "b", "c", "d"), setOf("a", "b"), 40, used)
        assertEquals(listOf("a", "b", "c"), trim.dropped.map { it.id })
        assertEquals(listOf("c"), trim.moved.map { it.id })
    }

    @Test fun theCurrentTurnNeverLeavesTheLiveWindow() {
        val history = listOf(user("a", "one"), user("b", "two"))
        val trim = ChatContextBuffer.trim(history, setOf("a", "b"), emptySet(), 1, 10_000)
        assertEquals(listOf("a"), trim.dropped.map { it.id })
        assertEquals(listOf("a"), trim.moved.map { it.id })
    }

    @Test fun messagesThatAreNotPartOfTheHistoryStayLive() {
        val working = listOf(ChatMessage(role = Role.SYSTEM, text = "summary", id = "s"), user("a", "one"), user("b", "two"))
        val trim = ChatContextBuffer.trim(working, setOf("a", "b"), emptySet(), 1, 10_000)
        assertEquals(listOf("a"), trim.dropped.map { it.id })
    }

    @Test fun aToolCallAndItsResultLeaveTheWindowTogether() {
        val call = ChatMessage(role = Role.ASSISTANT, toolCalls = listOf(
            com.kyrope.ahr.core.ToolCallData("call-1", "web_search", "{}")), id = "a")
        val result = ChatMessage(role = Role.TOOL, text = "results", toolCallId = "call-1", id = "b")
        val working = listOf(call, result, user("c", "one"), user("d", "two"))
        val ids = setOf("a", "b", "c", "d")
        val trim = ChatContextBuffer.trim(working, ids, emptySet(), 1, 10_000)
        // The call cannot leave without its result, so both go; the older user
        // message goes with them and only the newest turn stays.
        assertEquals(listOf("a", "b", "c"), trim.dropped.map { it.id })
        // The tool traffic itself is not copied into context.md.
        assertTrue(trim.moved.none { it.role == Role.TOOL })
    }

    @Test fun aToolCallWithoutItsResultStaysInTheWindow() {
        val call = ChatMessage(role = Role.ASSISTANT, toolCalls = listOf(
            com.kyrope.ahr.core.ToolCallData("call-1", "web_search", "{}")), id = "a")
        val working = listOf(call, user("b", "one"), user("c", "two"))
        val trim = ChatContextBuffer.trim(working, setOf("a", "b", "c"), emptySet(), 1, 10_000)
        // The result has not arrived yet; dropping the call would break the request.
        assertTrue(trim.dropped.none { it.id == "a" })
        assertEquals(listOf("b"), trim.dropped.map { it.id })
    }

    @Test fun theFilesSectionExplainsUploadsAndTheContextBuffer() {
        assertTrue(ChatContextBuffer.FILES_SECTION.contains("uploads/"))
        assertTrue(ChatContextBuffer.FILES_SECTION.contains("context.md"))
    }

    @Test fun movedMessagesAreCountedOnceSoTheyAreNeverWrittenTwice() {
        val history = listOf(user("a", "one"), user("b", "two"), user("c", "three"))
        val state = ChatContextBuffer.State(flushed = 2, lastId = "b")
        assertEquals(setOf("a", "b"), ChatContextBuffer.flushedIds(state, history))
        // A history that no longer holds the last moved message cannot be mapped.
        assertEquals(emptySet<String>(), ChatContextBuffer.flushedIds(state, listOf(user("c", "three"))))
        assertEquals(setOf("a"), ChatContextBuffer.flushedIds(ChatContextBuffer.State(flushed = 1),
            listOf(user("a", "one"), user("b", "two"))))
    }
}

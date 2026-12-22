package com.androidharness.app.agent

import com.androidharness.app.core.ChatMessage
import com.androidharness.app.core.Role
import com.androidharness.app.core.ToolCallData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageDeletionTest {
    private fun user(id: String, turn: String?) = ChatMessage(role = Role.USER, text = id, id = id, turnId = turn)
    private fun answer(id: String, turn: String?, vararg calls: String, parent: String? = null) = ChatMessage(role = Role.ASSISTANT,
        text = id, id = id, turnId = turn, toolCallId = parent, toolCalls = calls.map { ToolCallData(it, "shell", "{}") })
    private fun result(id: String, turn: String?, call: String) = ChatMessage(role = Role.TOOL, text = id, id = id, turnId = turn, toolCallId = call)
    private fun deleted(messages: List<ChatMessage>, id: String) = MessageDeletion.exchange(messages, id).map { it.id }

    @Test fun takesTheWholeReplyAndNothingElse() {
        val chat = listOf(user("q1", "t1"), answer("a1", "t1"), user("q2", "t2"), answer("w2", "t2", "c2"), result("r2", "t2", "c2"),
            answer("a2", "t2"), user("q3", "t3"), answer("a3", "t3"))
        assertEquals(listOf("q2", "w2", "r2", "a2"), deleted(chat, "q2"))
        assertEquals(listOf("q3", "a3"), deleted(chat, "q3"))
    }

    @Test fun onlyUserMessagesCanBeDeleted() {
        val chat = listOf(user("q1", "t1"), answer("a1", "t1"))
        assertTrue(deleted(chat, "a1").isEmpty())
        assertTrue(deleted(chat, "missing").isEmpty())
    }

    @Test fun aMessageSentMidTaskTakesOnlyWhatFollowedIt() {
        val chat = listOf(user("q", "t"), answer("w1", "t", "c1"), result("r1", "t", "c1"), user("steer-1", "t"),
            answer("w2", "t", "c2"), result("r2", "t", "c2"), user("steer-2", "t"), answer("a", "t"))
        assertEquals(listOf("steer-1", "w2", "r2"), deleted(chat, "steer-1"))
        assertEquals(listOf("steer-2", "a"), deleted(chat, "steer-2"))
        assertEquals(chat.map { it.id }, deleted(chat, "q"))
    }

    @Test fun aResultStaysWhenItsCallStays() {
        val chat = listOf(user("q", "t"), answer("w1", "t", "c1"), user("steer-1", "t"), result("r1", "t", "c1"), answer("a", "t"))
        assertEquals(listOf("steer-1", "a"), deleted(chat, "steer-1"))
    }

    @Test fun aLateResultSavedUnderTheNextTurnGoesWithItsCall() {
        val chat = listOf(user("q1", "t1"), answer("w1", "t1", "c1"), result("late", "t2", "c1"), user("q2", "t2"), answer("a2", "t2"))
        assertEquals(listOf("q1", "w1", "late"), deleted(chat, "q1"))
        assertEquals(listOf("q2", "a2"), deleted(chat, "q2"))
    }

    @Test fun reusedCallIdsDoNotReachOtherTurns() {
        val chat = listOf(user("q1", "t1"), answer("w1", "t1", "call_0"), result("r1", "t1", "call_0"),
            user("q2", "t2"), answer("w2", "t2", "call_0"), result("r2", "t2", "call_0"))
        assertEquals(listOf("q1", "w1", "r1"), deleted(chat, "q1"))
        assertEquals(listOf("q2", "w2", "r2"), deleted(chat, "q2"))
    }

    @Test fun subagentRowsGoWithTheirParentCall() {
        val chat = listOf(user("q1", "t1"), answer("w1", "t1", "task"), answer("sub", null, "inner", parent = "task"),
            result("subResult", null, "inner"), result("r1", "t1", "task"), user("q2", "t2"))
        assertEquals(listOf("q1", "w1", "sub", "subResult", "r1"), deleted(chat, "q1"))
    }

    @Test fun messagesWithoutATurnStopAtTheNextTurnAndKeepNotices() {
        val notice = ChatMessage(role = Role.SYSTEM, text = "notice", id = "notice")
        val chat = listOf(user("note", null), answer("reply", null), notice, user("q1", "t1"), answer("a1", "t1"))
        assertEquals(listOf("note", "reply"), deleted(chat, "note"))
    }

    @Test fun undoStartsAtTheNextTurnWhenItsOwnMessagesWereDeleted() {
        val chat = listOf(user("q1", "t1"), answer("a1", "t1"), user("q3", "t3"), answer("a3", "t3"))
        assertEquals(3, MessageDeletion.undoBoundary(chat, listOf("t2", "t3")))
        assertEquals(-1, MessageDeletion.undoBoundary(chat, listOf("t2")))
    }
}

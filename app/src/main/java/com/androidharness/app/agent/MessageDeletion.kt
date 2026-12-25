package com.androidharness.app.agent

import com.androidharness.app.core.ChatMessage
import com.androidharness.app.core.Role

/** Decides which saved rows go when the user deletes one of their messages. Files are never part of it. */
object MessageDeletion {
    /**
     * The message [messageId] and the reply to it. Deleting the message that opened a turn takes the
     * whole turn; one sent while the agent worked takes only what followed it, up to the next message.
     * Tool calls and results always stay paired, since providers reject a request where one is missing.
     */
    fun exchange(messages: List<ChatMessage>, messageId: String): List<ChatMessage> {
        val index = messages.indexOfFirst { it.id == messageId && it.role == Role.USER }
        if (index < 0) return emptyList()
        val question = messages[index]
        val after = messages.drop(index + 1)
        val reply = when {
            question.turnId == null -> after.takeWhile { it.role != Role.USER && it.turnId == null }.filter { it.role != Role.SYSTEM }
            opensTurn(messages, index) -> after.filter { it.turnId == question.turnId }
            else -> after.filter { it.turnId == question.turnId }.takeWhile { it.role != Role.USER }
        }
        val removed = (listOf(question) + reply).mapNotNullTo(HashSet<String?>()) { it.id }
        fun calls(inside: Boolean) = messages.filter { (it.id in removed) == inside }.flatMapTo(HashSet()) { row -> row.toolCalls.map { it.id } }
        // A result whose call stays in the chat has to stay with it.
        val ours = calls(inside = true)
        val theirs = calls(inside = false)
        reply.filter { it.role == Role.TOOL && it.toolCallId in theirs && it.toolCallId !in ours }.forEach { removed -= it.id }
        // An interrupted call gets its result saved under the next turn, and subagent rows hang off their parent call.
        // Some providers reuse call ids between turns, so an id that a remaining message also issued is left alone.
        do {
            val gone = calls(inside = true) - calls(inside = false)
            val orphans = after.filter { it.id !in removed && it.toolCallId in gone }.mapNotNull { it.id }
        } while (removed.addAll(orphans))
        return messages.filter { it.id in removed }
    }

    /** True when the message at [index] is the one its turn started with. */
    fun opensTurn(messages: List<ChatMessage>, index: Int): Boolean {
        val turn = messages[index].turnId ?: return false
        return messages.take(index).none { it.role == Role.USER && it.turnId == turn }
    }

    /** First agent message an undo of [turnIds] removes; the first of those turns may have been deleted from the chat. */
    fun undoBoundary(messages: List<ChatMessage>, turnIds: Collection<String>): Int =
        messages.indexOfFirst { it.turnId in turnIds && it.role != Role.USER }
}

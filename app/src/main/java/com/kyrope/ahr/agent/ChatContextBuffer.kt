package com.kyrope.ahr.agent

import com.kyrope.ahr.core.ChatMessage
import com.kyrope.ahr.core.Role
import com.kyrope.ahr.core.response.RichResponse
import com.kyrope.ahr.core.response.UserMessageContent
import com.kyrope.ahr.workspace.ChatFiles
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The rolling context buffer.
 *
 * The live conversation may use 80% of the model's context window. When it
 * would grow past that, the oldest messages are moved into the chat's own
 * `context.md` and dropped from the live history. Nothing is lost: the model
 * is told in the prompt that the older messages are still in that file and can
 * read them with the chat file tool.
 */
internal object ChatContextBuffer {
    /** The live window is four fifths of the model's context window. */
    const val NUMERATOR = 4
    const val DENOMINATOR = 5

    /** The token ceiling the live conversation may use. */
    fun liveLimit(contextLimit: Int): Int =
        (contextLimit.toLong() * NUMERATOR / DENOMINATOR).coerceAtLeast(1).toInt()

    /** The rough token cost of one message, on the scale the engine estimates with. */
    fun messageTokens(message: ChatMessage): Int =
        (message.text.length + message.toolCalls.sumOf { it.argumentsJson.length }) / 4

    /** The rough token cost of a message list. */
    fun tokens(messages: List<ChatMessage>): Int = messages.sumOf { messageTokens(it) }

    /** The first message that must stay in the live window: the newest user message. */
    fun keepFrom(messages: List<ChatMessage>): Int {
        val lastUser = messages.indexOfLast { it.role == Role.USER }
        return if (lastUser < 0) messages.size else lastUser
    }

    /** What leaves the live window, and what of it is new to context.md. */
    data class Trim(val dropped: List<ChatMessage>, val moved: List<ChatMessage>)

    /**
     * One unit of the history that may leave the live window.
     *
     * A model request must never keep a tool result whose call is gone, or a
     * call whose result is gone: the provider rejects both. So a tool call and
     * its results always leave together, and a message that is still running
     * never leaves at all.
     */
    data class Unit(val messages: List<ChatMessage>, val movable: Boolean)

    /** Splits the history into the units that may leave the live window. */
    fun units(working: List<ChatMessage>, historyIds: Set<String>): List<Unit> {
        val out = mutableListOf<Unit>()
        var index = 0
        while (index < working.size) {
            val message = working[index]
            if (message.role == Role.ASSISTANT && message.toolCalls.isNotEmpty()) {
                // The call and every result it produced are one unit.
                val callIds = message.toolCalls.mapTo(mutableSetOf()) { it.id }
                val group = mutableListOf(message)
                var next = index + 1
                while (next < working.size) {
                    val candidate = working[next]
                    if (candidate.role != Role.TOOL || candidate.toolCallId !in callIds) break
                    group += candidate
                    next++
                }
                val persisted = group.all { it.id != null && it.id in historyIds }
                val hasResult = group.any { it.role == Role.TOOL }
                // A call whose result is still missing stays; a finished call may go.
                out += Unit(group, persisted && hasResult)
                index = next
            } else {
                val persisted = message.id != null && message.id in historyIds
                out += Unit(listOf(message), persisted && movable(message))
                index++
            }
        }
        return out
    }

    /**
     * The oldest messages that have to leave the live window so the request fits
     * [liveLimit]. Messages that already sit in context.md leave as well, but are
     * not written a second time.
     */
    fun trim(
        working: List<ChatMessage>,
        historyIds: Set<String>,
        flushed: Set<String>,
        liveLimit: Int,
        used: Int,
    ): Trim {
        val keep = keepFrom(working)
        var remaining = used
        val dropped = mutableListOf<ChatMessage>()
        val moved = mutableListOf<ChatMessage>()
        var position = 0
        for (unit in units(working, historyIds)) {
            if (remaining < liveLimit || position >= keep) break
            // A unit may only leave as a whole, and never past the current turn.
            val end = position + unit.messages.size
            if (end > keep) break
            if (unit.movable) {
                remaining -= tokens(unit.messages)
                dropped += unit.messages
                unit.messages.forEach { message ->
                    val id = message.id
                    if (id != null && id !in flushed && movable(message)) moved += message
                }
            }
            position = end
        }
        return Trim(dropped, moved)
    }

    /** Whether a message may move to the context buffer. Tool traffic stays in the live window. */
    fun movable(message: ChatMessage): Boolean = when (message.role) {
        Role.USER -> true
        Role.ASSISTANT -> message.toolCallId == null && message.toolCalls.isEmpty()
        else -> false
    }

    /** One context.md entry for a message, or an empty string when it carries nothing readable. */
    fun entry(message: ChatMessage): String {
        val text = when (message.role) {
            Role.USER -> UserMessageContent.visibleText(message.text)
            Role.ASSISTANT -> RichResponse.plainText(message.text)
            else -> message.text
        }.trim()
        if (text.isBlank()) return ""
        val who = if (message.role == Role.USER) "User" else "Assistant"
        val stamp = if (message.createdAt > 0)
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(message.createdAt)) else ""
        val heading = if (stamp.isBlank()) who else "$stamp · $who"
        return "## $heading\n$text"
    }

    /** The prompt section that explains the chat's own files. */
    val FILES_SECTION = """
# This chat's files
Files the user attached are kept in `uploads/` inside this chat's own private file space and stay available for the whole conversation. Read them with the read_chat_file tool; call it without a path to list what is there. Older conversation messages that no longer fit the model's context window are preserved in `context.md` in the same place.
""".trimIndent()

    /** What the buffer already holds: how many messages moved and the last one. */
    @Serializable
    data class State(val flushed: Int = 0, val lastId: String? = null)

    /**
     * The ids of the messages already in context.md. The buffer always takes a
     * prefix of the history, so the last moved message identifies it. When that
     * message is gone (a compaction or a deletion rewrote the history), the
     * mapping no longer holds and nothing counts as moved.
     */
    fun flushedIds(state: State, history: List<ChatMessage>): Set<String> {
        val last = state.lastId
        if (last != null) {
            val index = history.indexOfFirst { it.id == last }
            if (index < 0) return emptySet()
            return history.take(index + 1).mapNotNull { it.id }.toSet()
        }
        return history.take(state.flushed.coerceAtMost(history.size)).mapNotNull { it.id }.toSet()
    }

    /** The prompt note written after messages moved into the buffer. */
    fun note(moved: Int): String {
        val plural = if (moved == 1) "message" else "messages"
        return """
# Older context moved to context.md
$moved earlier $plural from this chat moved out of the live context window so the conversation fits the model's limit. They are preserved in `context.md` in this chat's own file space. If the current request depends on earlier details, read `context.md` with the read_chat_file tool before answering. Never tell the user that earlier context was lost.
""".trimIndent()
    }
}

/** The context buffer on disk: context.md plus the bookkeeping of what already moved. */
internal class ChatContextStore(private val files: ChatFiles) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun state(sessionId: String): ChatContextBuffer.State =
        files.readState(sessionId, STATE_FILE)
            ?.let { runCatching { json.decodeFromString<ChatContextBuffer.State>(it) }.getOrNull() }
            ?: ChatContextBuffer.State()

    /** Appends messages to context.md and remembers what moved. */
    suspend fun flush(sessionId: String, messages: List<ChatMessage>, state: ChatContextBuffer.State): ChatContextBuffer.State {
        val entries = messages.mapNotNull { ChatContextBuffer.entry(it) }
        if (entries.isEmpty()) return state
        files.appendContext(sessionId, "\n" + entries.joinToString("\n\n"))
        val lastId = messages.lastOrNull { it.id != null }?.id
        return state.copy(flushed = state.flushed + messages.size, lastId = lastId ?: state.lastId)
    }

    companion object {
        const val STATE_FILE = "context-state.json"
    }
}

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
        var index = 0
        while (remaining >= liveLimit && index < keep) {
            val message = working[index]
            val id = message.id
            if (id != null && id in historyIds) {
                remaining -= messageTokens(message)
                dropped += message
                if (id !in flushed && movable(message)) moved += message
            }
            index++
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

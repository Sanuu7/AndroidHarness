package com.kyrope.ahr.agent

import com.kyrope.ahr.core.ChatMessage
import com.kyrope.ahr.core.Role

/**
 * Tells the model where the full-size copy of each attached image is kept, so it can
 * read or process the file without asking the user to save it first. The note rides
 * only in the model's copy of the message; the chat bubble never shows it.
 */
object ImageWorkspaceNotes {

    fun note(name: String, path: String): String =
        "[Attached image $name saved in this chat's uploads folder at $path; read that file with the read_chat_file tool when you need the full-size copy.]"

    fun annotate(messages: List<ChatMessage>): List<ChatMessage> = messages.map { m ->
        if (m.role != Role.USER) return@map m
        val notes = m.images.mapNotNull { ref ->
            ref.workspacePath?.takeIf { it.isNotBlank() }?.let { note(ref.caption ?: ref.name, it) }
        }.filterNot { m.text.contains(it) }
        if (notes.isEmpty()) m
        else m.copy(text = if (m.text.isBlank()) notes.joinToString("\n") else m.text + "\n\n" + notes.joinToString("\n"))
    }
}

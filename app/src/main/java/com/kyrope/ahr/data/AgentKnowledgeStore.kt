package com.kyrope.ahr.data

import android.content.Context
import android.net.Uri
import com.kyrope.ahr.workspace.WorkspaceFs
import java.io.File
import java.util.UUID

/**
 * App-private storage for chat-agent knowledge sources.
 *
 * Agent profiles keep only lightweight metadata. Original bytes live here, so a
 * profile can hold any number of files of any type without inflating the
 * settings or conversation database rows. Starting an agent chat copies the
 * sources into that chat's workspace under `knowledge/`.
 */
class AgentKnowledgeStore(context: Context) {
    private val appContext: Context = context.applicationContext
    private val root: File = File(appContext.filesDir, "chat-agent-knowledge").apply { mkdirs() }

    /** Copies an arbitrary document into the store without a file-count or size policy. */
    fun import(context: Context, uri: Uri, name: String, mimeType: String?): AgentKnowledge {
        val id = UUID.randomUUID().toString()
        val target = sourceFile(id)
        val temporary = File(root, ".$id.tmp")
        var size = 0L
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                temporary.outputStream().buffered(64 * 1024).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        size += count
                    }
                }
            } ?: error("Could not read $name")
            check(temporary.renameTo(target)) { "Could not save $name" }
            return AgentKnowledge(
                id = id,
                name = name.trim().ifBlank { "knowledge-file" }.take(255),
                mimeType = mimeType?.take(255).orEmpty().ifBlank { "application/octet-stream" },
                sizeBytes = size,
                stored = true,
            )
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    /** The original bytes for a stored source, or null for a legacy inline source. */
    fun bytes(file: AgentKnowledge): ByteArray? = when {
        file.stored -> sourceFile(file.id).takeIf(File::isFile)?.readBytes()
        file.text.isNotEmpty() -> file.text.toByteArray(Charsets.UTF_8)
        else -> null
    }

    /** Removes an imported source that is no longer referenced by an agent profile. */
    fun delete(file: AgentKnowledge) {
        if (file.stored) runCatching { sourceFile(file.id).delete() }
    }

    /** Copies every source into the chat workspace's `knowledge` folder. */
    fun materialize(files: List<AgentKnowledge>, workspace: WorkspaceFs): Map<String, String> {
        val names = workspaceNames(files)
        workspace.resolve(KNOWLEDGE_DIRECTORY).mkdirs()
        if (files.isEmpty()) return emptyMap()
        files.forEach { file ->
            val target = workspace.resolve("$KNOWLEDGE_DIRECTORY/${names.getValue(file.id)}")
            when {
                file.stored -> {
                    val source = sourceFile(file.id)
                    check(source.isFile) { "The knowledge source '${file.name}' is no longer available." }
                    source.inputStream().buffered(64 * 1024).use { input -> target.writeFrom(input) }
                }
                file.text.isNotEmpty() -> target.writeText(file.text)
                else -> error("The knowledge source '${file.name}' is empty.")
            }
        }
        return names
    }

    private fun sourceFile(id: String): File {
        require(id.matches(SAFE_ID)) { "Invalid knowledge source ID." }
        return File(root, "$id.source")
    }

    companion object {
        const val KNOWLEDGE_DIRECTORY = "knowledge"
        private val SAFE_ID = Regex("[A-Za-z0-9_-]{1,100}")

        /** Stable, filesystem-safe names for a profile's knowledge list. */
        fun workspaceNames(files: List<AgentKnowledge>): Map<String, String> {
            val used = mutableMapOf<String, Int>()
            return files.associate { file ->
                val base = safeName(file.name)
                val count = used.getOrDefault(base.lowercase(), 0) + 1
                used[base.lowercase()] = count
                val name = if (count == 1) base else "${base.take(240)} ($count)"
                file.id to name
            }
        }

        fun safeName(name: String): String {
            val cleaned = name.trim().replace(Regex("[\\\\/\\u0000-\\u001f]"), "_")
                .trim('.', ' ')
            return cleaned.take(240).ifBlank { "knowledge-file" }
        }
    }
}

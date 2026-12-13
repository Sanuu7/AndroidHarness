package com.kyrope.ahr.workspace

import kotlinx.coroutines.CancellationException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The files that belong to one chat.
 *
 * They live in the chat's own private workspace, never in a workspace the user
 * linked: the uploads folder and the rolling context buffer therefore stay
 * with the chat for the whole conversation and disappear with it, while the
 * user's own folders stay untouched.
 */
class ChatFiles(
    private val workspace: WorkspaceManager,
    /** The chat's title, used only for the private workspace's display name. */
    private val titleOf: suspend (String) -> String = { "Chat workspace" },
) {
    /** One file in the chat's own space. */
    data class Upload(val path: String, val sizeBytes: Long)

    /**
     * The chat's private workspace file system, if it already exists.
     *
     * Reading never creates anything: a chat that has no files of its own
     * simply has no private space yet.
     */
    suspend fun fs(sessionId: String): WorkspaceFs? = try {
        workspace.ownedWorkspaceFor(sessionId)?.let { workspace.fsFor(it) }
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { null }

    /** The chat's private workspace file system, created when it does not exist yet. */
    suspend fun ensureFs(sessionId: String): WorkspaceFs? = try {
        workspace.ownedFsForSession(sessionId, titleOf(sessionId))
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) { null }

    /** The uploads folder of a chat, created when it does not exist yet. */
    suspend fun uploadsDir(sessionId: String): FsNode? {
        val fs = ensureFs(sessionId) ?: return null
        val dir = fs.resolve(UPLOADS)
        runCatching { dir.mkdirs() }
        return dir
    }

    /** Every uploaded file of a chat, newest name last. */
    suspend fun listUploads(sessionId: String): List<Upload> {
        val fs = fs(sessionId) ?: return emptyList()
        val dir = runCatching { fs.resolve(UPLOADS) }.getOrNull() ?: return emptyList()
        if (!dir.exists) return emptyList()
        return runCatching {
            dir.list().filter { it.isFile }.map { Upload("$UPLOADS/${it.name}", it.length) }
                .sortedBy { it.path }
        }.getOrDefault(emptyList())
    }

    /** Reads a chat file as text. Only uploads and the context buffer may be read. */
    suspend fun readText(sessionId: String, path: String): String? {
        if (!isReadable(path)) return null
        val fs = fs(sessionId) ?: return null
        val node = runCatching { fs.resolve(path) }.getOrNull() ?: return null
        if (!node.exists || !node.isFile || node.isBinary()) return null
        return runCatching { node.readText() }.getOrNull()
    }

    /** Deletes a file from the chat's own space. */
    suspend fun delete(sessionId: String, path: String) {
        val fs = fs(sessionId) ?: return
        runCatching { fs.resolve(path).delete() }
    }

    /** Appends to the rolling context buffer file. */
    suspend fun appendContext(sessionId: String, text: String) {
        val fs = ensureFs(sessionId) ?: return
        val node = runCatching { fs.resolve(CONTEXT_FILE) }.getOrNull() ?: return
        val existing = if (node.exists && node.isFile) runCatching { node.readText() }.getOrDefault("") else ""
        runCatching { node.writeText(existing + text) }
    }

    /** The rolling context buffer file, or null when the chat has none yet. */
    suspend fun contextText(sessionId: String): String? {
        val fs = fs(sessionId) ?: return null
        val node = runCatching { fs.resolve(CONTEXT_FILE) }.getOrNull() ?: return null
        if (!node.exists || !node.isFile) return null
        return runCatching { node.readText() }.getOrNull()
    }

    /** Writes a small state file in the chat's own space, used by the context buffer. */
    suspend fun writeState(sessionId: String, name: String, content: String) {
        val fs = ensureFs(sessionId) ?: return
        val node = runCatching { fs.resolve("$STATE_DIR/$name") }.getOrNull() ?: return
        runCatching {
            fs.resolve(STATE_DIR).mkdirs()
            node.writeText(content)
        }
    }

    /** Reads a small state file from the chat's own space. */
    suspend fun readState(sessionId: String, name: String): String? {
        val fs = fs(sessionId) ?: return null
        val node = runCatching { fs.resolve("$STATE_DIR/$name") }.getOrNull() ?: return null
        if (!node.exists || !node.isFile) return null
        return runCatching { node.readText() }.getOrNull()
    }

    companion object {
        /** The folder that holds every file the user attached in this chat. */
        const val UPLOADS = "uploads"
        /** The rolling buffer that holds conversation context moved out of the live window. */
        const val CONTEXT_FILE = "context.md"
        /** Small bookkeeping files of the chat's own space. */
        const val STATE_DIR = ".harness"

        /** A fresh file name inside `uploads/`, unique per attachment. */
        fun uniqueName(name: String, token: String): String {
            val safe = name.replace(Regex("[^A-Za-z0-9._\\- ()]"), "_").take(80).ifBlank { "file" }
            val stamp = SimpleDateFormat("MMdd-HHmmss", Locale.US).format(Date())
            return "$stamp-${token.take(8)}-$safe"
        }

        /** Only these paths may be read from a chat's own space. */
        fun isReadable(path: String): Boolean {
            val clean = path.trim().removePrefix("./")
            if (clean == CONTEXT_FILE) return true
            return clean.startsWith("$UPLOADS/") && clean.length > UPLOADS.length + 1 &&
                clean.split('/').none { it == ".." || it == "." || it.isBlank() }
        }
    }
}

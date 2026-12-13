package com.kyrope.ahr.tools

import com.kyrope.ahr.core.ChatMessage
import com.kyrope.ahr.core.Role
import kotlinx.serialization.json.*

class ViewChatImageTool(private val images: com.kyrope.ahr.data.ImageStore, private val history: () -> List<ChatMessage> = { emptyList() }) : Tool {
    private var sourceLookup: (() -> List<ChatImageSource>)? = null
    internal fun forInventory(lookup: () -> List<ChatImageSource>) = ViewChatImageTool(images, history).apply { sourceLookup = lookup }
    override val name = "view_chat_image"
    override val description = "Inspect a full image. Provide exactly one of image_id (preferred), image_number from the current chat image list, or a direct public image URL. The result explicitly reports success/failure and identifies the attached image. Do not describe an image if image_attached is false."
    override val parametersSchema = Schema.obj(mapOf("url" to Schema.string("A direct public image URL; omit for a chat image."),
        "image_id" to Schema.string("Stable image_id from the current chat's image list."),
        "image_number" to Schema.integer("Position in the current chat image list. Prefer image_id.")))
    override val isReadOnly = true
    override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (!ctx.imageInputAllowed) return@withContext imageInspectionFailure("images_disabled", "This model cannot receive image input.")
        val selectors = listOf("url", "image_id", "image_number").count { it in args }
        if (selectors != 1) return@withContext imageInspectionFailure("invalid_selection", "Provide exactly one of url, image_id, or image_number.")
        val sources = sourceLookup?.invoke() ?: ChatImageInventory.from(history())
        val source = if ("url" in args) {
            val raw = (args["url"] as? JsonPrimitive)?.contentOrNull
            val url = httpImageUrl(raw) ?: return@withContext imageInspectionFailure("invalid_url", "Provide a direct http(s) image URL.")
            ChatImageSource.Remote(url, "Image from $url", displayRole = "tool")
        } else {
            if (ctx.sessionId == null) return@withContext imageInspectionFailure("image_not_found", "Open a chat first.")
            ChatImageInventory.select(args, sources) ?: return@withContext imageInspectionFailure("image_not_found", "That image is not in the current chat image list.")
        }
        val number = sources.indexOfFirst { it.id == source.id }.takeIf { it >= 0 }?.plus(1)
        try {
            when (source) {
                is ChatImageSource.Stored -> {
                    val ref = images.metadata(source.ref).copy(imageId = source.id)
                    if (images.savedImageFile(ref.name) == null || images.resolve(ref) == null) return@withContext imageInspectionFailure("original_evicted_no_fallback", "Neither the original nor a usable saved copy is available. Reattach the image to inspect it.", source)
                    if (ref.width == null || ref.height == null) return@withContext imageInspectionFailure("decode_failed", "The saved image cannot be decoded.", source)
                    val originalAvailable = images.originalFile(ref.name).isFile
                    imageInspectionSuccess(ref, source, number, cached = true, degraded = !originalAvailable,
                        originalAvailable = originalAvailable, fetchSource = "saved_copy",
                        description = if (originalAvailable) "The attached full frame is available for visual inspection."
                            else "The original is unavailable; the attached full frame uses the saved reduced copy. Fine detail may be lost.")
                }
                is ChatImageSource.Remote -> {
                    val fetched = images.fetchRemote(source.url)
                    if (fetched.error != null) return@withContext imageInspectionFailure(fetched.error, "Image inspection failed. No image was attached; do not invent its visual details.", source, fetched)
                    val ref = images.saveRemote(fetched, source.id, source.label)
                        ?: return@withContext imageInspectionFailure("decode_failed", "The image could not be decoded for the model.", source, fetched)
                    imageInspectionSuccess(ref, source, number, httpStatus = fetched.httpStatus, cached = fetched.cached,
                        contentType = fetched.mimeType, sourceWidth = fetched.width, sourceHeight = fetched.height, sourceBytes = fetched.bytes?.size?.toLong())
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { imageInspectionFailure("attachment_failed", "Could not prepare the image attachment.", source) }
    }
}

/** Reads conversation input, never a workspace or a user-supplied filesystem path. */
class ReadChatTextTool(private val load: suspend (String) -> List<ChatMessage>) : Tool {
    override val name = "read_chat_text"
    override val description = "Read user-supplied text and inline text-file attachments in this chat. Omit message_id for the latest user message. No filesystem access."
    override val parametersSchema = Schema.obj(mapOf(
        "message_id" to Schema.string("Optional user message id from this chat."),
        "offset" to Schema.integer("1-based character offset, default 1."),
        "limit" to Schema.integer("Characters to read, 1..12000, default 6000."),
    ))
    override val isReadOnly = true
    override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
        val sid = ctx.sessionId ?: throw ToolFailure("Open a chat first.")
        val id = args["message_id"]?.jsonPrimitive?.content
        val message = load(sid).lastOrNull { it.role == Role.USER && (id == null || it.id == id) }
            ?: throw ToolFailure("No matching user message in this chat.")
        val offset = args["offset"]?.jsonPrimitive?.intOrNull ?: 1
        val limit = args["limit"]?.jsonPrimitive?.intOrNull ?: 6000
        if (offset < 1 || limit !in 1..12000) throw ToolFailure("Use a positive offset and a limit of 1..12000.")
        val text = message.text
        val start = (offset - 1).coerceAtMost(text.length)
        return ToolResult(true, "User-supplied text (${text.length} characters), message_id=${message.id.orEmpty()}:\n" + text.substring(start, minOf(start + limit, text.length)))
    }
}

/**
 * Reads the files that belong to one chat: the uploads the user attached and
 * the rolling context buffer. Nothing else on the device is reachable.
 */
class ChatFileTool(private val files: com.kyrope.ahr.workspace.ChatFiles) : Tool {
    override val name = "read_chat_file"
    override val description =
        "Read files that belong to this chat: `uploads/` holds the files the user attached, which stay " +
            "available for the whole conversation, and `context.md` holds older conversation messages that were " +
            "moved out of the live context window. Call without a path to list the uploads. No other file access."
    override val parametersSchema = Schema.obj(
        mapOf(
            "path" to Schema.string("A chat file path, for example `uploads/report.pdf` or `context.md`."),
            "offset" to Schema.integer("1-based character offset for text files, default 1."),
            "limit" to Schema.integer("Characters to read (1..20000, default 8000)."),
        ),
    )
    override val isReadOnly = true

    override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
        val sid = ctx.sessionId ?: throw ToolFailure("Open a chat first.")
        val path = args["path"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (path.isBlank()) {
            val uploads = files.listUploads(sid)
            if (uploads.isEmpty()) return ToolResult(true, "This chat has no uploaded files yet.")
            return ToolResult(true, "Files attached in this chat:\n" + uploads.joinToString("\n") {
                "${it.path} (${it.sizeBytes} bytes)"
            })
        }
        if (!com.kyrope.ahr.workspace.ChatFiles.isReadable(path))
            throw ToolFailure("Only `uploads/...` files and `context.md` can be read from a chat.")
        val fs = files.fs(sid) ?: return ToolResult(true, "This chat has no private file space yet.")
        val node = runCatching { fs.resolve(path) }.getOrNull()
            ?: throw ToolFailure("That path is not inside this chat: $path")
        if (!node.exists) return ToolResult(true, "That file is not in this chat: $path")
        if (node.isDirectory) return ToolResult(true, "That path is a folder. Call without a path to list the uploads.")
        if (node.isBinary()) return ToolResult(true, "That file is binary (${node.length} bytes) and cannot be read as text.")
        val text = node.readText()
        val offset = (args["offset"]?.jsonPrimitive?.intOrNull ?: 1).coerceAtLeast(1)
        val limit = (args["limit"]?.jsonPrimitive?.intOrNull ?: 8_000).coerceIn(1, 20_000)
        val start = (offset - 1).coerceAtMost(text.length)
        val body = text.substring(start, minOf(start + limit, text.length))
        val more = if (start + limit < text.length) "\n[More of this file follows; call again with a higher offset.]" else ""
        return ToolResult(true, "$path (${text.length} characters):\n$body$more")
    }
}

package com.androidharness.app.tools

import com.androidharness.app.core.ChatMessage
import com.androidharness.app.core.ImageRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Reads the text in an image with the phone's own OCR, so a model that cannot see (or only
 * claims it can) still gets what the picture says. Works for chat images in Chat, Code and the
 * device assistant, and for image files in a Code workspace.
 */
class ViewImageOcrTool(
    private val readSaved: suspend (ImageRef) -> String?,
    private val readBytes: suspend (ByteArray) -> String?,
    private val history: () -> List<ChatMessage> = { emptyList() },
) : Tool {
    private var sourceLookup: (() -> List<ChatImageSource>)? = null
    internal fun forInventory(lookup: () -> List<ChatImageSource>) =
        ViewImageOcrTool(readSaved, readBytes, history).apply { sourceLookup = lookup }

    override val name = NAME
    override val description = "Read the text in an image with on-device OCR. Call it whenever you cannot actually see an attached image, " +
        "or when you need its exact text. Give one of image_id (preferred) or image_number from the chat image list, or path to an image " +
        "file in the workspace. With no argument it reads the newest image. Only text comes back: layout, pictures and colors are not included."
    override val parametersSchema = Schema.obj(mapOf(
        "image_id" to Schema.string("Stable image_id from the chat image list."),
        "image_number" to Schema.integer("Position in the chat image list. Prefer image_id."),
        "path" to Schema.string("Workspace path of an image file, such as one an attachment note names."),
    ))
    override val isReadOnly = true

    override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
        if (listOf("path", "image_id", "image_number").count { it in args } > 1)
            return ToolResult(false, "Give only one of image_id, image_number or path.")
        val path = (args["path"] as? JsonPrimitive)?.contentOrNull?.trim()
        if (path != null) {
            if (path.isEmpty()) return ToolResult(false, "Give the workspace path of an image file.")
            val bytes = withContext(Dispatchers.IO) {
                val node = try { ctx.workspace.resolve(path) } catch (e: Exception) { null }
                when {
                    node == null || !node.exists || !node.isFile -> null
                    node.length > MAX_FILE_BYTES -> ByteArray(0)
                    else -> node.openInputStream()?.use { it.readBytes() }
                }
            } ?: return ToolResult(false, "No image file at $path in the workspace.")
            if (bytes.isEmpty()) return ToolResult(false, "The file at $path is too large to read.")
            return answer(path, readBytes(bytes))
        }
        val sources = sourceLookup?.invoke() ?: ChatImageInventory.from(history())
        if (sources.isEmpty()) return ToolResult(false, "There is no image in this conversation to read.")
        val source = ChatImageInventory.select(args, sources)
            ?: return ToolResult(false, "That image is not in the chat image list.")
        val stored = source as? ChatImageSource.Stored
            ?: return ToolResult(false, "That image is only on the web. Open it with view_chat_image or web_fetch first.")
        return answer(source.label, readSaved(stored.ref))
    }

    private fun answer(label: String, text: String?): ToolResult = when {
        text == null -> ToolResult(false, "Could not read the image $label. It may be missing or not a picture.")
        text.isBlank() -> ToolResult(true, "No text was found in the image $label. OCR reads only text, so any pictures, charts or colors in it are not described.")
        else -> ToolResult(true, "Text read from the image $label with on-device OCR. Layout, pictures and colors are not included.\n\n" +
            text.take(MAX_CHARS) + if (text.length > MAX_CHARS) "\n\n[Text cut at $MAX_CHARS characters.]" else "")
    }

    companion object {
        const val NAME = "view_image_ocr"
        private const val MAX_FILE_BYTES = 30L * 1024 * 1024
        private const val MAX_CHARS = 20_000
    }
}

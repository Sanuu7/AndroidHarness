package com.androidharness.app.tools

import com.androidharness.app.core.ChatMessage
import com.androidharness.app.core.ImageRef
import com.androidharness.app.core.Role
import com.androidharness.app.workspace.FileFs
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ViewImageOcrToolTest {
    private val older = ImageRef("old.jpg", "image/jpeg", caption = "old.png")
    private val newest = ImageRef("new.jpg", "image/jpeg", caption = "receipt.png")
    private val history = listOf(ChatMessage(Role.USER, "first", images = listOf(older)), ChatMessage(Role.USER, "second", images = listOf(newest)))

    private fun withRoot(block: suspend (File) -> Unit) = runBlocking {
        val root = Files.createTempDirectory("ocr").toFile()
        try { block(root) } finally { root.deleteRecursively() }
    }

    private fun tool(saved: (ImageRef) -> String? = { "text of ${it.name}" }, bytes: (ByteArray) -> String? = { "bytes ${it.size}" }) =
        ViewImageOcrTool({ saved(it) }, { bytes(it) }, { history })

    @Test fun noArgumentReadsTheNewestChatImage() = withRoot { root ->
        val result = tool().execute(JsonObject(emptyMap()), ToolContext(FileFs(root), sessionId = "s"))
        assertTrue(result.ok)
        assertTrue(result.output.contains("text of new.jpg"))
        assertTrue(result.output.contains("receipt.png"))
    }

    @Test fun workspacePathIsReadFromTheFileBytes() = withRoot { root ->
        File(root, ".harness/attachments").mkdirs()
        File(root, ".harness/attachments/shot.png").writeBytes(ByteArray(7))
        val result = tool().execute(buildJsonObject { put("path", ".harness/attachments/shot.png") }, ToolContext(FileFs(root)))
        assertTrue(result.ok)
        assertTrue(result.output.contains("bytes 7"))
    }

    @Test fun missingPathAndTwoSelectorsFailPlainly() = withRoot { root ->
        val ctx = ToolContext(FileFs(root))
        assertFalse(tool().execute(buildJsonObject { put("path", "nope.png") }, ctx).ok)
        assertFalse(tool().execute(buildJsonObject { put("path", "a.png"); put("image_number", 1) }, ctx).ok)
    }

    @Test fun blankAndUnreadableImagesAreReportedHonestly() = withRoot { root ->
        val ctx = ToolContext(FileFs(root), sessionId = "s")
        val blank = tool(saved = { "" }).execute(JsonObject(emptyMap()), ctx)
        assertTrue(blank.ok)
        assertTrue(blank.output.startsWith("No text was found"))
        assertFalse(tool(saved = { null }).execute(JsonObject(emptyMap()), ctx).ok)
    }

    @Test fun conversationWithoutImagesSaysSo() = withRoot { root ->
        val empty = ViewImageOcrTool({ "x" }, { "x" }, { emptyList() })
        val result = empty.execute(JsonObject(emptyMap()), ToolContext(FileFs(root), sessionId = "s"))
        assertFalse(result.ok)
        assertEquals("There is no image in this conversation to read.", result.output)
    }
}

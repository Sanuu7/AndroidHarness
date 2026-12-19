package com.androidharness.app.agent

import com.androidharness.app.core.ChatMessage
import com.androidharness.app.core.Role
import com.androidharness.app.core.ToolCallData
import com.androidharness.app.core.response.RichResponse
import com.androidharness.app.llm.ToolSchema
import com.androidharness.app.tools.ToolContext
import com.androidharness.app.tools.ToolSearchTool
import com.androidharness.app.tools.VisualGuide
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeferredToolsTest {
    private fun schema(name: String, description: String = "Does $name things. More detail follows here.") =
        ToolSchema(name, description, JsonObject(emptyMap()))
    private val all = listOf("alarm_set", "edit_file", "git_diff", "git_log", "github_api", "read_file", "read_logcat", "shell")
        .map { schema(it) }

    @Test fun `core tools go out in full and the rest wait behind tool_search`() {
        val split = DeferredTools.split(all, emptyList(), chat = false)
        assertEquals(listOf("edit_file", "read_file", "shell", "tool_search"), split.attached.map { it.name })
        assertEquals(listOf("alarm_set", "git_diff", "git_log", "github_api", "read_logcat"), split.deferred.map { it.name })
    }

    @Test fun `a few deferrable tools are not worth the extra step`() {
        val split = DeferredTools.split(all.filter { it.name in setOf("read_file", "shell", "git_diff", "git_log") }, emptyList(), chat = false)
        assertEquals(listOf("git_diff", "git_log", "read_file", "shell"), split.attached.map { it.name })
        assertTrue(split.deferred.isEmpty())
    }

    @Test fun `loaded tools append after the core in first use order and stay loaded`() {
        val history = listOf(
            ChatMessage(role = Role.ASSISTANT, toolCalls = listOf(ToolCallData("1", "tool_search", "{\"query\":\"select:read_logcat,git_log\"}"))),
            ChatMessage(role = Role.TOOL, toolCallId = "1", toolName = "tool_search", text = "Loaded tools: read_logcat, git_log\nTheir full schemas are attached."),
            ChatMessage(role = Role.ASSISTANT, toolCalls = listOf(ToolCallData("2", "alarm_set", "{}"))),
        )
        val split = DeferredTools.split(all, history, chat = false)
        assertEquals(listOf("edit_file", "read_file", "shell", "tool_search", "read_logcat", "git_log", "alarm_set"), split.attached.map { it.name })
        assertEquals(listOf("git_diff", "github_api"), split.deferred.map { it.name })
        // The earlier attached list is a prefix of the later one, so a provider prompt cache survives a load.
        val before = DeferredTools.split(all, history.take(2), chat = false).attached.map { it.name }
        assertEquals(before, split.attached.map { it.name }.take(before.size))
    }

    @Test fun `chat keeps its conversation tools attached`() {
        val chatTools = listOf("web_search", "recent_chats", "github_api", "github_file", "github_search", "reminder_set").map { schema(it) }
        val split = DeferredTools.split(chatTools, emptyList(), chat = true)
        assertEquals(listOf("recent_chats", "tool_search", "web_search"), split.attached.map { it.name })
    }

    @Test fun `the index names every deferred tool with one short line`() {
        val long = schema("http_request", "Send an HTTP request with any method, headers and body to a URL the user named, then return the status, headers and body. Extra.")
        val index = DeferredTools.index(listOf(schema("git_log"), long))
        assertTrue(index.contains("- git_log: Does git_log things."))
        assertTrue(index.contains("- http_request: Send an HTTP request"))
        assertFalse(index.contains("Extra."))
        assertTrue(index.contains("select:name"))
        assertEquals("", DeferredTools.index(emptyList()))
    }

    @Test fun `tool_search loads by name or keyword and names what it loaded`() = runBlocking {
        val tool = ToolSearchTool(listOf(schema("git_log", "Show commit history."), schema("git_diff", "Show changes."), schema("alarm_set", "Set an alarm in the Clock app.")))
        val ctx = ToolContext(com.androidharness.app.workspace.FileFs(java.io.File(".")))
        val picked = tool.execute(buildJsonObject { put("query", "select:git_log, alarm_set") }, ctx)
        assertTrue(picked.ok)
        assertEquals(listOf("git_log", "alarm_set"), ToolSearchTool.loadedNames(picked.output))
        val found = tool.execute(buildJsonObject { put("query", "clock alarm") }, ctx)
        assertEquals(listOf("alarm_set"), ToolSearchTool.loadedNames(found.output))
        val none = tool.execute(buildJsonObject { put("query", "spreadsheet") }, ctx)
        assertTrue(ToolSearchTool.loadedNames(none.output).isEmpty())
        assertTrue(none.output.contains("git_diff"))
        val wrong = runCatching { tool.execute(buildJsonObject { put("query", "select:shell") }, ctx) }.exceptionOrNull()
        assertTrue(wrong?.message.orEmpty().contains("Not a deferred tool"))
    }

    @Test fun `the compact catalog keeps every rule and moves only rare shapes to the guide`() {
        val full = RichResponse.INSTRUCTIONS
        val compact = RichResponse.COMPACT_INSTRUCTIONS
        assertTrue(compact.length < full.length - 3_000)
        for (kept in listOf("{\"type\":\"callout\"", "{\"type\":\"card\"", "{\"type\":\"steps\"", "{\"type\":\"table\"", "{\"type\":\"column\""))
            assertTrue(kept, compact.contains(kept))
        for (moved in listOf("profile", "gallery", "chart", "calculator", "evidence", "diff", "writing", "tabs", "choices", "metrics", "details", "link"))
            assertFalse(moved, compact.contains("{\"type\":\"$moved\""))
        // Every line that is not a component shape survives unchanged.
        val shape = Regex("^\\{\"type\":\"")
        full.lines().filterNot { shape.containsMatchIn(it) }.forEach { assertTrue(it, compact.lines().contains(it)) }
        assertEquals(1, Regex("visual_guide with modules \\[\"components\"]").findAll(compact).count())
        val guide = VisualGuide.read(listOf("components"))
        for (type in listOf("profile", "gallery", "chart", "calculator", "callout", "table")) assertTrue(type, guide.contains("{\"type\":\"$type\""))
        assertFalse(guide.contains("FENCES."))
    }
}

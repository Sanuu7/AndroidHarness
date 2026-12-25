package com.androidharness.app.llm

import com.androidharness.app.core.ChatMessage
import com.androidharness.app.core.Role
import com.androidharness.app.core.ToolCallData
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Test

/** App context notes follow a user/tool turn; strict alternation APIs need them merged. */
class ContextNotesRoleMergeTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val history = listOf(
        ChatMessage(role = Role.USER, text = "first"),
        ChatMessage(role = Role.SYSTEM, text = "[Harness context note: saved memory]"),
        ChatMessage(role = Role.ASSISTANT, toolCalls = listOf(ToolCallData("t1", "grep", "{}"))),
        ChatMessage(role = Role.TOOL, text = "result", toolCallId = "t1", toolName = "grep"),
        ChatMessage(role = Role.SYSTEM, text = "[Harness context note: current task list]"),
    )

    @Test
    fun `anthropic merges context notes into adjacent user content`() {
        val serialized = AnthropicProvider(OkHttpClient(), json).serializeMessages(history)
        assertEquals(listOf("user", "assistant", "user"), serialized.map { it["role"]!!.jsonPrimitive.content })
        val firstUser = serialized[0]["content"]!!.jsonArray
        assertEquals(2, firstUser.size)
        assertEquals("first", firstUser[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("[Harness context note: saved memory]", firstUser[1].jsonObject["text"]!!.jsonPrimitive.content)
        val lastUser = serialized[2]["content"]!!.jsonArray
        assertEquals("tool_result", lastUser.first().jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("text", lastUser.last().jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("[Harness context note: current task list]", lastUser.last().jsonObject["text"]!!.jsonPrimitive.content)
    }

    @Test
    fun `gemini merges context notes into adjacent user parts`() {
        val config = ProviderConfig("fixture", "Fixture", ProviderType.GEMINI, "https://example.invalid", "gemini-test")
        val serialized = GeminiProvider(OkHttpClient(), json).serializeMessages(history, config)
        assertEquals(listOf("user", "model", "user"), serialized.map { it["role"]!!.jsonPrimitive.content })
        val firstParts = serialized[0]["parts"]!!.jsonArray
        assertEquals(2, firstParts.size)
        assertEquals("[Harness context note: saved memory]", firstParts[1].jsonObject["text"]!!.jsonPrimitive.content)
        val lastParts = serialized[2]["parts"]!!.jsonArray
        assertEquals("[Harness context note: current task list]", lastParts.last().jsonObject["text"]!!.jsonPrimitive.content)
    }

    @Test
    fun `openai compatible merges consecutive user context notes`() {
        val config = ProviderConfig("fixture", "Fixture", ProviderType.OPENAI_COMPAT, "https://example.invalid", "model")
        val body = OpenAiCompatProvider(OkHttpClient(), json).buildRequestBody(config, "system", history, emptyList(), RequestOptions())
        val roles = body["messages"]!!.jsonArray.map { it.jsonObject["role"]!!.jsonPrimitive.content }
        assertEquals(listOf("system", "user", "assistant", "tool", "user"), roles)
        val tail = body["messages"]!!.jsonArray.last().jsonObject["content"]!!.jsonPrimitive.content
        assertEquals(true, tail.endsWith("[Harness context note: current task list]"))
    }
}

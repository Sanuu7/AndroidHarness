package com.androidharness.app.agent

import com.androidharness.app.core.ToolCallData
import com.androidharness.app.data.AppSettings
import com.androidharness.app.tools.Schema
import com.androidharness.app.tools.TaskTool
import com.androidharness.app.tools.Tool
import com.androidharness.app.tools.ToolContext
import com.androidharness.app.tools.ToolRegistry
import com.androidharness.app.tools.ToolResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class SubagentAccessTest {
    private fun tool(name: String, readOnly: Boolean) = object : Tool {
        override val name = name
        override val description = "Fixture"
        override val parametersSchema = Schema.obj(emptyMap())
        override val isReadOnly = readOnly
        override suspend fun execute(args: JsonObject, ctx: ToolContext) = ToolResult(true, "")
    }
    private val read = tool("read_file", true)
    private val edit = tool("edit_file", false)
    private val mcp = tool("mcp__docs__search", false)
    private val registry = ToolRegistry(listOf(read, edit, mcp, TaskTool()) +
        listOf("ask_user", "remember", "todo_write", "subagent_status", "tool_search").map { tool(it, it != "todo_write") })

    private fun access(mode: AgentMode = AgentMode.ACT, background: Boolean = false, readOnly: Boolean = false, on: Boolean = true) =
        SubagentAccess.of(mode, background, readOnly, on)
    private fun names(access: SubagentAccess) = registry.forSubagent(access).schemas().map { it.name }.toSet()

    @Test fun `subagents inherit edits and MCP tools without a setting`() {
        assertTrue(AppSettings().subagentFullAccess)
        assertEquals(SubagentAccess.INHERITED, access(on = AppSettings().subagentFullAccess))
        assertEquals(setOf("read_file", "edit_file", "mcp__docs__search"), names(access()))
    }

    @Test fun `every restriction leaves only reading tools`() {
        val restricted = mapOf(
            access(mode = AgentMode.PLAN) to SubagentAccess.PLAN,
            access(background = true) to SubagentAccess.BACKGROUND,
            access(readOnly = true) to SubagentAccess.REQUESTED,
            access(on = false) to SubagentAccess.SETTING_OFF,
        )
        assertEquals(4, restricted.size)
        restricted.forEach { (actual, expected) ->
            assertEquals(expected, actual)
            assertEquals(setOf("read_file"), names(actual))
        }
    }

    @Test fun `a blocked call names its cause and what would unblock it`() {
        assertNull(SubagentAccess.INHERITED.refusal("edit_file", edit))
        assertNull(SubagentAccess.BACKGROUND.refusal("read_file", read))
        val background = SubagentAccess.BACKGROUND.refusal("edit_file", edit)!!
        assertTrue(background, "background" in background && "foreground task" in background)
        val off = SubagentAccess.SETTING_OFF.refusal("mcp__docs__search", mcp)!!
        assertTrue(off, "mcp__docs__search" in off && "Sub-Agent settings" in off)
        assertTrue("Plan mode" in SubagentAccess.PLAN.refusal("edit_file", edit)!!)
        assertTrue("read_only" in SubagentAccess.REQUESTED.refusal("edit_file", edit)!!)
        assertEquals("Unknown tool: nope", SubagentAccess.INHERITED.refusal("nope", null))
    }

    @Test fun `tools the main agent owns stay with it even when subagents can act`() {
        listOf("ask_user", "task", "remember", "todo_write", "subagent_stop").forEach {
            assertTrue(it, "main agent" in SubagentAccess.INHERITED.refusal(it, registry.get(it))!!)
        }
    }

    @Test fun `actions of parallel subagents never overlap while reads do`() = runBlocking {
        val running = AtomicInteger(); val most = AtomicInteger()
        withTimeout(10_000) {
            withContext(Dispatchers.Default + SubagentActionLock()) {
                (1..6).map { async { inSubagentOrder(edit) {
                    most.accumulateAndGet(running.incrementAndGet(), ::maxOf); delay(10); running.decrementAndGet()
                } } }.awaitAll()
                // Each read waits for the other one, so this only finishes when they overlap.
                val a = CompletableDeferred<Unit>(); val b = CompletableDeferred<Unit>()
                listOf(async { inSubagentOrder(read) { a.complete(Unit); b.await() } },
                    async { inSubagentOrder(read) { b.complete(Unit); a.await() } }).awaitAll()
            }
        }
        assertEquals(1, most.get())
    }

    private fun approval(id: String) = ApprovalRequest(ToolCallData(id, "edit_file", "{}"), "Edit")

    @Test fun `a second approval waits for the first answer and other events keep flowing`() = runBlocking {
        val seen = Channel<AgentEvent>(Channel.UNLIMITED)
        val emit = sharedEmitter { seen.send(it) }
        val first = approval("a"); val second = approval("b")
        withTimeout(10_000) {
            val one = launch(start = CoroutineStart.UNDISPATCHED) { emit(AgentEvent.ApprovalNeeded(first)); first.response.await() }
            val two = launch(start = CoroutineStart.UNDISPATCHED) { emit(AgentEvent.ApprovalNeeded(second)); second.response.await() }
            assertEquals("a", (seen.receive() as AgentEvent.ApprovalNeeded).request.call.id)
            emit(AgentEvent.Notice("still working"))
            assertTrue(seen.receive() is AgentEvent.Notice)
            assertTrue("the second card must not replace the first", seen.tryReceive().isFailure)
            first.response.complete(true)
            assertEquals("b", (seen.receive() as AgentEvent.ApprovalNeeded).request.call.id)
            second.response.complete(false)
            one.join(); two.join()
        }
    }

    @Test fun `stopping a subagent that waits for approval frees the next one`() = runBlocking {
        val seen = Channel<AgentEvent>(Channel.UNLIMITED)
        val emit = sharedEmitter { seen.send(it) }
        withTimeout(10_000) {
            val stopped = launch(start = CoroutineStart.UNDISPATCHED) { emit(AgentEvent.ApprovalNeeded(approval("a"))) }
            seen.receive()
            val next = approval("b")
            val waiting = launch(start = CoroutineStart.UNDISPATCHED) { emit(AgentEvent.ApprovalNeeded(next)) }
            assertFalse(waiting.isCompleted)
            stopped.cancelAndJoin()
            assertEquals("b", (seen.receive() as AgentEvent.ApprovalNeeded).request.call.id)
            next.response.complete(true)
            waiting.join()
        }
    }

    @Test fun `a background call that needs approval is refused at once and does not blame the user`() = runBlocking {
        val seen = mutableListOf<AgentEvent>()
        val request = approval("a")
        val result = withTimeout(5_000) {
            withoutAsking("web_fetch", { seen += it }) { emit ->
                emit(AgentEvent.Notice("still delivered"))
                emit(AgentEvent.ApprovalNeeded(request))
                if (request.response.await()) ToolResult(true, "Fetched") else ToolResult(false, "The user denied permission to run web_fetch.")
            }
        }
        assertFalse(result.ok)
        assertTrue(result.output, "background subagents cannot ask" in result.output && "The user was not asked" in result.output)
        assertFalse("denied" in result.output)
        assertEquals(1, seen.size)
    }

    @Test fun `background calls that never ask keep their own result`() = runBlocking {
        assertEquals("Page text", withoutAsking("web_fetch", {}) { ToolResult(true, "Page text") }.output)
        assertEquals("HTTP 404", withoutAsking("web_fetch", {}) { ToolResult(false, "HTTP 404") }.output)
    }
}

package com.androidharness.app.agent

import com.androidharness.app.tools.Tool
import com.androidharness.app.tools.ToolRegistry
import com.androidharness.app.tools.ToolResult
import com.androidharness.app.tools.ToolSearchTool
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/**
 * What one subagent may do. It inherits the main agent's tools and permission mode, plugins and MCP
 * servers included, unless something here keeps it to read-only tools. [why] and [fix] are written for
 * the model, so a blocked call says what blocked it and what would unblock it.
 */
enum class SubagentAccess(val why: String, val fix: String) {
    INHERITED("", ""),
    PLAN("Plan mode is active", "The change can be made after the user approves the plan."),
    BACKGROUND("background subagents only read", "The main agent can make the change, or run this as a foreground task."),
    REQUESTED("this task was started with read_only", "The main agent can make the change, or start the task without read_only."),
    SETTING_OFF("the user turned off Subagent action tools", "The main agent can make the change, or the user can turn it on in Settings → Sub-Agent settings.");

    val canAct: Boolean get() = this == INHERITED

    fun allows(tool: Tool): Boolean = !isReserved(tool.name) && (canAct || tool.isReadOnly)

    /** Why [name] cannot run in this subagent, or null when nothing here blocks it. */
    fun refusal(name: String, tool: Tool?): String? = when {
        isReserved(name) -> "$name belongs to the main agent and is not available to subagents. Continue without it."
        tool == null -> "Unknown tool: $name"
        !allows(tool) -> "$name was blocked because $why, so this subagent has read-only tools. $fix " +
            "Do not retry it. Say in your final answer what still needs to be done."
        else -> null
    }

    companion object {
        /** Tools that talk to the user, start more agents, or change state the whole chat shares. */
        private val RESERVED = setOf("ask_user", "task", "remember", "todo_write")
        fun isReserved(name: String): Boolean = name in RESERVED || name.startsWith("subagent_")

        fun of(mode: AgentMode, background: Boolean, readOnlyRequested: Boolean, actionToolsOn: Boolean): SubagentAccess = when {
            mode == AgentMode.PLAN -> PLAN
            background -> BACKGROUND
            readOnlyRequested -> REQUESTED
            !actionToolsOn -> SETTING_OFF
            else -> INHERITED
        }
    }
}

/**
 * The tools of this registry that a subagent with [access] is offered. The main agent's tool_search is left
 * out, since it loads the main agent's tools; a subagent gets its own when it has tools to load.
 */
fun ToolRegistry.forSubagent(access: SubagentAccess): ToolRegistry = filter { it.name != ToolSearchTool.NAME && access.allows(it) }

/**
 * Shared by the subagents of one batch. They think and read side by side, but their actions run one at a
 * time, the same ordering the main agent's own changes follow.
 */
class SubagentActionLock : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<SubagentActionLock>
    private val mutex = Mutex()

    suspend fun <T> run(tool: Tool, block: suspend () -> T): T = if (tool.isReadOnly) block() else mutex.withLock { block() }
}

/** Runs [block] in turn with the actions of the other subagents in this batch, if there are any. */
suspend fun <T> inSubagentOrder(tool: Tool, block: suspend () -> T): T {
    val lock = coroutineContext[SubagentActionLock] ?: return block()
    return lock.run(tool, block)
}

/** Why a background task cannot start in [PermissionMode.CONFIRM_ALL], where every tool call needs an answer. */
const val BACKGROUND_NEEDS_APPROVALS = "Confirm everything asks the user before every tool call, and background subagents cannot ask. " +
    "Nothing was started. Run this as a foreground task instead, where the user can approve each call."

/**
 * Runs one call of a background subagent. It can work while the chat is idle or busy with something else, so no
 * approval card belongs to it, and a request nobody sees would wait forever. Anything that needs the user's
 * approval is refused instead, with a result that does not claim the user said no.
 */
suspend fun withoutAsking(name: String, emit: suspend (AgentEvent) -> Unit,
    block: suspend (suspend (AgentEvent) -> Unit) -> ToolResult): ToolResult {
    var asked = false
    val result = block { event ->
        if (event is AgentEvent.ApprovalNeeded) { asked = true; event.request.response.complete(false) } else emit(event)
    }
    return if (!asked || result.ok) result else result.copy(output = "$name needs the user's approval, and background subagents cannot ask. " +
        "The user was not asked. Do not retry it. Continue without it, and say in your final answer that the main agent can run it.")
}

/**
 * One emitter for calls that run side by side. Events go out one at a time, since a flow collector is not
 * safe for concurrent use. The app shows a single approval card, so the next approval waits until the user
 * has answered the current one. Without that a second request replaced the first, which then waited forever.
 */
fun sharedEmitter(emit: suspend (AgentEvent) -> Unit): suspend (AgentEvent) -> Unit {
    val events = Mutex()
    val approvals = Mutex()
    return { event ->
        if (event is AgentEvent.ApprovalNeeded) approvals.withLock {
            events.withLock { emit(event) }
            event.request.response.join()
        } else events.withLock { emit(event) }
    }
}

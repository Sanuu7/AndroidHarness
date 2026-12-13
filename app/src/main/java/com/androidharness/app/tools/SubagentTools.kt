package com.androidharness.app.tools

import kotlinx.serialization.json.JsonObject

/**
 * Delegates a task to a nested agent with its own context window. The engine
 * intercepts calls to this tool and runs the subagent loop itself. Spawning
 * is read-only; action tools inside the subagent use their own permission gates.
 */
class TaskTool : Tool {
    override val name = "task"
    override val description =
        "Run a subagent in its own context for delegated work whose raw output would bloat this conversation; " +
        "you get back only its final, self-contained answer. It explores read-only by default (Act mode if " +
        "Subagent action tools is enabled in Settings) with questions and further subagents unavailable. Give " +
        "it a short `name` and a clear `prompt`; pass `model` to use a cheaper/faster model. " +
        "`background=true` returns a task_id now and lets you continue; track with " +
        "`subagent_status`/`subagent_wait`/`subagent_stop`, and claim a background result only once it is " +
        "delivered. Issue all independent task calls in one message so they run concurrently."
    override val parametersSchema = Schema.obj(
        mapOf(
            "name" to Schema.string("Short name for this subagent, such as Build checker or UI reviewer. Keep it under 40 characters."),
            "background" to Schema.boolean("Run independently and return a task_id immediately (default false). Requires Allow background delegation in Settings. Background agents use read-only tools."),
            "prompt" to Schema.string(
                "The research question and everything the subagent needs to know; " +
                    "it does NOT share this conversation's context.",
            ),
            "title" to Schema.string(
                "Short label shown on the subagent's progress, e.g. 'Find config sources'.",
            ),
            "agent" to Schema.string("Optional named Code agent profile from harness.json. Its tool restrictions also apply to this task."),
            "model" to Schema.string(
                "Optional model id from this provider's catalog to run the subagent on " +
                    "(defaults to this conversation's model). A model chosen in Sub-Agent settings takes precedence. Unknown ids are rejected " +
                    "with the list of valid ids.",
            ),
        ),
        required = listOf("prompt"),
    )
    override val isReadOnly = true

    override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult =
        ToolResult(false, "task is handled by the engine and cannot be executed directly.")
}

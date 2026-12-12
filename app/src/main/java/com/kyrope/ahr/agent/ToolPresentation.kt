package com.kyrope.ahr.agent

import com.kyrope.ahr.core.ChatMessage
import com.kyrope.ahr.core.ToolCallData
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

enum class ToolActivityKind { READ, SEARCH, EDIT, COMMAND, VERIFY, WEB, QUESTION, SUBAGENT, MEMORY, OTHER }

data class ToolPresentation(
    val title: String,
    val action: String,
    val detail: String? = null,
    val kind: ToolActivityKind = ToolActivityKind.OTHER,
)

fun toolPresentation(call: ToolCallData, result: ChatMessage? = null): ToolPresentation {
    val args = runCatching { Json.parseToJsonElement(call.argumentsJson).jsonObject }.getOrNull()
    fun arg(name: String): String? = when (val el = args?.get(name)) {
        is JsonPrimitive -> el.content
        is JsonArray -> el.mapNotNull { (it as? JsonPrimitive)?.content }.joinToString(", ")
        else -> null
    }
    fun target(name: String = "path"): String = arg(name)?.trim()?.ifBlank { null } ?: "file"
    fun leaf(value: String): String = value.trimEnd('/').substringAfterLast('/').ifBlank { value }
    fun okTitle(success: String, failure: String = success): String = when {
        result == null -> success
        result.isError -> failure
        else -> success
    }
    fun countResultLines(): Int? {
        val text = result?.text ?: return null
        val count = text.lineSequence().count { line ->
            val trimmed = line.trim()
            trimmed.isNotEmpty() && !trimmed.startsWith("[") && trimmed != "(empty directory)"
        }
        return count.takeIf { it > 0 }
    }

    val presentation = when (call.name) {
        "create_artifact" -> ToolPresentation(
            if (result == null) "Creating concept" else okTitle("Created concept", "Concept failed"),
            "Creating ${arg("title") ?: "interactive concept"}…", arg("title"), ToolActivityKind.OTHER)
        "read_artifact" -> ToolPresentation("Read concept", "Reading concept source…", kind = ToolActivityKind.READ)
        "write_file" -> {
            val path = target()
            ToolPresentation(
                title = if (result == null) "Create ${leaf(path)}" else okTitle("Created ${leaf(path)}", "Failed to create ${leaf(path)}"),
                action = "Creating $path…",
                detail = path,
                kind = ToolActivityKind.EDIT,
            )
        }
        "edit_file", "multi_edit" -> {
            val path = target()
            ToolPresentation(
                title = if (result == null) "Edit ${leaf(path)}" else okTitle("Edited ${leaf(path)}", "Edit failed: ${leaf(path)}"),
                action = "Editing $path…",
                detail = path,
                kind = ToolActivityKind.EDIT,
            )
        }
        "apply_patch" -> ToolPresentation(
            title = if (result == null) "Apply patch" else okTitle("Applied patch", "Patch failed"),
            action = "Applying patch…",
            kind = ToolActivityKind.EDIT,
        )
        "read_file" -> {
            val path = target()
            ToolPresentation("Read ${leaf(path)}", "Reading $path…", path, ToolActivityKind.READ)
        }
        "file_info" -> {
            val path = target()
            ToolPresentation("Inspected ${leaf(path)}", "Inspecting $path…", path, ToolActivityKind.READ)
        }
        "list_dir" -> {
            val path = arg("path") ?: "."
            ToolPresentation("Listed $path", "Listing $path…", kind = ToolActivityKind.READ)
        }
        "search_files" -> {
            val pattern = arg("pattern") ?: "files"
            val count = countResultLines()
            ToolPresentation(
                title = if (count != null) "Found $count files" else "Searched files",
                action = "Finding $pattern…",
                detail = pattern,
                kind = ToolActivityKind.SEARCH,
            )
        }
        "grep" -> {
            val pattern = arg("pattern") ?: "pattern"
            val count = countResultLines()
            ToolPresentation(
                title = if (count != null) "Searched $count matches" else "Searched code",
                action = "Searching for $pattern…",
                detail = pattern,
                kind = ToolActivityKind.SEARCH,
            )
        }
        "codegraph_explore" -> {
            val query = arg("query") ?: "code"
            ToolPresentation("Explored code graph", "Exploring ${query.take(48)}…", query, ToolActivityKind.SEARCH)
        }
        "codegraph_node" -> {
            val node = arg("name") ?: arg("file") ?: "symbol"
            ToolPresentation("Read code graph node", "Reading ${node.take(48)}…", node, ToolActivityKind.READ)
        }
        "codegraph_impact" -> {
            val symbol = arg("symbol") ?: "symbol"
            ToolPresentation("Analyzed change impact", "Analyzing ${symbol.take(48)}…", symbol, ToolActivityKind.SEARCH)
        }
        "codegraph_affected" -> ToolPresentation(
            "Found affected tests", "Finding affected tests…", kind = ToolActivityKind.SEARCH,
        )
        "codegraph_sync" -> ToolPresentation(
            if (result?.isError == true) "CodeGraph sync failed" else "Synced CodeGraph",
            "Syncing CodeGraph…",
            kind = ToolActivityKind.READ,
        )
        "shell", "device_owner_shell" -> {
            val command = arg("command")?.trim().orEmpty()
            val verification = isVerificationCommand(command)
            val title = if (verification) {
                when {
                    result == null -> "Run tests"
                    result.isError -> "Tests failed"
                    else -> "Tests passed"
                }
            } else {
                val short = command.lineSequence().firstOrNull()?.take(52)?.ifBlank { "command" } ?: "command"
                when {
                    result == null -> "Run $short"
                    result.isError -> "Command failed"
                    else -> "Ran $short"
                }
            }
            ToolPresentation(
                title = title,
                action = if (verification) "Running tests…" else "Running ${command.take(48).ifBlank { "command" }}…",
                detail = command.takeIf { it.isNotBlank() },
                kind = if (verification) ToolActivityKind.VERIFY else ToolActivityKind.COMMAND,
            )
        }
        "shell_background" -> {
            val command = arg("command")?.trim().orEmpty()
            ToolPresentation(
                title = if (result?.isError == true) "Background task failed" else "Started background task",
                action = "Starting ${command.take(48).ifBlank { "background task" }}…",
                detail = command.takeIf { it.isNotBlank() },
                kind = ToolActivityKind.COMMAND,
            )
        }
        "git_status" -> ToolPresentation("Checked git status", "Checking git status…", kind = ToolActivityKind.READ)
        "git_diff" -> ToolPresentation("Read git diff", "Reading git diff…", kind = ToolActivityKind.READ)
        "git_log", "git_show" -> ToolPresentation("Read git history", "Reading git history…", kind = ToolActivityKind.READ)
        "git_commit" -> ToolPresentation(if (result?.isError == true) "Commit failed" else "Committed changes", "Committing…", kind = ToolActivityKind.EDIT)
        "github_create_pull_request" -> ToolPresentation(
            when {
                result == null -> "Open pull request"
                result.isError -> "Pull request failed"
                else -> com.kyrope.ahr.tools.parsePullRequestResult(result.text)?.let { "Opened pull request #${it.number}" }
                    ?: "Opened pull request"
            },
            "Opening pull request…", arg("title"), ToolActivityKind.EDIT,
        )
        "web_fetch" -> {
            val url = arg("url") ?: "page"
            ToolPresentation("Fetched page", "Fetching ${url.take(48)}…", url, ToolActivityKind.WEB)
        }
        "browser_read" -> {
            val url = arg("url") ?: "page"
            ToolPresentation("Rendered page", "Rendering ${url.take(48)}…", url, ToolActivityKind.WEB)
        }
        "web_search" -> {
            val query = arg("query") ?: ""
            ToolPresentation("Searched web", "Searching: ${query.take(48)}…", query, ToolActivityKind.WEB)
        }
        "search_chats" -> {
            val query = arg("query") ?: ""
            ToolPresentation("Searched chats", "Searching past chats: ${query.take(48)}…", query, ToolActivityKind.MEMORY)
        }
        "recent_chats" -> ToolPresentation("Checked recent chats", "Checking recent chats…", kind = ToolActivityKind.MEMORY)
        "read_chat_snippet" -> ToolPresentation("Read a past chat", "Reading a past chat…", kind = ToolActivityKind.MEMORY)
        "http_request" -> {
            val url = arg("url") ?: "API"
            ToolPresentation("Called API", "Calling ${url.take(48)}…", url, ToolActivityKind.WEB)
        }
        "ask_user" -> ToolPresentation("Asked a question", "Waiting for your answer…", kind = ToolActivityKind.QUESTION)
        "task" -> {
            val title = (arg("name") ?: arg("title"))?.takeIf { it.isNotBlank() } ?: "research subagent"
            ToolPresentation("Delegated $title", "Delegating: $title…", kind = ToolActivityKind.SUBAGENT)
        }
        "memory_write", "remember" -> ToolPresentation("Saved memory", "Saving to memory…", kind = ToolActivityKind.MEMORY)
        "memory_read", "memory_search", "recall" -> ToolPresentation("Read memory", "Reading memory…", kind = ToolActivityKind.MEMORY)
        "app_settings_find" -> ToolPresentation("Looked up settings", "Looking up settings…", arg("query"), ToolActivityKind.READ)
        "app_settings_change" -> ToolPresentation("Changed settings", "Changing settings…", kind = ToolActivityKind.OTHER)
        "app_plugins" -> ToolPresentation("Managed plugins", "Managing plugins…", arg("action"), ToolActivityKind.OTHER)
        "todo_write" -> ToolPresentation("Updated task list", "Updating task list…", kind = ToolActivityKind.OTHER)
        "automation_create" -> ToolPresentation("Scheduled a message", "Scheduling a message…", arg("title"), ToolActivityKind.OTHER)
        "automation_list" -> ToolPresentation("Checked schedules", "Checking schedules…", kind = ToolActivityKind.READ)
        "reminder_set" -> ToolPresentation("Set a reminder", "Setting a reminder…", arg("text"), ToolActivityKind.OTHER)
        "reminder_list" -> ToolPresentation("Checked reminders", "Checking reminders…", kind = ToolActivityKind.READ)
        "reminder_cancel" -> ToolPresentation("Cancelled a reminder", "Cancelling a reminder…", kind = ToolActivityKind.OTHER)
        "alarm_set" -> ToolPresentation("Set an alarm", "Setting an alarm…", arg("time"), ToolActivityKind.OTHER)
        "timer_set" -> ToolPresentation("Started a timer", "Starting a timer…", arg("label"), ToolActivityKind.OTHER)
        "automation_manage" -> ToolPresentation("Updated a schedule", "Updating a schedule…", arg("action"), ToolActivityKind.OTHER)
        "skill_view" -> {
            val name = arg("name") ?: "skill"
            ToolPresentation("Loaded $name", "Loading skill $name…", kind = ToolActivityKind.READ)
        }
        "skills_list" -> ToolPresentation("Listed skills", "Listing skills…", kind = ToolActivityKind.READ)
        "visual_guide" -> ToolPresentation("Read design guide", "Reading design guide…", arg("modules"), ToolActivityKind.READ)
        "pkg_install" -> {
            val packages = arg("packages") ?: arg("package") ?: "package"
            ToolPresentation(
                when {
                    result == null -> "Install $packages"
                    result.isError -> "Install failed: $packages"
                    else -> "Installed $packages"
                },
                "Installing $packages…",
                kind = ToolActivityKind.EDIT,
            )
        }
        "android_sdk_install" -> {
            val api = arg("platform") ?: "35"
            ToolPresentation(
                when {
                    result == null -> "Install Android build tools (API $api)"
                    result.isError -> "Android build tools failed"
                    else -> "Installed Android build tools (API $api)"
                },
                "Installing Android build tools…",
                kind = ToolActivityKind.EDIT,
            )
        }
        "pkg_search" -> {
            val query = arg("query") ?: "packages"
            ToolPresentation("Searched packages", "Searching packages for $query…", query, ToolActivityKind.SEARCH)
        }
        "pkg_list" -> ToolPresentation("Listed packages", "Listing installed packages…", kind = ToolActivityKind.READ)
        "read_logcat" -> ToolPresentation("Read logcat", "Reading logcat…", kind = ToolActivityKind.READ)
        "read_image", "browser_screenshot" -> ToolPresentation("Inspected image", "Inspecting image…", kind = ToolActivityKind.READ)
        "browser_get_dom", "browser_get_logs", "browser_get_url" -> ToolPresentation("Inspected browser", "Inspecting browser…", kind = ToolActivityKind.READ)
        "browser_wait_for" -> ToolPresentation("Waited for page", "Waiting for page…", kind = ToolActivityKind.READ)
        else -> {
            val label = call.name.replace('_', ' ').replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            ToolPresentation(label, "$label…")
        }
    }
    return call.workspaceName?.let { name -> presentation.copy(title = "$name · ${presentation.title}",
        action = "$name · ${presentation.action}", detail = listOfNotNull(name, presentation.detail).joinToString(" · ")) } ?: presentation
}

/** The literal command or path a compact tool row should show, if there is one. */
fun minimalToolCommand(call: ToolCallData): String? {
    val args = runCatching { Json.parseToJsonElement(call.argumentsJson).jsonObject }.getOrNull()
    fun arg(name: String): String? = when (val value = args?.get(name)) {
        is JsonPrimitive -> value.content.trim().takeIf { it.isNotEmpty() }
        else -> null
    }
    return when (call.name) {
        "shell", "shell_background", "device_owner_shell" -> arg("command")
        "read_file", "file_info", "write_file", "edit_file", "multi_edit",
        "list_dir", "create_dir", "delete_file", "move_file" -> arg("path")
        else -> null
    }
}

fun describeToolCall(call: ToolCallData): String = toolPresentation(call).action

internal fun isVerificationCommand(command: String): Boolean {
    val lower = command.lowercase()
    return listOf(
        "gradlew test", "gradle test", "testdebugunittest", "connectedandroidtest", "pytest",
        "python -m pytest", "python3 -m pytest", "npm test", "npm run test", "pnpm test",
        "yarn test", "cargo test", "go test", "mvn test", "mvnw test", "ctest",
    ).any { it in lower }
}

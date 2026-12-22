package com.androidharness.app.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

/**
 * A tool result as people read it (#161). The stored text stays exactly what the model received;
 * this only takes apart the wrapper the app adds: exit code, JSON-quoted streams and the duration.
 * Anything that does not match that wrapper exactly is kept word for word in [output].
 */
internal data class ToolOutputView(
    val output: String,
    val errors: String = "",
    /** App remarks around the streams, such as a timeout or a shell fallback. */
    val notes: String = "",
    /** Set only when a command ended with something other than 0. */
    val exitCode: Int? = null,
    val duration: String? = null,
) {
    val isEmpty get() = output.isBlank() && errors.isBlank()

    /** Everything as one text, for the full view and Copy. */
    fun plain(errorsLabel: String, emptyLabel: String): String = listOf(
        notes,
        output.ifBlank { if (errors.isBlank()) emptyLabel else "" },
        if (errors.isBlank()) "" else if (output.isBlank()) errors else "$errorsLabel:\n$errors",
    ).filter { it.isNotEmpty() }.joinToString("\n\n")

    companion object {
        private val shells = setOf("shell", "device_owner_shell")
        private val took = Regex("(?:^|\\n)\\[took ([^\\]\\s]+s)]\\s*$")
        private val exit = Regex("exit code: (-?\\d+|killed \\(timeout\\))(?:; timeout: (?:true|false))?")
        private const val OUT = "stdout (JSON string): "
        private const val ERR = "stderr (JSON string): "

        fun of(toolName: String?, text: String): ToolOutputView {
            val timing = took.find(text)
            val body = if (timing == null) text else text.substring(0, timing.range.first)
            val duration = timing?.groupValues?.get(1)
            return (if (toolName in shells) shell(body) else null)?.copy(duration = duration)
                ?: ToolOutputView(body, duration = duration)
        }

        private fun shell(body: String): ToolOutputView? {
            val lines = body.split('\n')
            val at = lines.indexOfFirst { exit.matches(it) }
            if (at < 0) return null
            var next = at + 1
            fun stream(prefix: String): String? {
                val line = lines.getOrNull(next)?.takeIf { it.startsWith(prefix) } ?: return ""
                val value = runCatching { Json.parseToJsonElement(line.removePrefix(prefix)) as? JsonPrimitive }.getOrNull()
                if (value?.isString != true) return null
                next++
                return value.content
            }
            val out = stream(OUT) ?: return null
            val err = stream(ERR) ?: return null
            if (out.isEmpty() && err.isEmpty() && lines.getOrNull(next) == "(no output)") next++
            return ToolOutputView(
                output = out,
                errors = err,
                notes = (lines.take(at) + lines.drop(next)).joinToString("\n").trim('\n'),
                exitCode = exit.matchEntire(lines[at])!!.groupValues[1].toIntOrNull()?.takeIf { it != 0 },
            )
        }
    }
}

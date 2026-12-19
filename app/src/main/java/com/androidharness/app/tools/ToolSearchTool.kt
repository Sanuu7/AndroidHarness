package com.androidharness.app.tools

import com.androidharness.app.llm.ToolSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Loads deferred tools for the rest of a conversation. It only names what it loaded: the
 * engine reads that line back from the history and attaches the full schemas from the next
 * request on, so a schema is never paid for twice.
 */
class ToolSearchTool(private val deferred: List<ToolSchema>) : Tool {
    override val name = NAME
    override val description = DESCRIPTION
    override val parametersSchema = PARAMETERS
    override val isReadOnly = true

    override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
        val query = args["query"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (query.isEmpty()) throw ToolFailure("tool_search needs a query: \"select:name\" or keywords.")
        val limit = (args["max_results"]?.jsonPrimitive?.intOrNull ?: DEFAULT_RESULTS).coerceIn(1, MAX_RESULTS)
        val matches = if (query.startsWith("select:", ignoreCase = true)) {
            val wanted = query.substringAfter(':').split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val missing = wanted.filter { w -> deferred.none { it.name == w } }
            if (missing.isNotEmpty() && missing.size == wanted.size) throw ToolFailure(
                "Not a deferred tool: ${missing.joinToString()}. It may already be attached; otherwise use a name from the Deferred tools list.")
            deferred.filter { it.name in wanted }
        } else search(query).take(limit)
        if (matches.isEmpty()) return ToolResult(true, "No deferred tool matches \"$query\". Deferred tools: ${deferred.joinToString { it.name }}.")
        return ToolResult(true, buildString {
            append(LOADED_PREFIX).append(matches.joinToString(", ") { it.name }).append('\n')
            append("Their full schemas are attached from your next step for the rest of this conversation; call them then.\n")
            matches.forEach { append("- ").append(it.name).append(": ").append(it.description.replace(Regex("\\s+"), " ").take(240)).append('\n') }
        }.trimEnd())
    }

    /** Name matches rank above description matches; every term must appear somewhere. */
    private fun search(query: String): List<ToolSchema> {
        val terms = query.lowercase().split(Regex("[\\s,]+")).filter { it.length > 1 }
        if (terms.isEmpty()) return emptyList()
        return deferred.mapNotNull { schema ->
            val name = schema.name.lowercase()
            val text = schema.description.lowercase()
            if (terms.any { it !in name && it !in text }) return@mapNotNull null
            schema to terms.sumOf { (if (it in name) 3 else 0) + (if (it in text) 1 else 0) }
        }.sortedByDescending { it.second }.map { it.first }
    }

    companion object {
        const val NAME = "tool_search"
        private const val LOADED_PREFIX = "Loaded tools: "
        private const val DEFAULT_RESULTS = 5
        private const val MAX_RESULTS = 10
        private const val DESCRIPTION = "Load deferred tools so you can call them. The system prompt lists deferred tools by name; their " +
            "schemas are not attached until loaded. Use query \"select:name\" (comma separated for several) when you know the " +
            "names, or keywords to find tools by what they do. Loaded tools stay attached for the rest of the conversation and can " +
            "be called from your next step."
        private val PARAMETERS = Schema.obj(
            mapOf(
                "query" to Schema.string("\"select:name1,name2\" to load exact tools, or keywords describing what you need."),
                "max_results" to Schema.integer("Keyword search only: most tools to load (default 5, at most 10)."),
            ),
            required = listOf("query"),
        )
        val SCHEMA = ToolSchema(NAME, DESCRIPTION, PARAMETERS)

        /** The tool names a tool_search result loaded, read back from the conversation. */
        fun loadedNames(result: String): List<String> = result.lineSequence()
            .firstOrNull { it.startsWith(LOADED_PREFIX) }
            ?.removePrefix(LOADED_PREFIX)?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }
            .orEmpty()
    }
}

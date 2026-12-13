package com.kyrope.ahr.tools

import com.kyrope.ahr.data.AgentKnowledge
import com.kyrope.ahr.data.AgentKnowledgeSearch
import com.kyrope.ahr.data.AgentKnowledgeStore
import com.kyrope.ahr.data.ChatAgentProfile
import com.kyrope.ahr.workspace.ChatWorkspaceFs
import com.kyrope.ahr.workspace.WorkspaceFs
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.intOrNull
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

class SearchAgentKnowledgeTool(private val profile: ChatAgentProfile) : Tool {
    override val name = "search_agent_knowledge"
    override val description = "Search this agent's knowledge folder for passages. Returns filenames and passage numbers to cite. No other agent, chat or workspace files are accessible."
    override val parametersSchema = Schema.obj(mapOf(
        "query" to Schema.string("Words or a question to find in the knowledge files."),
        "file_id" to Schema.string("Optional exact source ID from the agent knowledge list."),
        "passage" to Schema.integer("With file_id, read directly from this 1-based passage number instead of searching. Returns up to 4 passages."),
    ), required = listOf("query"))
    override val isReadOnly = true
    override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
        val query = args["query"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (query.length !in 1..500) throw ToolFailure("Use a search query of 1–500 characters.")
        val id = args["file_id"]?.jsonPrimitive?.contentOrNull
        if (id != null && profile.knowledge.none { it.id == id }) throw ToolFailure("That source is not available to this agent.")
        val sources = materializedSources(ctx)
        val passage = args["passage"]?.jsonPrimitive?.intOrNull
        val hits = if (passage == null) {
            AgentKnowledgeSearch.search(sources, query, id)
        } else {
            val file = sources.firstOrNull { it.id == id }
                ?: throw ToolFailure(if (id == null) "Direct reading requires file_id." else "That source has no readable text passages.")
            val all = AgentKnowledgeSearch.passages(file)
            if (passage !in 1..all.size) throw ToolFailure("Use a passage number from 1 to ${all.size}.")
            all.drop(passage - 1).take(4)
        }
        return ToolResult(true, if (hits.isEmpty()) "No matching passages. Try different keywords; do not invent source contents."
            else hits.joinToString("\n\n") { "[${it.file.name}, passage ${it.passage} of ${AgentKnowledgeSearch.passages(it.file).size}; source_id=${it.file.id}]\n${it.text}" })
    }

    /**
     * Discovers the agent's copied files in the materialized `knowledge` folder.
     * Legacy inline sources remain searchable so chats created by older builds do
     * not lose their knowledge.
     */
    private fun materializedSources(ctx: ToolContext): List<AgentKnowledge> {
        val expected = AgentKnowledgeStore.workspaceNames(profile.knowledge)
        val byMaterializedName = expected.mapNotNull { (id, name) ->
            profile.knowledge.firstOrNull { it.id == id }?.let { name to it }
        }.toMap()
        val found = LinkedHashMap<String, AgentKnowledge>()
        for (root in knowledgeRoots(ctx.workspace)) {
            val folder = runCatching { root.resolve(AgentKnowledgeStore.KNOWLEDGE_DIRECTORY) }.getOrNull() ?: continue
            if (!folder.exists || !folder.isDirectory) continue
            for (node in runCatching { folder.list() }.getOrDefault(emptyList())) {
                if (!node.isFile) continue
                val metadata = byMaterializedName[node.name] ?: continue
                if (metadata.id in found) continue
                val bytes = runCatching { node.openInputStream()?.use { it.readBytes() } }.getOrNull() ?: continue
                val text = readableText(metadata, bytes) ?: continue
                found[metadata.id] = metadata.copy(text = text)
            }
        }
        // Old conversations may still carry inline text and have no materialized copy.
        profile.knowledge.forEach { file ->
            if (file.id !in found && file.text.isNotBlank()) found[file.id] = file
        }
        return found.values.toList()
    }

    private fun knowledgeRoots(workspace: WorkspaceFs): List<WorkspaceFs> =
        (workspace as? ChatWorkspaceFs)?.bindings?.map { it.fs } ?: listOf(workspace)

    /** Reads only the agent's copied `knowledge` folder; binary formats have no text passages. */
    private fun readableText(file: AgentKnowledge, bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        if (file.mimeType == "application/pdf" || bytes.take(4).toByteArray().contentEquals("%PDF".toByteArray())) {
            return runCatching { com.kyrope.ahr.ui.chat.PdfTextExtractor.extract(bytes)?.text }.getOrNull()
        }
        return runCatching {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
                .takeUnless { it.contains('\u0000') }
        }.getOrNull()
    }
}

class ChatAgentSkillTool(private val profile: ChatAgentProfile) : Tool {
    override val name = "skill_view"
    override val description = "Read one of this agent's selected instruction-only skills. Scripts, supporting files and unselected skills are unavailable."
    override val parametersSchema = Schema.obj(mapOf("name" to Schema.string("Exact selected skill name.")), required = listOf("name"))
    override val isReadOnly = true
    override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
        val skill = profile.skills.firstOrNull { it.name == args["name"]?.jsonPrimitive?.contentOrNull }
            ?: throw ToolFailure("Choose one of this agent's selected skills: ${profile.skills.joinToString { it.name }}")
        return ToolResult(true, "Skill: ${skill.name}\nInstruction-only Chat skill; use only tools exposed in this conversation.\n${skill.content}")
    }
}

fun chatAgentTools(profile: ChatAgentProfile?): List<Tool> = profile?.let {
    buildList {
        if (it.knowledge.isNotEmpty()) add(SearchAgentKnowledgeTool(it))
        if (it.skills.isNotEmpty()) add(ChatAgentSkillTool(it))
    }
}.orEmpty()

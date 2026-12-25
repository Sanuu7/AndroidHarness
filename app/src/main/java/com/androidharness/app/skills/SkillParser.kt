package com.androidharness.app.skills

object SkillParser {

    fun parse(raw: String): ParsedSkill {
        val text = raw.replace("\r\n", "\n").trimStart('\uFEFF')
        if (!text.startsWith("---")) {
            throw SkillParseException("Skill must start with YAML frontmatter (---).")
        }
        val rest = text.removePrefix("---")
        val close = rest.indexOf("\n---")
        if (close < 0) {
            throw SkillParseException("Frontmatter is not closed with ---.")
        }
        val yaml = rest.substring(0, close).trim()
        val body = rest.substring(close + 4).trim()
        if (body.isEmpty()) {
            throw SkillParseException("Skill body is empty.")
        }

        val fields = parseSimpleYaml(yaml)
        val name = fields["name"]?.trim().orEmpty()
        val description = fields["description"]?.trim().orEmpty()
        val category = fields["category"]?.trim()?.ifBlank { null } ?: "general"

        if (name.isEmpty()) throw SkillParseException("Missing required field: name.")
        if (".." in name || name.contains('/') || name.contains('\\')) {
            throw SkillParseException("Skill name cannot contain path separators or ..")
        }
        if (!ParsedSkill.NAME_REGEX.matches(name) || name.length > ParsedSkill.MAX_NAME) {
            throw SkillParseException(
                "Skill name must be lowercase letters, digits, and hyphens (max ${ParsedSkill.MAX_NAME}).",
            )
        }
        if (description.isEmpty()) throw SkillParseException("Missing required field: description.")

        return ParsedSkill(
            name = name,
            description = description,
            category = category.ifBlank { "general" },
            body = body,
            raw = text.trimEnd() + "\n",
            fields = fields,
        )
    }

    /**
     * Reads a skill written for another harness without touching its file. A missing or invalid name falls back to
     * [folderName], a missing description to the first paragraph, and the other frontmatter fields are kept.
     * The returned [ParsedSkill.raw] is the corrected text, held in memory only.
     */
    fun lenient(raw: String, folderName: String): ParsedSkill {
        runCatching { return parse(raw) }
        val text = raw.replace("\r\n", "\n").trimStart('﻿')
        var front = ""
        var body = text
        if (text.startsWith("---")) {
            val rest = text.removePrefix("---")
            val close = rest.indexOf("\n---")
            if (close >= 0) { front = rest.substring(0, close); body = rest.substring(close + 4).substringAfter('\n', "") }
        }
        val fields = parseSimpleYaml(front)
        val name = safeName(fields["name"]?.takeIf { NAME_SAFE.matches(it) } ?: fields["name"] ?: folderName)
        val paragraph = body.lines().map { it.trim() }.dropWhile { it.isEmpty() || it.startsWith("#") || it.startsWith("<") }
            .takeWhile { it.isNotEmpty() }.joinToString(" ").take(1000)
        val description = (fields["description"] ?: paragraph).trim().ifBlank { "Instructions from $folderName." }
        val content = body.trim().ifBlank { description }
        val kept = fields.filterKeys { it !in setOf("name", "description") }
        val normalized = buildString {
            append("---\nname: ").append(name).append('\n')
            append("description: ").append(quoted(description)).append('\n')
            kept.forEach { (key, value) -> if (Regex("[A-Za-z0-9_-]+").matches(key)) append(key).append(": ").append(quoted(value)).append('\n') }
            append("---\n\n").append(content).append('\n')
        }
        return parse(normalized)
    }

    private val NAME_SAFE = Regex("[a-z0-9][a-z0-9-]{0,63}")
    /** Lowercase letters, digits and hyphens, as skill names need. */
    fun safeName(raw: String): String = raw.substringAfterLast('/').lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        .take(ParsedSkill.MAX_NAME).trim('-').ifBlank { "skill" }
    private fun quoted(value: String) = "\"" + value.replace("\"", "\\\"").replace(Regex("\\s+"), " ").trim() + "\""

    fun validateUserContent(raw: String): ParsedSkill {
        if (raw.length > ParsedSkill.MAX_USER_CHARS) {
            throw SkillParseException("Skill is too long (max ${ParsedSkill.MAX_USER_CHARS} characters).")
        }
        return parse(raw)
    }

    /**
     * Tiny YAML mapping parser for the top-level scalar fields skills use.
     * Handles `key: value`, quoted values, block scalars (`|`, `>`, with chomping marks)
     * and plain values continued on more-indented lines. Nested maps and lists are ignored.
     */
    fun parseSimpleYaml(yaml: String): Map<String, String> {
        val out = mutableMapOf<String, String>()
        val lines = yaml.lines()
        var i = 0
        while (i < lines.size) {
            val line = lines[i++]
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("-") || line.first().isWhitespace()) continue
            val colon = trimmed.indexOf(':')
            if (colon <= 0) continue
            val key = trimmed.substring(0, colon).trim()
            var value = trimmed.substring(colon + 1).trim()
            val continuation = mutableListOf<String>()
            while (i < lines.size && (lines[i].isBlank() || lines[i].first().isWhitespace())) continuation += lines[i++]
            val block = Regex("^([|>])[+-]?\\d?$").find(value)
            if (block != null) {
                val body = continuation.dropLastWhile { it.isBlank() }
                val indent = body.filter { it.isNotBlank() }.minOfOrNull { it.length - it.trimStart().length } ?: 0
                val text = body.map { if (it.isBlank()) "" else it.drop(indent) }
                value = if (block.groupValues[1] == "|") text.joinToString("\n")
                    else text.joinToString("\n").split("\n\n").joinToString("\n") { it.replace('\n', ' ') }
            } else if (continuation.any { it.isNotBlank() } && value.isNotEmpty() && value.first() !in "[{") {
                value = (listOf(value) + continuation.map { it.trim() }.filter { it.isNotEmpty() }).joinToString(" ")
            }
            if (value.startsWith("\"") && value.endsWith("\"") && value.length >= 2) {
                value = value.substring(1, value.length - 1).replace("\\\"", "\"").replace("\\n", " ")
            } else if (value.startsWith("'") && value.endsWith("'") && value.length >= 2) {
                value = value.substring(1, value.length - 1).replace("''", "'")
            }
            if (key.isNotEmpty() && value.isNotEmpty() && key !in out) out[key] = value.trim()
        }
        return out
    }
}

fun buildSkillsPromptBlock(catalogIndex: String): String {
    if (catalogIndex.isBlank()) return ""
    return buildString {
        append("## Skills (mandatory)\n")
        append("Before replying, scan the skills below. If a skill matches or is even partially relevant ")
        append("to your task, you MUST load it with skill_view(name) and follow its instructions. ")
        append("Err on the side of loading. Skills contain specialized workflows that outperform ")
        append("guessing. Load the skill even if you think you could handle the task with shell, ")
        append("grep, or web_search.\n")
        append("If a skill is outdated or wrong after you use it, patch it with skill_manage. ")
        append("After a difficult task that produced a reusable workflow, offer to save it as a skill.\n")
        append("If genuinely none apply, proceed without loading one.\n\n")
        append("<available_skills>\n")
        append(catalogIndex.trimEnd())
        append("\n</available_skills>\n")
    }
}

fun buildSlashSkillMessage(name: String, content: String, instruction: String): String {
    val header = buildString {
        append("[IMPORTANT: The user has invoked the \"")
        append(name)
        append("\" skill.\n")
        append("The full skill content is loaded below.]")
    }
    val body = content.trimEnd()
    val rest = instruction.trim()
    return if (rest.isEmpty()) {
        "$header\n\n$body\n"
    } else {
        "$header\n\n$body\n\n" +
            "The user has provided the following instruction alongside the skill invocation: $rest\n"
    }
}

private const val SKILL_PREFIX = "[IMPORTANT: The user has invoked the \""
private const val SKILLS_PREFIX = "[IMPORTANT: The user has invoked these skills together: "
private const val INSTRUCTION_MARKER = "The user has provided the following instruction alongside the skill invocation: "

/** One message that loads every skill in [skills] (name to content), in order, with the instruction once at the end (#167). */
fun buildSlashSkillsMessage(skills: List<Pair<String, String>>, instruction: String): String {
    skills.singleOrNull()?.let { (name, content) -> return buildSlashSkillMessage(name, content, instruction) }
    return buildString {
        append(SKILLS_PREFIX).append(skills.joinToString { "\"${it.first}\"" }).append(".\n")
        append("The full content of each is loaded below, in that order. Follow all of them.]\n")
        skills.forEach { (name, content) -> append("\n[Skill \"$name\"]\n\n").append(content.trimEnd()).append('\n') }
        instruction.trim().takeIf { it.isNotEmpty() }?.let { append('\n').append(INSTRUCTION_MARKER).append(it).append('\n') }
    }
}

fun slashSkillInstruction(text: String): String? {
    if (slashInvokedSkillNames(text).isEmpty()) return null
    val idx = text.lastIndexOf(INSTRUCTION_MARKER)
    if (idx < 0) return ""
    return text.substring(idx + INSTRUCTION_MARKER.length).trim()
}

/** The skills a sent message loaded, in order; empty for ordinary text. */
fun slashInvokedSkillNames(text: String): List<String> {
    if (text.startsWith(SKILLS_PREFIX))
        return Regex("\"([^\"]+)\"").findAll(text.substring(SKILLS_PREFIX.length).lineSequence().first()).map { it.groupValues[1] }.toList()
    if (!text.startsWith(SKILL_PREFIX)) return emptyList()
    val end = text.indexOf('"', SKILL_PREFIX.length)
    return if (end <= SKILL_PREFIX.length) emptyList() else listOf(text.substring(SKILL_PREFIX.length, end))
}

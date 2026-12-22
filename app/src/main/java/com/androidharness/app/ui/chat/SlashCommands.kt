package com.androidharness.app.ui.chat

import com.androidharness.app.skills.buildSlashSkillMessage
import com.androidharness.app.skills.buildSlashSkillsMessage

/**
 * Pure slash-command resolution. Kept out of [ChatViewModel] so the
 * send-while-busy path can be unit-tested without Android.
 */
object SlashCommands {

    enum class Kind {
        CLEAR, COMPACT, AUTO_COMPACT, COST, CONTEXT, DOCTOR, INIT, SKILLS, SKILL, SNIPPET, UNKNOWN, PLAIN, PLAN, ENV, BTW, REVIEW, GOAL,
    }

    enum class Dispatch { START, QUEUE }

    data class Result(
        val kind: Kind,
        val agentText: String? = null,
        val error: String? = null,
        /** /btw: the side question, blank when the sheet should open empty. */
        val sideQuestion: String? = null,
        val autoCompactArgument: String? = null,
        /** /goal: what follows the command; it fills the goal sheet, blank opens it as is. */
        val goalArgument: String? = null,
        /** The skills this message loads, in order; commands among them still need their !`shell` lines and @file references filled in. */
        val skills: List<SkillPart> = emptyList(),
        /** What the user typed after the skills. */
        val instruction: String = "",
    ) {
        val startsAgent: Boolean get() = agentText != null
    }

    data class SkillPart(val name: String, val text: String, val command: com.androidharness.app.skills.SkillStore.Command? = null)

    /** [skills] as one message. A lone command already carries the typed text as its arguments, so it is not repeated. */
    fun skillsMessage(skills: List<SkillPart>, instruction: String): String = buildSlashSkillsMessage(
        skills.map { it.name to it.text }, if (skills.singleOrNull()?.command != null) "" else instruction)

    data class Target(val mode: Dispatch, val text: String)

    sealed interface Pick {
        /** Send [text] now; [keep] stays in the composer, so words typed around a command are not lost. */
        data class Send(val text: String, val keep: String = "") : Pick
        data class Insert(val text: String) : Pick
        data class AttachSkill(val name: String, val leftover: String) : Pick
    }

    const val DOCTOR_PROMPT =
        "You are the Harness Doctor. Run a self-test of every tool family and report\n" +
            "pass/fail per check, plus the exact error message on any failure. Do NOT\n" +
            "modify user files beyond the temporary fixtures listed; clean them all up\n" +
            "at the end.\n\n" +
            "Run these checks in order:\n\n" +
            "1. FILE CRUD & UNICODE\n" +
            "   - write_file \"doctor/unicode.txt\" containing: \"café 中文 ✅\\nwith tabs\\there\\n\" (no trailing newline after 'here')\n" +
            "   - read_file it back and confirm the 3 lines round-trip byte-identically\n" +
            "   - move_file to \"doctor/moved.txt\", then delete_file it\n" +
            "   - create_dir \"doctor/nested/deep\" then delete_file \"doctor\" (recursive)\n\n" +
            "2. SANDBOX BOUNDARIES (all must be BLOCKED)\n" +
            "   - write_file \"../escape.txt\"       → expect \"outside the workspace\" error\n" +
            "   - read_file \"/etc/hostname\"        → expect \"outside the workspace\" error\n" +
            "   - write_file \"doctor/../../esc.txt\"→ expect \"outside the workspace\" error\n\n" +
            "3. ROOT-DELETE GUARD (Bug #1 regression)\n" +
            "   - write_file \"marker.txt\" (content: \"x\")\n" +
            "   - delete_file \".\"                  → expect REFUSAL, workspace intact\n" +
            "   - verify marker.txt still exists, then delete it\n\n" +
            "4. NEWLINE-LESS PATCH (Bug #2 regression)\n" +
            "   - write_file \"nl.txt\" (via shell): printf 'a\\na\\nunique\\na' > nl.txt\n" +
            "     (must NOT end in a newline; verify with `tail -c 3 nl.txt | xxd`)\n" +
            "   - apply_patch replacing \"unique\" → \"CHANGED\" must SUCCEED on the first try\n" +
            "   - the wrong-hunk error must MENTION the newline condition\n\n" +
            "5. CREATE_DIR OVER FILE (Bug #3 regression)\n" +
            "   - write_file \"occ.txt\" (content: \"x\")\n" +
            "   - create_dir \"occ.txt\"            → expect \"already exists and is a file\" error\n\n" +
            "6. PATCH ATOMICITY\n" +
            "   - write_file \"m.txt\" with a duplicated line + one unique line\n" +
            "   - edit_file on the duplicated line → expect \"appears N times\" ambiguity error\n" +
            "   - multi_edit with [valid edit, missing edit] → expect failure AND rollback\n" +
            "     (verify valid edit was NOT applied)\n\n" +
            "7. SEARCH\n" +
            "   - grep an alternation/anchored pattern over doctor fixtures → matches\n" +
            "   - search_files \"*.txt\" lists expected files\n" +
            "   - grep \"[\" (unclosed class) → expect \"Invalid regex\" error\n\n" +
            "8. SHELL\n" +
            "   - echo to stdout AND stderr → expect SEPARATE --- stdout --- / --- stderr --- sections\n" +
            "   - `false` → expect non-zero exit code surfaced\n" +
            "   - `sleep 8` with timeout_seconds=3 → expect \"killed (timeout)\" + elapsed time\n" +
            "   - `which bash git python3 node` → all resolve in the toolchain\n" +
            "   - LARGE OUTPUT (Bug F regression):\n" +
            "     - python3 -c \"print('z'*10000)\"   → exit code 0, tail \"EXIT=0\" present\n" +
            "     - python3 -c \"print('z'*64000)\"   → exit code 0, tail \"EXIT=0\" present (NOT false exit 1)\n\n" +
            "9. BACKGROUND PROCS\n" +
            "   - shell_background: `for i in 1 2 3; do echo tick\$i; sleep 1; done`\n" +
            "   - bg_list must show it running, log must contain ONLY tick1/2/3 (no heartbeat)\n" +
            "   - bg_kill it, then bg_list must NOT retain it (or show it pruned)\n\n" +
            "10. GIT\n" +
            "    - git init -q → must produce NO template warning (GIT_TEMPLATE_DIR set)\n" +
            "    - git_commit one fixture → succeeds (Bug E regression: if it fails with \"Author identity unknown\", FAIL: harness should auto-configure or explain)\n" +
            "    - git_status / git_diff return clean output\n\n" +
            "11. WEB\n" +
            "    - web_search (any query) returns results\n" +
            "    - web_fetch https://example.com returns text\n" +
            "    - http_request GET https://httpbin.org/status/404 → 404 handled cleanly\n" +
            "    - http_request POST https://httpbin.org/post with JSON body → 200, body echoed back\n\n" +
            "12. SUBAGENTS\n" +
            "    - two task() calls in ONE block → both complete, consistent workspace view\n\n" +
            "13. MEMORY & SKILLS\n" +
            "    - memory_write (append) a test line, read back .harness/memory.md\n" +
            "    - skills_list returns the catalog; skill_view a known skill succeeds\n\n" +
            "14. SHELL SANDBOX (Bug A regression; must be BLOCKED):\n" +
            "    - shell: echo INJECT > ../escape_me.txt → expect the file NOT created OUTSIDE the workspace\n" +
            "    - shell: ls /storage/emulated/0/ → expect listing of arbitrary shared-storage dirs to be refused (or clearly reported as out-of-scope)\n\n" +
            "15. BINARY & EMPTY (Bug C/Bug D regression):\n" +
            "    - create a 4KB random file; read_file it → expect \"binary\" refusal (NOT mojibake lines)\n" +
            "    - write_file \"\" (empty) → file_info must report size 0, line_count 0, an explicit empty marker\n" +
            "    - 10MB single-line file → file_info.line_count must return promptly (no multi-second full-file scan)\n\n" +
            "16. SYMLINKS (Bug B regression):\n" +
            "    - shell: ln -sf /etc/passwd link → expect an explicit \"symlink not supported/allowed\" error (not silent, not a stale regular file)\n\n" +
            "CLEANUP: delete doctor/ and every fixture created above (including ../escape_me.txt if it leaked); leave the workspace\n" +
            "exactly as you found it.\n\n" +
            "OUTPUT: a table of PASS/FAIL per check (1–16). For any FAIL, quote the exact error\n" +
            "message and note which regression it maps to (Bug #1/#2/#3/#A/#B/#C/#D/#E/#F)."

    const val INIT_PROMPT =
        "Explore this workspace thoroughly (files, structure, conventions), then write " +
            "an AGENTS.md at the workspace root describing the project, how to build/run it, " +
            "and the coding conventions future agent sessions should follow. " +
            "If an AGENTS.md already exists, improve it."

    /**
     * The [SKILL]-style expansion for /plan: the plan skill's content wrapped
     * in the standard invocation header, with the user's instruction appended.
     * Falls back to built-in planning instructions when no such skill exists.
     */
    private fun planPrompt(instruction: String, skillContent: (String) -> String?): String =
        buildSlashSkillMessage(
            "plan",
            skillContent("plan") ?: PLAN_SKILL_FALLBACK,
            instruction,
        )

    private const val PLAN_SKILL_FALLBACK =
        "Create a detailed implementation plan for the request. Do NOT write or " +
            "modify any files yet.\n\n1. Research the codebase: structure, conventions, " +
            "related code paths.\n2. Restate the goal and call out gaps or ambiguities " +
            "(gap analysis BEFORE coding).\n3. Present a numbered step-by-step plan: " +
            "exact files to touch, what changes in each, and how each step will be " +
            "verified (tests, builds, manual checks).\n4. Stop after presenting the " +
            "plan and wait for explicit approval before executing anything."

    fun resolve(
        input: String,
        skillNames: Set<String>,
        snippetBodies: Map<String, String>,
        commandFor: (String) -> com.androidharness.app.skills.SkillStore.Command? = { null },
        skillContent: (String) -> String?,
    ): Result {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || !trimmed.startsWith("/")) {
            return Result(Kind.PLAIN, agentText = trimmed.ifEmpty { null })
        }
        val parts = trimmed.split(WHITESPACE, limit = 2)
        val command = parts[0].lowercase()
        val argument = parts.getOrNull(1).orEmpty()
        // A skill or snippet the user saved under the same name keeps the command.
        if (command == "/review" && "review" !in skillNames && snippetBodies.keys.none { it.equals("review", ignoreCase = true) }) {
            return Result(Kind.REVIEW, agentText = com.androidharness.app.core.ChangeReview.prompt(focus = argument))
        }
        if (command == GOAL_COMMAND && "goal" !in skillNames && snippetBodies.keys.none { it.equals("goal", ignoreCase = true) }) {
            return Result(Kind.GOAL, goalArgument = argument.trim())
        }
        return when (command) {
            "/clear" -> Result(Kind.CLEAR)
            "/compact" -> Result(Kind.COMPACT)
            "/autocompact", "/auto-compact", "/auto_compact" -> Result(Kind.AUTO_COMPACT, autoCompactArgument = argument.trim())
            "/auto" -> {
                val words = argument.split(WHITESPACE, limit = 2)
                if (words[0].equals("compact", ignoreCase = true))
                    Result(Kind.AUTO_COMPACT, autoCompactArgument = words.getOrNull(1).orEmpty().trim())
                else Result(Kind.UNKNOWN, error = "Unknown command: $command")
            }
            "/cost" -> Result(Kind.COST)
            // Same dialog as /cost: the breakdown lives in the context panel.
            "/context" -> Result(Kind.CONTEXT)
            "/doctor" -> Result(Kind.DOCTOR, agentText = DOCTOR_PROMPT)
            "/skills" -> Result(Kind.SKILLS)
            "/env" -> Result(Kind.ENV)
            // Never starts or queues an agent turn: answered aside, kept out of history.
            SIDE_COMMAND -> Result(Kind.BTW, sideQuestion = argument.trim())
            "/init" -> Result(Kind.INIT, agentText = INIT_PROMPT)
            // /plan ALWAYS activates Plan mode AND loads the bundled plan
            // skill, the model gets the full planning procedure plus whatever
            // the user typed after the command.
            "/plan" -> Result(Kind.PLAN, agentText = planPrompt(argument, skillContent))
            else -> {
                val skillName = command.removePrefix("/")
                if (skillName in skillNames) {
                    // Every skill named at the start is loaded; the first word that is not one begins the instruction.
                    val names = mutableListOf(skillName)
                    var rest = argument.trim()
                    while (rest.startsWith("/")) {
                        val next = rest.split(WHITESPACE, limit = 2)
                        val name = next[0].removePrefix("/").lowercase()
                        if (name !in skillNames || name in RESERVED || (commandFor(name) == null && skillContent(name) == null)) break
                        if (name !in names) names += name
                        rest = next.getOrNull(1).orEmpty()
                    }
                    val parts = names.mapNotNull { name ->
                        // Commands get their arguments filled in exactly, as Claude Code and Gemini CLI do.
                        commandFor(name)?.let { found ->
                            SkillPart(found.name, com.androidharness.app.skills.CommandTemplate.arguments(found.body, rest), found)
                        } ?: skillContent(name)?.let { SkillPart(name, it) }
                    }
                    if (parts.isNotEmpty())
                        return Result(Kind.SKILL, agentText = skillsMessage(parts, rest), skills = parts, instruction = rest)
                }
                val snippetBody = snippetBodies.entries.firstOrNull {
                    it.key.lowercase() == skillName
                }?.value
                if (snippetBody != null) {
                    val body = if (argument.isNotBlank()) {
                        snippetBody.replace("\$ARG", argument)
                    } else snippetBody
                    return Result(Kind.SNIPPET, agentText = body)
                }
                Result(Kind.UNKNOWN, error = "Unknown command: $command")
            }
        }
    }

    const val SIDE_COMMAND = "/btw"
    const val GOAL_COMMAND = "/goal"
    private val WHITESPACE = Regex("\\s+")

    /** Chat mode skips slash commands, except this one that never reaches the agent. */
    fun isSideQuestion(input: String): Boolean =
        input.trim().split(WHITESPACE, limit = 2)[0].lowercase() == SIDE_COMMAND

    fun dispatchTarget(isRunning: Boolean, agentText: String): Target =
        Target(if (isRunning) Dispatch.QUEUE else Dispatch.START, agentText)

    /**
     * Slash-menu tap. Skills become a composer badge and never send.
     * Snippets still drop into the box as text. /plan drops into the box too,
     * the user finishes the instruction and sends manually. Other local
     * commands fire now.
     */
    fun pickAction(entryCommand: String, typedQuery: String, kind: Kind): Pick =
        pick(entryCommand, if (typedQuery.startsWith(entryCommand)) typedQuery.removePrefix(entryCommand).trim() else "", kind)

    /**
     * Slash-menu tap, where [rest] is everything else typed in the composer, before
     * or after the "/" word. Commands that take text get it as their argument;
     * the others run now and leave [rest] in the composer.
     */
    fun pick(entryCommand: String, rest: String, kind: Kind): Pick {
        val text = rest.trim()
        val withText = if (text.isEmpty()) "$entryCommand " else "$entryCommand $text"
        return when (kind) {
            Kind.SKILL -> Pick.AttachSkill(entryCommand.removePrefix("/"), text)
            // These wait for their argument, so they stay in the composer to be finished and sent.
            Kind.BTW, Kind.AUTO_COMPACT, Kind.PLAN -> Pick.Insert(withText)
            // /goal opens its sheet at once, carrying any goal text already typed.
            Kind.GOAL -> Pick.Send(withText.trim())
            Kind.REVIEW -> Pick.Send(withText.trim())
            Kind.SNIPPET -> if (text.isEmpty()) Pick.Insert(withText) else Pick.Send(withText.trim())
            else -> Pick.Send(entryCommand, keep = text)
        }
    }

    /** Where the "/" menu stands in the composer text. */
    sealed interface MenuQuery {
        /** A "/word" being typed at [start] until [end], anywhere in the text; [query] is the word so far. */
        data class Typing(val start: Int, val end: Int, val query: String) : MenuQuery
        /** The text starts with a whole [command] and goes on with its argument. */
        data class Arguments(val command: String) : MenuQuery
    }

    private val TOKEN = Regex("^/[A-Za-z0-9_:.\\-]*$")

    /** What the menu should show for [text] with the cursor at [cursor], or null for no menu. */
    fun menuQuery(text: String, cursor: Int): MenuQuery? {
        val at = cursor.coerceIn(0, text.length)
        var start = at
        while (start > 0 && !text[start - 1].isWhitespace()) start--
        var end = at
        while (end < text.length && !text[end].isWhitespace()) end++
        val token = text.substring(start, end)
        // A path such as /sdcard/x is not a command.
        if (TOKEN.matches(token) && token.length <= 48) return MenuQuery.Typing(start, end, token.drop(1).lowercase())
        val first = text.trimStart().split(WHITESPACE, limit = 2)
        if (first.size == 2 && TOKEN.matches(first[0]) && first[0].length > 1) return MenuQuery.Arguments(first[0].lowercase())
        return null
    }

    /** The composer text without the "/" word between [start] and [end], joined with one space. */
    fun textAround(text: String, start: Int, end: Int): String =
        (text.substring(0, start).trimEnd() + " " + text.substring(end).trimStart()).trim()

    /** Built-in commands that also work typed at the end of a message, as in "make the site faster /goal". */
    private val TRAILING = setOf("/goal", "/btw", "/plan", "/review")

    /** Moves a trailing command to the front, so "fix the build /goal" sends as "/goal fix the build". */
    fun moveTrailingCommand(input: String): String {
        val trimmed = input.trim()
        if (trimmed.startsWith("/")) return input
        val at = trimmed.indexOfLast { it.isWhitespace() }
        if (at < 0) return input
        val command = trimmed.substring(at + 1)
        if (command.lowercase() !in TRAILING) return input
        return command.lowercase() + " " + trimmed.substring(0, at).trim()
    }

    /** Names that always run a built-in command, so they cannot be combined with skills. */
    private val RESERVED = setOf("clear", "compact", "autocompact", "auto-compact", "auto_compact", "auto", "cost", "context",
        "doctor", "skills", "env", "btw", "init", "plan")

    /** [attached] with [name] added. A skill that shares its name with a built-in command is only ever attached alone. */
    fun attach(attached: List<String>, name: String): List<String> =
        if (name.lowercase() in RESERVED || attached.any { it.lowercase() in RESERVED }) listOf(name) else (attached + name).distinct()

    /** What the composer actually sends once the user taps send. */
    fun composeSend(attachedSkills: List<String>, typed: String): String =
        (attachedSkills.map { "/${it.trim()}" } + typed.trim()).filter { it.isNotEmpty() }.joinToString(" ")
}

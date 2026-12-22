package com.androidharness.app.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SlashCommandsTest {
    @Test fun `auto compact aliases stay local and preserve the full amount`() {
        for (command in listOf("/autocompact", "/auto-compact", "/auto_compact", "/auto compact")) {
            val result = resolve("$command 1 million")
            assertEquals(SlashCommands.Kind.AUTO_COMPACT, result.kind)
            assertEquals("1 million", result.autoCompactArgument)
            assertFalse(result.startsAgent)
            assertNull(result.agentText)
        }
        assertEquals("", resolve("/autocompact").autoCompactArgument)
        assertEquals("default", resolve("/autocompact default").autoCompactArgument)
    }

    @Test fun `picking auto compact leaves the composer ready for a threshold`() {
        assertEquals(SlashCommands.Pick.Insert("/autocompact "), SlashCommands.pickAction(
            "/autocompact", "/auto", SlashCommands.Kind.AUTO_COMPACT))
    }


    private val skills = setOf("git", "systematic-debugging")
    private val snippets = mapOf("review" to "Review this: \$ARG")

    private fun resolve(input: String) = SlashCommands.resolve(
        input = input,
        skillNames = skills,
        snippetBodies = snippets,
        skillContent = { name -> if (name in skills) "# $name\nDo the work." else null },
    )

    @Test
    fun `local commands never start an agent turn`() {
        for (cmd in listOf("/clear", "/compact", "/cost", "/context", "/skills", "/env")) {
            val result = resolve(cmd)
            assertNull("$cmd should stay local", result.agentText)
            assertFalse(result.startsAgent)
        }
        assertEquals(SlashCommands.Kind.COST, resolve("/cost").kind)
        assertEquals(SlashCommands.Kind.CONTEXT, resolve("/context").kind)
        assertEquals(SlashCommands.Kind.SKILLS, resolve("/skills").kind)
        assertEquals(SlashCommands.Kind.ENV, resolve("/env").kind)
    }

    @Test
    fun `init expands to the workspace prompt`() {
        val result = resolve("/init")
        assertEquals(SlashCommands.Kind.INIT, result.kind)
        assertTrue(result.startsAgent)
        assertTrue(result.agentText!!.contains("AGENTS.md"))
    }

    @Test
    fun `doctor expands to the harness self-test battery prompt`() {
        val result = resolve("/doctor")
        assertEquals(SlashCommands.Kind.DOCTOR, result.kind)
        assertTrue(result.startsAgent)
        assertTrue(result.agentText!!.contains("Harness Doctor"))
        assertTrue(result.agentText!!.contains("FILE CRUD & UNICODE"))
        assertTrue(result.agentText!!.contains("SANDBOX BOUNDARIES"))
    }

    @Test
    fun `skill with instruction expands instead of queuing the raw slash text`() {
        val result = resolve("/git commit this")
        assertEquals(SlashCommands.Kind.SKILL, result.kind)
        assertTrue(result.startsAgent)
        assertTrue(result.agentText!!.contains("invoked the \"git\" skill"))
        assertTrue(result.agentText!!.contains("commit this"))
        assertFalse(result.agentText!!.startsWith("/git"))
    }

    @Test
    fun `snippet substitutes the argument`() {
        val result = resolve("/review the login flow")
        assertEquals(SlashCommands.Kind.SNIPPET, result.kind)
        assertEquals("Review this: the login flow", result.agentText)
    }

    @Test
    fun `unknown command is an error and does not start a run`() {
        val result = resolve("/nope")
        assertEquals(SlashCommands.Kind.UNKNOWN, result.kind)
        assertNull(result.agentText)
        assertTrue(result.error!!.contains("/nope"))
    }

    @Test
    fun `running agent queues expanded skill text instead of cancelling`() {
        val expanded = resolve("/git fix crash").agentText!!
        val target = SlashCommands.dispatchTarget(isRunning = true, agentText = expanded)
        assertEquals(SlashCommands.Dispatch.QUEUE, target.mode)
        assertEquals(expanded, target.text)
    }

    @Test
    fun `idle agent starts a new run with expanded text`() {
        val expanded = resolve("/init").agentText!!
        val target = SlashCommands.dispatchTarget(isRunning = false, agentText = expanded)
        assertEquals(SlashCommands.Dispatch.START, target.mode)
        assertEquals(expanded, target.text)
    }

    @Test
    fun `picking a bare skill attaches a badge instead of sending`() {
        val action = SlashCommands.pickAction(
            entryCommand = "/git",
            typedQuery = "/git",
            kind = SlashCommands.Kind.SKILL,
        )
        assertEquals(SlashCommands.Pick.AttachSkill("git", ""), action)
    }

    @Test
    fun `picking a skill after typing an instruction keeps the leftover in the box`() {
        val action = SlashCommands.pickAction(
            entryCommand = "/git",
            typedQuery = "/git fix the crash",
            kind = SlashCommands.Kind.SKILL,
        )
        assertEquals(SlashCommands.Pick.AttachSkill("git", "fix the crash"), action)
    }

    @Test
    fun `picking a skill from a partial query attaches the full name`() {
        val action = SlashCommands.pickAction(
            entryCommand = "/git",
            typedQuery = "/g",
            kind = SlashCommands.Kind.SKILL,
        )
        assertEquals(SlashCommands.Pick.AttachSkill("git", ""), action)
    }

    @Test
    fun `send payload prefixes the attached skill and keeps the typed note`() {
        assertEquals("/git", SlashCommands.composeSend(listOf("git"), ""))
        assertEquals("/git fix the crash", SlashCommands.composeSend(listOf("git"), "fix the crash"))
        assertEquals("hello", SlashCommands.composeSend(emptyList(), "hello"))
    }

    @Test
    fun `several skills load in order with the instruction once`() {
        val sent = SlashCommands.composeSend(listOf("git", "systematic-debugging"), "fix the login")
        assertEquals("/git /systematic-debugging fix the login", sent)
        val result = resolve(sent)
        assertEquals(SlashCommands.Kind.SKILL, result.kind)
        assertEquals(listOf("git", "systematic-debugging"), result.skills.map { it.name })
        val text = result.agentText!!
        assertTrue(text.indexOf("# git") in 0 until text.indexOf("# systematic-debugging"))
        assertEquals(1, Regex("fix the login").findAll(text).count())
        assertEquals(listOf("git", "systematic-debugging"), com.androidharness.app.skills.slashInvokedSkillNames(text))
        assertEquals("fix the login", com.androidharness.app.skills.slashSkillInstruction(text))
        val bare = resolve("/git\n/git /Systematic-Debugging").agentText!!
        assertEquals(listOf("git", "systematic-debugging"), com.androidharness.app.skills.slashInvokedSkillNames(bare))
        assertEquals("", com.androidharness.app.skills.slashSkillInstruction(bare))
    }

    @Test
    fun `only skill names at the start are loaded`() {
        for (note in listOf("/sdcard/x is full", "/nope then stop", "/plan the work", "see /systematic-debugging")) {
            val result = resolve("/git $note")
            assertEquals(note, listOf("git"), result.skills.map { it.name })
            assertEquals(note, result.instruction)
        }
        assertEquals(SlashCommands.Kind.PLAN, resolve("/plan /git ship it").kind)
    }

    @Test
    fun `each command among skills gets the typed text as its argument`() {
        val command = com.androidharness.app.skills.SkillStore.Command("ship", emptyMap(), "Ship \$ARGUMENTS now", null)
        fun run(input: String) = SlashCommands.resolve(input, setOf("git", "ship"), emptyMap(),
            commandFor = { if (it == "ship") command else null }) { "# $it" }
        val both = run("/git /ship v2")
        assertEquals(listOf(null, command), both.skills.map { it.command })
        assertEquals("Ship v2 now", both.skills[1].text)
        assertTrue(both.agentText!!.contains("Ship v2 now"))
        val alone = run("/ship v2")
        assertEquals("", com.androidharness.app.skills.slashSkillInstruction(alone.agentText!!))
    }

    @Test
    fun `attaching skips repeats and keeps built-in names alone`() {
        assertEquals(listOf("git", "b"), SlashCommands.attach(SlashCommands.attach(listOf("git"), "b"), "git"))
        assertEquals(listOf("plan"), SlashCommands.attach(listOf("git"), "plan"))
        assertEquals(listOf("git"), SlashCommands.attach(listOf("plan"), "git"))
    }

    @Test
    fun `picking a local command sends immediately`() {
        val action = SlashCommands.pickAction(
            entryCommand = "/cost",
            typedQuery = "/co",
            kind = SlashCommands.Kind.COST,
        )
        assertEquals(SlashCommands.Pick.Send("/cost"), action)
    }

    @Test
    fun `plan expands to the plan skill invocation`() {
        val result = resolve("/plan add offline mode")
        assertEquals(SlashCommands.Kind.PLAN, result.kind)
        assertTrue(result.startsAgent)
        // Standard skill-invocation header with the plan skill loaded…
        assertTrue(result.agentText!!.contains("invoked the \"plan\" skill"))
        // …plus the user's instruction appended.
        assertTrue(result.agentText!!.contains("add offline mode"))
    }

    @Test
    fun `plan falls back to built-in instructions without a plan skill`() {
        val result = resolve("/plan")  // "plan" not in the fake skill set
        assertTrue(result.startsAgent)
        assertTrue(result.agentText!!.contains("invoked the \"plan\" skill"))
        assertTrue(result.agentText!!.contains("implementation plan"))
    }

    @Test
    fun `plan uses the real skill content when one exists`() {
        val custom = SlashCommands.resolve(
            input = "/plan ship it",
            skillNames = setOf("git", "systematic-debugging", "plan"),
            snippetBodies = snippets,
            skillContent = { name -> if (name == "plan") "# CUSTOM PLAN PROCEDURE" else null },
        )
        assertTrue(custom.agentText!!.contains("CUSTOM PLAN PROCEDURE"))
        assertTrue(custom.agentText!!.contains("ship it"))
    }

    @Test
    fun `btw stays local and carries the side question`() {
        val result = resolve("/btw why did it pick Room?")
        assertEquals(SlashCommands.Kind.BTW, result.kind)
        assertFalse(result.startsAgent)
        assertEquals("why did it pick Room?", result.sideQuestion)
        assertEquals("", resolve("/btw").sideQuestion)
    }

    @Test
    fun `btw is recognised on any whitespace and in any case`() {
        assertTrue(SlashCommands.isSideQuestion("/btw what changed"))
        assertTrue(SlashCommands.isSideQuestion("  /BTW\nwhat changed"))
        assertTrue(SlashCommands.isSideQuestion("/btw"))
        assertFalse(SlashCommands.isSideQuestion("/btwx"))
        assertFalse(SlashCommands.isSideQuestion("btw what changed"))
        assertEquals("multi\nline", resolve("/btw\nmulti\nline").sideQuestion)
    }

    @Test
    fun `picking btw waits for the question`() {
        assertEquals(SlashCommands.Pick.Insert("/btw "), SlashCommands.pickAction("/btw", "/bt", SlashCommands.Kind.BTW))
    }

    @Test
    fun `review expands to the read-only review prompt and keeps the focus`() {
        val plain = SlashCommands.resolve("/review", emptySet(), emptyMap()) { null }
        assertEquals(SlashCommands.Kind.REVIEW, plain.kind)
        assertTrue(plain.startsAgent)
        assertTrue(plain.agentText!!.contains("read-only"))
        val focused = SlashCommands.resolve("/review the login flow", emptySet(), emptyMap()) { null }
        assertTrue(focused.agentText!!.contains("Focus the review on: the login flow"))
    }

    @Test
    fun `a saved review snippet or skill keeps the command`() {
        assertEquals(SlashCommands.Kind.SNIPPET, resolve("/review").kind)
        val withSkill = SlashCommands.resolve("/review", setOf("review"), emptyMap()) { "# review\nDo it." }
        assertEquals(SlashCommands.Kind.SKILL, withSkill.kind)
    }

    @Test
    fun `picking review sends it right away`() {
        assertEquals(SlashCommands.Pick.Send("/review"), SlashCommands.pickAction("/review", "/rev", SlashCommands.Kind.REVIEW))
    }

    @Test fun `goal stays local until the view model sends its kickoff`() {
        val result = resolve("/goal  all tests pass ")
        assertEquals(SlashCommands.Kind.GOAL, result.kind)
        assertEquals("all tests pass", result.goalArgument)
        assertFalse(result.startsAgent)
        assertEquals("", resolve("/goal").goalArgument)
        assertEquals(SlashCommands.Pick.Send("/goal"), SlashCommands.pickAction("/goal", "/go", SlashCommands.Kind.GOAL))
        assertEquals(SlashCommands.Pick.Send("/goal ship it"), SlashCommands.pickAction("/goal", "/goal  ship it ", SlashCommands.Kind.GOAL))
    }

    @Test fun `a saved goal skill keeps the goal command`() {
        val result = SlashCommands.resolve("/goal x", setOf("goal"), emptyMap(), skillContent = { "# goal\nMine." })
        assertEquals(SlashCommands.Kind.SKILL, result.kind)
    }

    @Test fun `the menu follows the slash word under the cursor anywhere in the text`() {
        val text = "keep improving the site /go"
        assertEquals(SlashCommands.MenuQuery.Typing(24, 27, "go"), SlashCommands.menuQuery(text, text.length))
        assertEquals(SlashCommands.MenuQuery.Typing(0, 1, ""), SlashCommands.menuQuery("/", 1))
        // Cursor inside the word still finds all of it.
        assertEquals(SlashCommands.MenuQuery.Typing(0, 5, "goal"), SlashCommands.menuQuery("/goal", 2))
        // Plain words and paths open nothing.
        assertNull(SlashCommands.menuQuery("hello there", 5))
        assertNull(SlashCommands.menuQuery("look in /sdcard/Download", 24))
    }

    @Test fun `typing an argument after a command shows its usage instead of no matches`() {
        assertEquals(SlashCommands.MenuQuery.Arguments("/autocompact"), SlashCommands.menuQuery("/autocompact 350K", 17))
        assertEquals(SlashCommands.MenuQuery.Arguments("/btw"), SlashCommands.menuQuery("/btw ", 5))
        assertEquals(SlashCommands.MenuQuery.Arguments("/clear"), SlashCommands.menuQuery("/Clear now", 10))
    }

    @Test fun `picking a command keeps the words typed around it`() {
        val text = "keep improving the site /go and ship it"
        val rest = SlashCommands.textAround(text, 24, 27)
        assertEquals("keep improving the site and ship it", rest)
        assertEquals(SlashCommands.Pick.Send("/goal keep improving the site and ship it"), SlashCommands.pick("/goal", rest, SlashCommands.Kind.GOAL))
        assertEquals(SlashCommands.Pick.Insert("/btw why is it slow"), SlashCommands.pick("/btw", "why is it slow", SlashCommands.Kind.BTW))
        assertEquals(SlashCommands.Pick.AttachSkill("git", "fix it"), SlashCommands.pick("/git", "fix it", SlashCommands.Kind.SKILL))
        // A command that takes no text runs and leaves the words in the composer.
        assertEquals(SlashCommands.Pick.Send("/cost", keep = "draft"), SlashCommands.pick("/cost", "draft", SlashCommands.Kind.COST))
        assertEquals(SlashCommands.Pick.Send("/review the parser"), SlashCommands.pick("/review", "the parser", SlashCommands.Kind.REVIEW))
    }

    @Test fun `a command at the end of a message moves to the front`() {
        assertEquals("/goal keep improving the site", SlashCommands.moveTrailingCommand("keep improving the site /goal"))
        assertEquals("/btw why", SlashCommands.moveTrailingCommand("why /BTW "))
        assertEquals("look at /cost", SlashCommands.moveTrailingCommand("look at /cost"))
        assertEquals("/goal x", SlashCommands.moveTrailingCommand("/goal x"))
        assertEquals("/goal", SlashCommands.moveTrailingCommand("/goal"))
        assertEquals("use the /goal command", SlashCommands.moveTrailingCommand("use the /goal command"))
        assertEquals(SlashCommands.Kind.GOAL, resolve(SlashCommands.moveTrailingCommand("ship it /goal")).kind)
    }
}

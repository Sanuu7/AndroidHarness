package com.androidharness.app.agent

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectAnalysisTest {
    private val goal = GoalState("Build a notes app", turns = 2, turnLimit = 10, keepImproving = true, analyzeProject = true)
    private val improve = GoalVerdict.Outcome.IMPROVE

    @Test fun `it runs once, after the goal is reached and the user's list is used up`() {
        assertTrue(ProjectAnalysis.due(goal, improve))
        assertFalse(ProjectAnalysis.due(goal, GoalVerdict.Outcome.CONTINUE))
        assertFalse(ProjectAnalysis.due(goal, GoalVerdict.Outcome.MET))
        assertFalse(ProjectAnalysis.due(goal.copy(improveQueue = listOf("Mine")), improve))
        assertFalse(ProjectAnalysis.due(goal.copy(analyzeProject = false), improve))
        assertFalse(ProjectAnalysis.due(goal.copy(analysis = GoalAnalysis(1)), improve))
        assertFalse("No turn is left to use the list", ProjectAnalysis.due(goal.copy(turns = 9), improve))
    }

    @Test fun `answers parse into one line per improvement`() {
        val reply = "Here you go:\n```json\n{\"summary\":\"Solid.\\nSearch is slow.\",\"improvements\":[\"Main.kt loses text\\non rotation\",\" \",\"- Add an empty state\",\"add an empty state\",7]}\n```"
        val result = ProjectAnalysis.parse(reply, atTurn = 3, limit = 5)!!
        assertEquals(listOf("Main.kt loses text on rotation", "Add an empty state", "7"), result.items)
        assertEquals(GoalAnalysis(3, "Solid. Search is slow.", 3), result.analysis)
        assertEquals("The sheet's editor reads the list back unchanged", result.items, GoalJudge.improvementList(result.items.joinToString("\n")))
    }

    @Test fun `the list never has more items than turns and an empty one is an answer`() {
        val many = """{"improvements":[${(1..30).joinToString { "\"Fix $it\"" }}]}"""
        assertEquals(4, ProjectAnalysis.parse(many, 1, 4)!!.items.size)
        assertEquals(ProjectAnalysis.MAX_ITEMS, ProjectAnalysis.parse(many, 1, 99)!!.items.size)
        assertEquals(0, ProjectAnalysis.parse("""{"summary":"Good.","improvements":[]}""", 1, 4)!!.analysis.found)
        assertNull(ProjectAnalysis.parse("I could not find anything.", 1, 4))
        assertNull(ProjectAnalysis.parse("""{"summary":"No list"}""", 1, 4))
    }

    @Test fun `the result joins the goal's list behind what the user added meanwhile`() {
        val result = ProjectAnalysis.Result(GoalAnalysis(3, "Good.", 2), listOf("A", "B"))
        assertEquals(listOf("Mine", "A", "B"), goal.copy(improveQueue = listOf("Mine")).withAnalysis(result).improveQueue)
        assertFalse(goal.withAnalysis(result).pendingAnalysis)
        assertSame(goal, goal.withAnalysis(null))
        val off = goal.copy(analyzeProject = false)
        assertSame("Switched off while it ran", off, off.withAnalysis(result))
    }

    @Test fun `the prompt carries the goal, the focus and the limit`() {
        val prompt = ProjectAnalysis.prompt("Build a notes app", listOf("Speed", "Bugs"), 6)
        assertTrue(prompt.contains("Build a notes app"))
        assertTrue(prompt.contains("only in these areas: Speed, Bugs."))
        assertTrue(prompt.contains("at most 6"))
        assertFalse(ProjectAnalysis.prompt("g", emptyList(), 6).contains("only in these areas"))
    }

    @Test fun `goals saved before the analysis load with it off and new ones round trip`() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val old = json.decodeFromString<TaskRecord>("""{"goal":{"text":"g","keepImproving":true,"setAt":1}}""").goal!!
        assertFalse(old.analyzeProject); assertNull(old.analysis)
        val saved = TaskRecord(goal = goal.copy(analysis = GoalAnalysis(3, "Good.", 2)))
        assertEquals(saved.goal, json.decodeFromString<TaskRecord>(json.encodeToString(TaskRecord.serializer(), saved)).goal)
    }
}

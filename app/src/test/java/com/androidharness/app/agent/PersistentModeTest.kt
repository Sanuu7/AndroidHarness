package com.androidharness.app.agent

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersistentModeTest {
    @Test fun `an enabled new task becomes a goal for any model`() {
        val goal = PersistentMode.goalFor("fix the failing tests", existing = null, enabled = true, eligible = true)
        assertNotNull(goal)
        assertEquals("fix the failing tests", goal!!.text)
        assertEquals(GoalState.Status.ACTIVE, goal.status)
        assertEquals(GoalJudge.MAX_TURN_LIMIT, goal.turnLimit)
        assertEquals(0, goal.turns)
        assertTrue("a new task replaces it next time", goal.auto)
    }

    @Test fun `persistent mode off or an ineligible run starts nothing`() {
        assertNull(PersistentMode.goalFor("fix it", null, enabled = false, eligible = true))
        assertNull(PersistentMode.goalFor("fix it", null, enabled = true, eligible = false))
        assertNull(PersistentMode.goalFor("   ", null, enabled = true, eligible = true))
    }

    @Test fun `only fresh code act user tasks are eligible`() {
        assertTrue(PersistentMode.isEligible(false, false, false, null, isChat = false, isActMode = true))
        assertFalse(PersistentMode.isEligible(true, false, false, null, isChat = false, isActMode = true))
        assertFalse(PersistentMode.isEligible(false, true, false, null, isChat = false, isActMode = true))
        assertFalse(PersistentMode.isEligible(false, false, true, null, isChat = false, isActMode = true))
        assertFalse(PersistentMode.isEligible(false, false, false, "automation-1", isChat = false, isActMode = true))
        assertFalse(PersistentMode.isEligible(false, false, false, null, isChat = true, isActMode = true))
        assertFalse(PersistentMode.isEligible(false, false, false, null, isChat = false, isActMode = false))
    }

    @Test fun `the auto flag survives persistence so a restored task still tells manual goals apart`() {
        val json = Json { encodeDefaults = true }
        val encoded = json.encodeToString(GoalState.serializer(), GoalState("task", auto = true))
        assertTrue(json.decodeFromString(GoalState.serializer(), encoded).auto)
        assertFalse(json.decodeFromString(GoalState.serializer(), "{\"text\":\"manual\"}").auto)
    }

    @Test fun `a goal the user set is never replaced`() {
        assertFalse(GoalState("my own goal").auto)
        val manual = GoalState("my own goal")
        for (status in GoalState.Status.entries) {
            assertNull(PersistentMode.goalFor("other task", manual.copy(status = status), enabled = true, eligible = true))
        }
    }

    @Test fun `a task persistent mode started is replaced by the next task, unless it waits for the user`() {
        val earlier = GoalState("old task", auto = true)
        for (status in listOf(GoalState.Status.ACTIVE, GoalState.Status.MET, GoalState.Status.LIMIT, GoalState.Status.PAUSED)) {
            val next = PersistentMode.goalFor("new task", earlier.copy(status = status), enabled = true, eligible = true)
            assertEquals("status $status", "new task", next?.text)
            assertEquals(GoalState.Status.ACTIVE, next?.status)
        }
        // A reply to a task that asked the user something stays the same goal.
        assertNull(PersistentMode.goalFor("here is the answer", earlier.copy(status = GoalState.Status.BLOCKED),
            enabled = true, eligible = true))
    }

    @Test fun `a goal resume or continuation message keeps that goal`() {
        val earlier = GoalState("old task", auto = true)
        val resumed = GoalJudge.resume("old task")
        assertNull(PersistentMode.goalFor(resumed, earlier.copy(status = GoalState.Status.PAUSED), enabled = true, eligible = true))
        val continuation = GoalJudge.continuation(GoalState("old task", turns = 1),
            GoalVerdict(GoalVerdict.Outcome.CONTINUE, "Tests fail.", "Fix the tests."))
        assertNull(PersistentMode.goalFor(continuation, earlier.copy(status = GoalState.Status.PAUSED), enabled = true, eligible = true))
    }

    @Test fun `a goal kickoff gives the goal it wraps and long prompts are cut`() {
        val kickoff = GoalJudge.kickoff(" all tests pass ", "./gradlew test")
        assertEquals("all tests pass", PersistentMode.goalFor(kickoff, null, enabled = true, eligible = true)?.text)
        assertEquals(GoalJudge.MAX_GOAL_CHARS, PersistentMode.goalText("y".repeat(9_000))?.length)
        assertNull(PersistentMode.goalText("\n \n"))
    }
}

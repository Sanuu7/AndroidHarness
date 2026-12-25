package com.androidharness.app.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TodoPromptTest {

    @Test
    fun `empty list produces nothing`() {
        assertEquals("", TodoPrompt.format(emptyList()))
    }

    @Test
    fun `live todos are injected with status`() {
        val text = TodoPrompt.format(
            listOf(
                TodoItem("Fix ignore walk", TodoItem.Status.IN_PROGRESS),
                TodoItem("Install APK", TodoItem.Status.PENDING),
            ),
        )
        assertTrue(text.contains("Current task list"))
        assertTrue(text.contains("[in_progress] Fix ignore walk"))
        assertTrue(text.contains("[pending] Install APK"))
    }

    @Test
    fun `the rendered list never contains a round counter`() {
        val items = listOf(TodoItem("Check changes", TodoItem.Status.IN_PROGRESS), TodoItem("Test"))
        val text = TodoPrompt.format(items)
        assertFalse(text.contains("Progress check"))
        assertFalse(text.contains("tool rounds"))
        assertEquals(TodoItem.Status.IN_PROGRESS, items.first().status)
    }

    @Test
    fun `empty and finished lists keep the same stable rendering`() {
        assertEquals("", TodoPrompt.format(emptyList()))
        assertTrue(TodoPrompt.format(listOf(TodoItem("Verified", TodoItem.Status.COMPLETED))).contains("[completed] Verified"))
    }
}

package com.androidharness.app.core

import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolOutputViewTest {
    private fun q(text: String) = JsonPrimitive(text).toString()

    @Test fun successShowsOnlyTheRealTextWithItsLineBreaks() {
        val text = "a \"quoted\" line\n\tindented \\n kept\n\nlast: é 🙂"
        val view = ToolOutputView.of("shell", "exit code: 0\nstdout (JSON string): ${q(text)}\n[took 0.4s]")
        assertEquals(ToolOutputView(text, duration = "0.4s"), view)
        assertEquals(text, view.plain("Errors", "No output"))
    }

    @Test fun failureKeepsItsExitCodeAndBothStreams() {
        val view = ToolOutputView.of("shell", "exit code: 2\nstdout (JSON string): ${q("partial")}\nstderr (JSON string): ${q("boom\nat line 3")}\n[took 75s]")
        assertEquals(ToolOutputView("partial", "boom\nat line 3", exitCode = 2, duration = "75s"), view)
        assertEquals("partial\n\nErrors:\nboom\nat line 3", view.plain("Errors", "No output"))
        val only = ToolOutputView.of("shell", "exit code: 1\nstderr (JSON string): ${q("nope")}")
        assertEquals("nope", only.plain("Errors", "No output"))
        assertNull(only.duration)
    }

    @Test fun emptyAndTimedOutCommandsKeepTheirNotes() {
        val empty = ToolOutputView.of("shell", "exit code: 0\n(no output)\n[took 0.0s]")
        assertTrue(empty.isEmpty)
        assertEquals("No output", empty.plain("Errors", "No output"))
        val note = "[killed after 5s timeout; output below is what was written before the kill]"
        val killed = ToolOutputView.of("shell", "$note\nexit code: killed (timeout)\nstdout (JSON string): ${q("half")}\n[note: added later]\n[took 5.1s]")
        assertEquals(ToolOutputView("half", notes = "$note\n[note: added later]", duration = "5.1s"), killed)
    }

    @Test fun deviceOwnerFormatIsUnderstood() {
        val view = ToolOutputView.of("device_owner_shell",
            "Dhizuku Device Owner app UID (not ADB/root).\nexit code: 0; timeout: false\nstdout (JSON string): \"ok\"\nstderr (JSON string): \"\"")
        assertEquals(ToolOutputView("ok", notes = "Dhizuku Device Owner app UID (not ADB/root)."), view)
    }

    @Test fun anythingElseIsLeftAlone() {
        val wrapped = "exit code: 0\nstdout (JSON string): \"x\""
        assertEquals("Another tool may show such text", wrapped, ToolOutputView.of("read_file", "$wrapped\n[took 0.1s]").output)
        for (odd in listOf("exit code: 0\nstdout (JSON string): \"cut of", "command blocked", "exit code: 0\nstdout (JSON string): 12", ""))
            assertEquals(ToolOutputView(odd), ToolOutputView.of("shell", odd))
        assertEquals("a [took 3s] b", ToolOutputView.of("grep", "a [took 3s] b").output)
    }
}

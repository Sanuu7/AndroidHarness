package com.androidharness.app.workspace

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.androidharness.app.HarnessApp
import com.androidharness.app.agent.RunManager
import com.androidharness.app.core.ChatMessage
import com.androidharness.app.core.Role
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Undoing in one chat must not silently drop what another chat wrote to the same file. */
@RunWith(AndroidJUnit4::class)
class SharedWorkspaceUndoDeviceTest {
    private val c = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as HarnessApp).container
    private val root = File(c.appContext.cacheDir, "shared-undo-${System.nanoTime()}")
    private lateinit var previous: String
    private lateinit var workspace: com.androidharness.app.data.db.ProjectEntity
    private lateinit var first: String
    private lateinit var second: String

    @Before fun setUp(): Unit = runBlocking {
        previous = c.workspace.currentProjectOnce().id
        workspace = c.workspace.addShellProject(root.apply { mkdirs() }.path, activate = false)
        first = c.sessions.createSession("Shared undo A", workspace.id)
        second = c.sessions.createSession("Shared undo B", workspace.id)
        root.resolve("shared.txt").writeText("original"); root.resolve("mine.txt").writeText("original")
        c.sessions.addMessage(first, ChatMessage(id = "$first-q", role = Role.USER, text = "Edit"), turnId = "ta")
        edit(first, "ta", "shared.txt", "from a"); edit(first, "ta", "mine.txt", "from a")
        c.sessions.addMessage(first, ChatMessage(role = Role.ASSISTANT, text = "Done"), turnId = "ta")
        edit(second, "tb", "shared.txt", "from a and b")
    }

    @After fun tearDown(): Unit = runBlocking {
        listOf(first, second).forEach { id -> c.sessions.session(id)?.let { c.sessions.deleteSession(it) } }
        c.workspace.deleteProject(workspace); c.workspace.setActiveProject(previous)
        root.deleteRecursively()
    }

    private suspend fun edit(chat: String, turn: String, path: String, text: String) {
        val fs = c.workspace.forSession(chat)
        c.checkpoints.snapshot(chat, turn, fs, path)
        fs.resolve(path).writeText(text)
        c.checkpoints.saveVersion(chat, fs, path, "after write_file")
    }

    private fun text(name: String) = root.resolve(name).readText()

    /** The first attempt must refuse, name the shared file only, and leave files and messages alone. */
    private suspend fun refused(action: suspend () -> Unit): RunManager.ChangedFilesException {
        val refusal = runCatching { action() }.exceptionOrNull() as RunManager.ChangedFilesException
        assertEquals(listOf("shared.txt"), refusal.paths)
        assertEquals("from a and b", text("shared.txt")); assertEquals("from a", text("mine.txt"))
        assertEquals(2, c.sessions.messages(first).size)
        return refusal
    }

    @Test fun undoAsksThenKeepsTheOtherChatsFile() = runBlocking {
        val refusal = refused { c.runManager.rewindFromTurn(first, "ta") }
        val summary = c.runManager.rewindFromTurn(first, "ta", RunManager.ChangedFilesChoice(refusal.paths.toSet(), keep = true))
        assertEquals(1, summary.filesRestored); assertEquals(1, summary.filesKept); assertEquals(0, summary.filesFailed)
        assertEquals("from a and b", text("shared.txt")); assertEquals("original", text("mine.txt"))
        assertTrue(c.checkpoints.turnsWithCheckpoints(first).isEmpty())
    }

    @Test fun restoreAnywayPutsEveryFileBack() = runBlocking {
        val refusal = refused { c.runManager.rewindFromTurn(first, "ta") }
        c.runManager.rewindFromTurn(first, "ta", RunManager.ChangedFilesChoice(refusal.paths.toSet(), keep = false))
        assertEquals("original", text("shared.txt")); assertEquals("original", text("mine.txt"))
        // The replaced text stays recoverable from this chat's file history.
        assertTrue(c.checkpoints.history!!.versions(first, c.workspace.forSession(first), "shared.txt").any { it.reason == "before rewind" })
    }

    @Test fun retryAsksBeforeRestoring() = runBlocking {
        val question = c.sessions.messages(first).first().id!!
        val refusal = refused { c.runManager.rewindAndTruncate(first, question) }
        c.runManager.rewindAndTruncate(first, question, RunManager.ChangedFilesChoice(refusal.paths.toSet(), keep = true))
        assertEquals("from a and b", text("shared.txt")); assertEquals("original", text("mine.txt"))
        assertTrue(c.sessions.messages(first).isEmpty())
    }

    @Test fun theLastWriterUndoesWithoutBeingAsked() = runBlocking {
        val summary = c.runManager.rewindFromTurn(second, "tb")
        assertEquals(1, summary.filesRestored); assertEquals("from a", text("shared.txt"))
        // Back to exactly what the first chat wrote, so its undo has nothing to ask either.
        assertFalse(runCatching { c.runManager.rewindFromTurn(first, "ta") }.isFailure)
        assertEquals("original", text("shared.txt"))
    }
}

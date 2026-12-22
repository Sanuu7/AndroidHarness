package com.androidharness.app.ui.chat

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.androidharness.app.HarnessApp
import com.androidharness.app.core.ChatMessage
import com.androidharness.app.core.ChatTurnActions
import com.androidharness.app.core.Role
import com.androidharness.app.data.ConversationConfig
import com.androidharness.app.data.ConversationKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Deleting a sent message removes its exchange from the chat and the model's history, never from the files. */
@RunWith(AndroidJUnit4::class)
class MessageDeleteDeviceTest {
    private val c = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as HarnessApp).container
    private val root = File(c.appContext.cacheDir, "message-delete-${System.nanoTime()}")
    private lateinit var previous: String
    private lateinit var workspace: com.androidharness.app.data.db.ProjectEntity
    private lateinit var chat: String
    private val extra = mutableListOf<String>()

    @Before fun setUp(): Unit = runBlocking {
        previous = c.workspace.currentProjectOnce().id
        workspace = c.workspace.addShellProject(root.apply { mkdirs() }.path, activate = false)
        chat = c.sessions.createSession("Delete message", workspace.id)
        root.resolve("a.txt").writeText("original")
        for (n in 1..3) {
            c.sessions.addMessage(chat, ChatMessage(id = "$chat-q$n", role = Role.USER, text = "Question $n"), turnId = "t$n")
            if (n > 1) edit("t$n", if (n == 2) "a.txt" else "b.txt", "from t$n")
            c.sessions.addMessage(chat, ChatMessage(role = Role.ASSISTANT, text = "Answer $n"), turnId = "t$n")
            Thread.sleep(5)
        }
    }

    @After fun tearDown(): Unit = runBlocking {
        (extra + chat).forEach { id -> c.sessions.session(id)?.let { c.sessions.deleteSession(it) } }
        c.workspace.deleteProject(workspace); c.workspace.setActiveProject(previous)
        root.deleteRecursively()
    }

    private suspend fun edit(turn: String, path: String, text: String) {
        val fs = c.workspace.forSession(chat)
        c.checkpoints.snapshot(chat, turn, fs, path)
        fs.resolve(path).writeText(text)
        c.checkpoints.saveVersion(chat, fs, path, "after write_file")
    }

    private suspend fun texts(id: String = chat) = c.sessions.messages(id).map { it.text }

    @Test fun removesOneExchangeAndLeavesFilesAlone() = runBlocking {
        c.runManager.deleteExchange(chat, "$chat-q2")
        assertEquals(listOf("Question 1", "Answer 1", "Question 3", "Answer 3"), texts())
        assertEquals(texts(), c.sessions.historyFor(chat).second.map { it.text })
        assertEquals("from t2", root.resolve("a.txt").readText()); assertEquals("from t3", root.resolve("b.txt").readText())
    }

    @Test fun filesOfADeletedTurnCanStillBeUndone() = runBlocking {
        c.runManager.deleteExchange(chat, "$chat-q2")
        c.runManager.rewindFromTurn(chat, "t2")
        assertEquals("original", root.resolve("a.txt").readText()); assertFalse(root.resolve("b.txt").exists())
        assertEquals(listOf("Question 1", "Answer 1", "Question 3"), texts())
    }

    @Test fun resendingAnEarlierMessageAlsoRestoresADeletedTurn() = runBlocking {
        c.runManager.deleteExchange(chat, "$chat-q2")
        c.runManager.rewindAndTruncate(chat, "$chat-q1")
        assertEquals("original", root.resolve("a.txt").readText()); assertFalse(root.resolve("b.txt").exists())
        assertTrue(texts().isEmpty())
    }

    @Test fun aSummaryOfTheDeletedMessageIsDropped() = runBlocking {
        val before = c.sessions.commitCompaction(chat, "Question 2 was asked", c.sessions.compactionSnapshot(chat))
        c.runManager.controls.update(chat) { it.copy(summaryOverride = "Question 2 was asked", contextAfter = before) }
        c.runManager.deleteExchange(chat, "$chat-q2")
        assertEquals("", c.sessions.session(chat)!!.compactionSummary)
        c.runManager.controls.flow(chat).value.let { assertNull(it.summaryOverride); assertEquals(0L, it.contextAfter) }
        assertTrue(c.sessions.historyFor(chat).second.map { it.text }.containsAll(listOf("Question 1", "Question 3")))
    }

    @Test fun aSummaryOlderThanTheMessageAndAHandWrittenOneStay() = runBlocking {
        c.sessions.commitCompaction(chat, "Earlier work", c.sessions.compactionSnapshot(chat))
        Thread.sleep(5)
        c.sessions.addMessage(chat, ChatMessage(id = "$chat-q4", role = Role.USER, text = "Question 4"), turnId = "t4")
        c.runManager.deleteExchange(chat, "$chat-q4")
        assertEquals("Earlier work", c.sessions.session(chat)!!.compactionSummary)
        c.runManager.controls.update(chat) { it.copy(summaryOverride = "My own summary", contextAfter = 7) }
        c.runManager.deleteExchange(chat, "$chat-q1")
        c.runManager.controls.flow(chat).value.let { assertEquals("My own summary", it.summaryOverride); assertEquals(7L, it.contextAfter) }
    }

    @Test fun aPausedTaskCannotBringTheMessageBack() = runBlocking {
        c.runManager.controls.update(chat) { it.copy(status = "paused", turnId = "t3", initialPrompt = "Question 3", initialPromptId = "$chat-q3") }
        c.runManager.deleteExchange(chat, "$chat-q3")
        c.runManager.controls.flow(chat).value.let { assertFalse(it.resumable); assertEquals("", it.initialPrompt) }
    }

    @Test fun answerVersionsFollowTheirQuestion() = runBlocking {
        val id = c.sessions.createSession("Versions", conversation = ConversationConfig(ConversationKind.CHAT)).also { extra += it }
        c.sessions.addMessage(id, ChatMessage(id = "$id-q1", role = Role.USER, text = "First"), "v1")
        c.sessions.addMessage(id, ChatMessage(role = Role.ASSISTANT, text = "First answer"), "v1")
        c.sessions.addMessage(id, ChatMessage(id = "$id-q2", role = Role.USER, text = "Second"), "v2")
        c.sessions.addMessage(id, ChatMessage(role = Role.ASSISTANT, text = "Second answer"), "v2")
        c.sessions.archiveChatAnswer(id, "$id-q2")
        c.runManager.deleteExchange(id, "$id-q1")
        assertEquals(ChatTurnActions.answerVersionKey(null, "Second"), c.sessions.answerVersions(id).first().single().groupKey)
        c.runManager.deleteExchange(id, "$id-q2")
        assertTrue(c.sessions.answerVersions(id).first().isEmpty()); assertTrue(texts(id).isEmpty())
    }
}

package com.androidharness.app.agent

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.androidharness.app.HarnessApp
import com.androidharness.app.core.Role
import com.androidharness.app.llm.ProviderConfig
import com.androidharness.app.llm.ProviderType
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Real goals against a local server that runs out of quota (#196). */
@RunWith(AndroidJUnit4::class)
class GoalQuotaDeviceTest {
    private val c = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as HarnessApp).container
    private val runs get() = c.runManager
    private val root = File(c.appContext.cacheDir, "goal-quota-${System.nanoTime()}")
    private lateinit var previous: String
    private lateinit var workspace: com.androidharness.app.data.db.ProjectEntity
    private val server = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
    private val chats = mutableListOf<String>()

    /** Which requests are refused: work turns, goal checks, or both. */
    @Volatile private var refuseWork = false
    @Volatile private var refuseChecks = false
    private val answered = AtomicInteger()
    private val refused = AtomicInteger()

    @Before fun setUp(): Unit = runBlocking {
        previous = c.workspace.currentProjectOnce().id
        workspace = c.workspace.addShellProject(root.apply { mkdirs() }.path, activate = false)
        thread(isDaemon = true) { while (!server.isClosed) runCatching { server.accept() }.getOrNull()?.let { s -> thread(isDaemon = true) { runCatching { s.use(::serve) } } } }
    }

    @After fun tearDown(): Unit = runBlocking {
        chats.forEach { id -> runs.stopAndJoin(id); c.sessions.session(id)?.let { c.sessions.deleteSession(it) } }
        server.close()
        c.workspace.deleteProject(workspace); c.workspace.setActiveProject(previous)
        root.deleteRecursively()
    }

    private fun serve(socket: Socket) {
        val input = socket.getInputStream().buffered()
        fun line(): String = buildString { while (true) { val b = input.read(); if (b < 0 || b == '\n'.code) break; if (b != '\r'.code) append(b.toChar()) } }
        var length = 0
        while (true) { val h = line(); if (h.isEmpty()) break; if (h.startsWith("content-length:", true)) length = h.substringAfter(':').trim().toInt() }
        val body = ByteArray(length).also { var n = 0; while (n < length) { val r = input.read(it, n, length - n); if (r < 0) break; n += r } }.decodeToString()
        val check = "<goal_check>" in body
        val out = socket.getOutputStream()
        fun reply(status: String, type: String, text: String, extra: String = "") {
            val bytes = text.toByteArray()
            out.write("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\n${extra}Connection: close\r\n\r\n".toByteArray())
            out.write(bytes); out.flush()
        }
        if (if (check) refuseChecks else refuseWork) {
            refused.incrementAndGet()
            return reply("429 Too Many Requests", "application/json",
                """{"error":{"message":"Usage limit reached","code":"usage_limit_reached"}}""", "Retry-After: 2\r\n")
        }
        answered.incrementAndGet()
        val text = if (check) """{\"verdict\":\"met\",\"reason\":\"Done.\"}""" else "All done."
        reply("200 OK", "text/event-stream",
            "data: {\"choices\":[{\"index\":0,\"delta\":{\"content\":\"$text\"}}]}\n\n" +
                "data: {\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n")
    }

    private suspend fun startGoal(goal: GoalState = GoalState("Say done")): String {
        val sid = c.sessions.createSession("Quota goal", workspace.id).also { chats += it }
        runs.controls.update(sid) { it.copy(goal = goal) }
        runs.startRun(sid, GoalJudge.kickoff(goal.text), emptyList(),
            ProviderConfig("quota-fixture", "Fixture", ProviderType.OPENAI_COMPAT, "http://127.0.0.1:${server.localPort}/v1", "fixture"),
            "fixture", PermissionMode.CONFIRM_RISKY, AgentMode.ACT, 1_000, 100_000, ThinkingLevel.OFF, 5, notifyOnFinish = false)
        return sid
    }

    private suspend fun record(sid: String, seconds: Long = 30, match: (TaskRecord) -> Boolean) =
        withTimeout(seconds * 1_000) { runs.controls.flow(sid).first(match) }
    private suspend fun waiting(sid: String, attempt: Int = 1) = record(sid) { it.goal?.quotaWait?.attempt == attempt && it.status != "running" }
    private suspend fun met(sid: String, seconds: Long = 30) = record(sid, seconds) { it.goal?.status == GoalState.Status.MET }

    @Test fun aTurnWaitsThenResumesWithoutUsingGoalTurns() = runBlocking {
        refuseWork = true
        val sid = startGoal()
        val first = waiting(sid)
        assertEquals("paused", first.status)
        assertNull("A wait is not raised as an error", runs.live(sid).value.error)
        assertTrue(runs.hasPendingFollowUp(sid))
        assertTrue(first.goal!!.quotaWait!!.until > System.currentTimeMillis())

        runs.tryQuotaNow(sid)
        val second = waiting(sid, attempt = 2)
        assertTrue(second.goal!!.quotaWait!!.until - System.currentTimeMillis() > 4 * 60_000)

        refuseWork = false
        runs.tryQuotaNow(sid)
        val done = met(sid)
        assertEquals(first.turnId, done.turnId)
        assertEquals(0, done.goal!!.turns)
        assertNull(done.goal!!.quotaWait)
        // Kickoff, one resume prompt for both tries, and the answer.
        assertEquals(listOf(Role.USER, Role.USER, Role.ASSISTANT), c.sessions.messages(sid).map { it.role })
    }

    @Test fun aRefusedGoalCheckRunsAgainByItself() = runBlocking {
        refuseChecks = true
        val sid = startGoal()
        val wait = waiting(sid)
        assertEquals("idle", wait.status)
        assertTrue("Only finished checks are recorded", wait.goal!!.history.isEmpty())
        refuseChecks = false
        // Nobody presses anything: the wait runs out on its own.
        val done = met(sid, seconds = 60)
        assertEquals(1, done.goal!!.history.size)
        assertEquals(0, done.goal!!.turns)
    }

    @Test fun aStoppedWaitNeverRestarts() = runBlocking {
        refuseWork = true
        val stopped = startGoal(); waiting(stopped)
        val paused = startGoal(); waiting(paused)
        runs.stop(stopped)
        runs.controls.update(paused) { it.copy(goal = it.goal!!.copy(status = GoalState.Status.PAUSED, quotaWait = null)) }
        record(stopped) { it.goal?.quotaWait == null }
        withTimeout(5_000) { while (runs.hasPendingFollowUp(stopped) || runs.hasPendingFollowUp(paused)) delay(50) }
        refuseWork = false
        runs.tryQuotaNow(stopped); runs.tryQuotaNow(paused)
        runs.onQuotaAlarm(paused)
        delay(2_000)
        assertEquals(0, answered.get())
        assertFalse(runs.isRunning(stopped) || runs.isRunning(paused))
    }

    @Test fun aNewMessageReplacesTheWait() = runBlocking {
        refuseWork = true
        val sid = startGoal(); val turn = waiting(sid).turnId
        refuseWork = false
        runs.startRun(sid, "Try a shorter answer", emptyList(), runs.controls.flow(sid).value.provider!!, "fixture",
            PermissionMode.CONFIRM_RISKY, AgentMode.ACT, 1_000, 100_000, ThinkingLevel.OFF, 5, notifyOnFinish = false)
        val done = met(sid)
        assertNotEquals(turn, done.turnId)
        withTimeout(5_000) { while (runs.hasPendingFollowUp(sid)) delay(50) }
        // One answer to the message and one goal check; the old wait added nothing.
        assertEquals(2, answered.get())
    }

    @Test fun waitingCanBeTurnedOff() = runBlocking {
        refuseWork = true
        val sid = startGoal(GoalState("Say done", waitForQuota = false))
        val stopped = record(sid) { it.status == "paused" }
        assertNull(stopped.goal!!.quotaWait)
        assertNotNull(runs.live(sid).value.error)
    }
}

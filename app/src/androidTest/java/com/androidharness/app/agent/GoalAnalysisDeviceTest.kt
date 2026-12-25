package com.androidharness.app.agent

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.androidharness.app.HarnessApp
import com.androidharness.app.core.Role
import com.androidharness.app.llm.ProviderConfig
import com.androidharness.app.llm.ProviderType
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
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** Keep improving with the project analysis, end to end against a local server (#206). */
@RunWith(AndroidJUnit4::class)
class GoalAnalysisDeviceTest {
    private val c = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as HarnessApp).container
    private val runs get() = c.runManager
    private val root = File(c.appContext.cacheDir, "goal-analysis-${System.nanoTime()}")
    private lateinit var previous: String
    private lateinit var workspace: com.androidharness.app.data.db.ProjectEntity
    private val server = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
    private val chats = mutableListOf<String>()

    /** Bodies of the analysis requests, oldest first. */
    private val analyses = CopyOnWriteArrayList<String>()
    @Volatile private var answer = """{"summary":"Works, search is slow.","improvements":["Notes.kt loses text on rotation","Add an empty state"]}"""
    @Volatile private var holdAnalysis = false

    @Before fun setUp(): Unit = runBlocking {
        previous = c.workspace.currentProjectOnce().id
        workspace = c.workspace.addShellProject(root.apply { mkdirs() }.path, activate = false)
        root.resolve("Notes.kt").writeText("val marker = \"analysis-read-this\"")
        thread(isDaemon = true) { while (!server.isClosed) runCatching { server.accept() }.getOrNull()?.let { s -> thread(isDaemon = true) { runCatching { s.use(::serve) } } } }
    }

    @After fun tearDown(): Unit = runBlocking {
        holdAnalysis = false
        chats.forEach { id -> runs.stopAndJoin(id); c.sessions.session(id)?.let { c.sessions.deleteSession(it) } }
        server.close()
        c.workspace.deleteProject(workspace); c.workspace.setActiveProject(previous)
        root.deleteRecursively()
    }

    private fun quote(text: String) = kotlinx.serialization.json.JsonPrimitive(text).toString()

    private fun serve(socket: Socket) {
        val input = socket.getInputStream().buffered()
        fun line(): String = buildString { while (true) { val b = input.read(); if (b < 0 || b == '\n'.code) break; if (b != '\r'.code) append(b.toChar()) } }
        var length = 0
        while (true) { val h = line(); if (h.isEmpty()) break; if (h.startsWith("content-length:", true)) length = h.substringAfter(':').trim().toInt() }
        val body = ByteArray(length).also { var n = 0; while (n < length) { val r = input.read(it, n, length - n); if (r < 0) break; n += r } }.decodeToString()
        val delta = when {
            "<goal_check>" in body -> """{"content":${quote("""{"verdict":"met","reason":"Done.","next":"Pick from the chat"}""")}}"""
            "Look through the project and write the list" in body -> {
                analyses += body
                while (holdAnalysis) Thread.sleep(50)
                if ("analysis-read-this" in body) """{"content":${quote(answer)}}"""
                else """{"tool_calls":[{"index":0,"id":"read1","type":"function","function":{"name":"read_file","arguments":${quote("""{"path":"Notes.kt"}""")}}}]}"""
            }
            else -> """{"content":"All done."}"""
        }
        val finish = if ("tool_calls" in delta) "tool_calls" else "stop"
        val bytes = ("data: {\"choices\":[{\"index\":0,\"delta\":$delta}]}\n\n" +
            "data: {\"choices\":[{\"index\":0,\"delta\":{},\"finish_reason\":\"$finish\"}]}\n\ndata: [DONE]\n\n").toByteArray()
        socket.getOutputStream().apply {
            write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(bytes); flush()
        }
    }

    private suspend fun startGoal(goal: GoalState): String {
        val sid = c.sessions.createSession("Analysis goal", workspace.id).also { chats += it }
        runs.controls.update(sid) { it.copy(goal = goal) }
        runs.startRun(sid, GoalJudge.kickoff(goal.text), emptyList(),
            ProviderConfig("analysis-fixture", "Fixture", ProviderType.OPENAI_COMPAT, "http://127.0.0.1:${server.localPort}/v1", "fixture"),
            "fixture", PermissionMode.CONFIRM_RISKY, AgentMode.ACT, 1_000, 100_000, ThinkingLevel.OFF, 5, notifyOnFinish = false)
        return sid
    }

    private fun goal(turns: Int = 4, queue: List<String> = emptyList(), analyze: Boolean = true) =
        GoalState("Build a notes app", turnLimit = turns, keepImproving = true, improveQueue = queue, analyzeProject = analyze)

    private suspend fun met(sid: String) = withTimeout(60_000) { runs.controls.flow(sid).first { it.goal?.status == GoalState.Status.MET } }.goal!!
    private suspend fun steps(sid: String) = c.sessions.messages(sid).filter { it.role == Role.USER }.mapNotNull { GoalJudge.checkpoint(it.text)?.next }

    @Test fun findsImprovementsAndWorksThroughThem() = runBlocking {
        val sid = startGoal(goal())
        val done = met(sid)
        assertEquals(GoalAnalysis(1, "Works, search is slow.", 2), done.analysis)
        // Its two items first, then the check picks again.
        assertEquals(listOf("Notes.kt loses text on rotation", "Add an empty state", "Pick from the chat"), steps(sid))
        assertEquals("One look: a read and the answer", 2, analyses.size)
        assertTrue("It really read the file", "analysis-read-this" in analyses.last())
        assertFalse("It never sees the chat", "All done." in analyses.last())
        assertFalse("It gets no tool that writes", "\"write_file\"" in analyses.first())
        assertTrue(runs.goalAnalyses.value.isEmpty())
        assertTrue("Nothing of it lands in the chat", c.sessions.messages(sid).none { it.role == Role.TOOL })
    }

    @Test fun theUsersListGoesFirst() = runBlocking {
        val sid = startGoal(goal(queue = listOf("Mine")))
        val done = met(sid)
        assertEquals(2, done.analysis!!.atTurn)
        assertEquals(listOf("Mine", "Notes.kt loses text on rotation", "Add an empty state"), steps(sid))
    }

    @Test fun offKeepsTheOldBehavior() = runBlocking {
        val sid = startGoal(goal(turns = 3, analyze = false))
        assertNull(met(sid).analysis)
        assertEquals(listOf("Pick from the chat", "Pick from the chat"), steps(sid))
        assertTrue(analyses.isEmpty())
    }

    @Test fun aFailedAnalysisNeverStopsTheGoal() = runBlocking {
        answer = "I have nothing to say."
        val sid = startGoal(goal(turns = 3))
        assertNotNull(met(sid).analysis!!.failure)
        assertEquals(listOf("Pick from the chat", "Pick from the chat"), steps(sid))
        assertEquals("It is not tried again", 2, analyses.size)
    }

    @Test fun confirmEverythingSkipsItAndSaysWhy() = runBlocking {
        // Runs follow the app's current setting, not the one they were started with.
        val before = c.settings.settings.first().permissionMode
        try {
            c.settings.setPermissionMode(PermissionMode.CONFIRM_ALL)
            assertNotNull(met(startGoal(goal(turns = 2))).analysis!!.failure)
            assertTrue(analyses.isEmpty())
        } finally { c.settings.setPermissionMode(before) }
    }

    @Test fun pausingEndsItAtOnce() = runBlocking {
        holdAnalysis = true
        val sid = startGoal(goal())
        withTimeout(30_000) { runs.goalAnalyses.first { sid in it } }
        runs.controls.update(sid) { it.copy(goal = it.goal!!.copy(status = GoalState.Status.PAUSED)) }
        withTimeout(5_000) { runs.goalAnalyses.first { sid !in it } }
        val goal = runs.controls.flow(sid).value.goal!!
        assertEquals(GoalState.Status.PAUSED, goal.status)
        assertTrue("A later resume looks again", goal.pendingAnalysis)
        assertTrue(steps(sid).isEmpty())
    }
}

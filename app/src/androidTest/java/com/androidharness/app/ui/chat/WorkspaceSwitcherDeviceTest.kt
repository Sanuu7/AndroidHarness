package com.androidharness.app.ui.chat

import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.androidharness.app.HarnessApp
import com.androidharness.app.R
import com.androidharness.app.ui.chat.components.WorkspaceSwitcher
import com.androidharness.app.ui.theme.HarnessTheme
import com.androidharness.app.workspace.ChatWorkspaceGrant
import com.androidharness.app.workspace.ChatWorkspaceSelection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Tapping another folder switches a fresh chat, and offers both folders once the chat has changed files. */
@RunWith(AndroidJUnit4::class)
class WorkspaceSwitcherDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val c get() = (instrumentation.targetContext.applicationContext as HarnessApp).container
    private lateinit var root: File
    private lateinit var previous: String
    private lateinit var first: String
    private lateinit var second: String
    private lateinit var chat: String
    private var open by mutableStateOf(true)
    private var error: String? = null

    @Before fun setUp(): Unit = runBlocking {
        previous = c.workspace.currentProjectOnce().id
        root = File(c.appContext.cacheDir, "switcher-${System.nanoTime()}")
        first = c.workspace.addShellProject(File(root, "sw-alpha").apply { mkdirs() }.path, activate = false).id
        second = c.workspace.addShellProject(File(root, "sw-beta").apply { mkdirs() }.path, activate = false).id
        chat = c.sessions.createSession("Switcher fixture", first)
    }

    @After fun tearDown(): Unit = runBlocking {
        c.sessions.session(chat)?.let { saved ->
            c.sessions.deleteSession(saved)
            saved.workProjectId?.let { c.workspace.deleteWorkProjectRow(it) }
        }
        c.workspace.projects.first().filter { it.id == first || it.id == second }.forEach { c.workspace.deleteProject(it) }
        c.workspace.setActiveProject(previous)
        root.deleteRecursively()
    }

    @Test fun freshChatSwitchesStraightAway() = launched {
        tap("sw-beta")
        waitUntil("the switcher to close") { !open }
        waitUntil("the chat to switch") { runBlocking { c.sessions.session(chat)?.projectId } == second }
        assertNull(error)
    }

    @Test fun chatWithChangesOffersBothFoldersAndKeepsTheFirstAsPrimary() {
        runBlocking { c.sessions.recordFileChange(chat, "made.txt", 1, 0, existedBefore = false, existsAfter = true, beforeText = null) }
        launched {
            tap("sw-beta")
            await(text(R.string.wp_both_title))
            tap(text(R.string.wp_both_confirm))
            await("sw-alpha + sw-beta")
            tap(text(R.string.wp_editor_create))
            waitUntil("the switcher to close") { !open }
            val saved = runBlocking { requireNotNull(c.sessions.session(chat)) }
            assertEquals(ChatWorkspaceSelection(first, listOf(ChatWorkspaceGrant(first, true), ChatWorkspaceGrant(second, true))),
                ChatWorkspaceSelection.decode(requireNotNull(saved.workspaceSelectionJson)))
            assertEquals("sw-alpha + sw-beta", runBlocking { c.workspace.workProject(requireNotNull(saved.workProjectId)) }?.name)
            // The earlier change now names its workspace, so undo still finds the file.
            assertEquals(listOf("@workspaces/$first/made.txt"), runBlocking { c.sessions.fileChangesFor(chat).first() }.map { it.relPath })
            assertNull(error)
        }
    }

    @Test fun cancellingTheOfferLeavesTheChatAlone() {
        runBlocking { c.sessions.recordFileChange(chat, "made.txt", 1, 0, existedBefore = false, existsAfter = true, beforeText = null) }
        launched {
            tap("sw-beta")
            await(text(R.string.wp_both_title))
            tap(text(R.string.settings_action_cancel))
            waitUntil("the switcher to close") { !open }
            val saved = runBlocking { requireNotNull(c.sessions.session(chat)) }
            assertEquals(first, saved.projectId)
            assertNull(saved.workProjectId)
        }
    }

    private fun launched(block: () -> Unit) = ActivityScenario.launch(ChatListTestActivity::class.java).use { scenario ->
        scenario.onActivity { activity ->
            activity.setContent { HarnessTheme {
                if (open) WorkspaceSwitcher(c, sessionId = chat, currentWorkspaceId = first,
                    onSelect = { id -> CoroutineScope(Dispatchers.Main).launch {
                        try { c.runManager.assignWorkspace(chat, id) } catch (e: Exception) { error = e.message }
                    } },
                    onDismiss = { open = false }, onError = { error = it })
            } }
        }
        block()
    }

    private fun text(id: Int) = instrumentation.targetContext.getString(id)

    private fun waitUntil(what: String, check: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < deadline) { if (check()) return; SystemClock.sleep(100) }
        error("Timed out waiting for $what")
    }

    private fun find(text: String): AccessibilityNodeInfo? {
        instrumentation.uiAutomation.clearCache()
        fun visit(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.isVisibleToUser && (node.text?.toString() == text || node.contentDescription?.toString() == text)) return node
            for (i in 0 until node.childCount) node.getChild(i)?.let { visit(it)?.let { found -> return found } }
            return null
        }
        return instrumentation.uiAutomation.rootInActiveWindow?.let(::visit)
    }

    private fun await(text: String): AccessibilityNodeInfo {
        waitUntil("\"$text\"") { find(text) != null }
        SystemClock.sleep(500) // Let the sheet settle before reading bounds.
        return requireNotNull(find(text))
    }

    private fun tap(text: String) {
        val rect = Rect().also(await(text)::getBoundsInScreen)
        val time = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, rect.exactCenterX(), rect.exactCenterY(), 0)
                .apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            try { assertTrue(instrumentation.uiAutomation.injectInputEvent(event, true)) } finally { event.recycle() }
        }
        instrumentation.waitForIdleSync()
    }
}

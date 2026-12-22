package com.androidharness.app.ui.settings

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.androidharness.app.agent.PermissionMode
import com.androidharness.app.data.AppSettings
import com.androidharness.app.ui.chat.ChatListTestActivity
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises production controls with temporary state, without changing user preferences. */
@RunWith(AndroidJUnit4::class)
class AgentBehaviorDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    @Test fun autoCompactAcceptsExactValuesAndCancelKeepsTheDefault() {
        val state = mutableStateOf(AppSettings())
        launch(state, dark = true, fontScale = 1f).use {
            click("Auto compact at")
            fun enter(value: String) {
                fun editable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
                    if (node.isEditable) return node
                    for (i in 0 until node.childCount) node.getChild(i)?.let { editable(it)?.let { match -> return match } }
                    return null
                }
                var found: AccessibilityNodeInfo? = null
                awaitCondition {
                    found = instrumentation.uiAutomation.rootInActiveWindow?.let { editable(it) }
                    found != null
                }
                val field = requireNotNull(found)
                assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, android.os.Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
                }))
                instrumentation.waitForIdleSync()
            }
            enter("258K")
            screenshot("auto-compact-editor.png")
            click("Cancel")
            assertEquals(0, state.value.autoCompactTokens)
            click("Auto compact at")
            enter("258K")
            click("Save")
            awaitCondition { state.value.autoCompactTokens == 258_000 }
            // Grouped the way the phone's language does it, such as 2,58,000 in India.
            awaitNode("${java.text.NumberFormat.getIntegerInstance().format(258_000)} tokens")
            click("Auto compact at")
            enter("auto")
            click("Save")
            awaitCondition { state.value.autoCompactTokens == 0 }
        }
    }

    @Test
    fun choicesApplyCancelPreservesValuesAndRowsAreAccessible() {
        val state = mutableStateOf(AppSettings(maxContextTokens = 200_000, maxIterations = 75))
        var instructionsOpened = false
        // Auto-approve the device-owner check only in this test; production prompts.
        launch(state, dark = true, fontScale = 1f, fullAccessApproval = { it() }) { instructionsOpened = true }.use {
            awaitNode("Default permission mode")
            screenshot("agent-behavior-dark.png")
            click("Default permission mode")
            awaitNode("Confirm everything")
            screenshot("agent-behavior-permissions.png")
            click("Full access")
            awaitCondition { state.value.permissionMode == PermissionMode.FULL_ACCESS }
            awaitNode("Run without approvals, workspace limits or command safeguards.")
            click("Default permission mode")
            click("Cancel")
            assertEquals(PermissionMode.FULL_ACCESS, state.value.permissionMode)
            click("Max context window")
            // Values previously set from chat controls must remain selectable.
            awaitNode("200K tokens")
            click("Cancel")
            assertEquals(200_000, state.value.maxContextTokens)
            click("Max context window")
            click("400K tokens")
            awaitCondition { state.value.maxContextTokens == 400_000 }
            click("Tool-call iteration limit")
            awaitNode("75 rounds")
            click("25 rounds")
            awaitCondition { state.value.maxIterations == 25 }
            click("Project instructions (AGENTS.md)")
            awaitCondition { instructionsOpened }
        }
        launch(state, dark = true, fontScale = 1f, subagents = true).use {
            click("Subagent action tools")
            awaitCondition { !state.value.subagentFullAccess }
        }
    }

    /** The card must name this device's skin, not assume Samsung, and report the real permission state. */
    @Test
    fun fullAccessWaitsForDeviceOwnerApproval() {
        val state = mutableStateOf(AppSettings())
        var approvalsRequested = 0
        launch(state, dark = false, fontScale = 1f, fullAccessApproval = { approvalsRequested++ }).use {
            click("Default permission mode")
            awaitNode("Full access")
            click("Full access")
            awaitCondition { approvalsRequested == 1 }
            // Declining (or never answering) must leave the previous mode in place.
            assertEquals(AppSettings().permissionMode, state.value.permissionMode)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 36)
    fun liveActivityCardNamesDetectedDeviceVendorAndState() {
        val context = instrumentation.targetContext
        launch(mutableStateOf(AppSettings()), dark = false, fontScale = 1f).use {
            awaitTextContaining(android.os.Build.MODEL)
            awaitTextContaining(context.getString(liveUpdateVendor.label))
            awaitTextContaining(context.getString(liveUpdateState(context).description))
        }
    }

    @Test
    fun narrowScreenWithLargeTextKeepsAllControlsReachable() {
        val state = mutableStateOf(AppSettings())
        launch(state, dark = false, fontScale = 1.5f).use {
            awaitNode("Default permission mode")
            screenshot("agent-behavior-large-text.png")
            click("Tool-call iteration limit")
            click("100 rounds")
            awaitCondition { state.value.maxIterations == 100 }
            click("Default permission mode")
            click("Confirm everything")
            awaitCondition { state.value.permissionMode == PermissionMode.CONFIRM_ALL }
            click("Project instructions (AGENTS.md)")
        }
    }

    private fun launch(
        state: MutableState<AppSettings>,
        dark: Boolean,
        fontScale: Float,
        subagents: Boolean = false,
        fullAccessApproval: ((() -> Unit) -> Unit)? = null,
        onInstructions: () -> Unit = {},
    ): ActivityScenario<ChatListTestActivity> {
        val scenario = ActivityScenario.launch(ChatListTestActivity::class.java)
        scenario.onActivity { activity ->
            activity.setContent {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                    MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                        Surface(Modifier.fillMaxSize()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                Column(
                                    Modifier.widthIn(max = 360.dp).fillMaxHeight()
                                        .statusBarsPadding().navigationBarsPadding()
                                        .verticalScroll(rememberScrollState()).padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(20.dp),
                                ) {
                                    Text(if (subagents) "Sub-Agent settings" else "Agent behavior", style = MaterialTheme.typography.titleLarge)
                                    if (subagents) SubagentSettingsSection(
                                        settings = state.value,
                                        onSubagentTools = { state.value = state.value.copy(subagentFullAccess = it) },
                                    ) else AgentBehaviorSection(
                                        settings = state.value,
                                        onPermissionMode = { state.value = state.value.copy(permissionMode = it) },
                                        onContextLimit = { state.value = state.value.copy(maxContextTokens = it) },
                                        onAutoCompact = { state.value = state.value.copy(autoCompactTokens = it) },
                                        onIterationLimit = { state.value = state.value.copy(maxIterations = it) },
                                        onProjectInstructions = onInstructions,
                                        onLiveUpdates = { state.value = state.value.copy(liveUpdatesEnabled = it) },
                                        fullAccessApproval = fullAccessApproval,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        return scenario
    }

    private fun screenshot(name: String) {
        instrumentation.waitForIdleSync()
        SystemClock.sleep(400)
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(instrumentation.targetContext.cacheDir, name).outputStream().use {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
        bitmap.recycle()
    }

    private fun awaitNode(text: String): AccessibilityNodeInfo {
        var match: AccessibilityNodeInfo? = null
        awaitCondition {
            match = instrumentation.uiAutomation.rootInActiveWindow?.let { findNode(it, text) }
            match != null
        }
        return requireNotNull(match)
    }

    private fun awaitTextContaining(text: String) {
        repeat(16) { attempt ->
            val root = instrumentation.uiAutomation.rootInActiveWindow
            if (root != null && findNodeContaining(root, text) != null) {
                instrumentation.waitForIdleSync()
                return
            }
            swipe(forward = attempt < 8)
        }
        throw AssertionError("Unreachable text containing: $text")
    }

    private fun findNodeContaining(node: AccessibilityNodeInfo, text: String): AccessibilityNodeInfo? {
        if (node.text?.toString()?.contains(text) == true) return node
        for (index in 0 until node.childCount) {
            node.getChild(index)?.let { findNodeContaining(it, text)?.let { found -> return found } }
        }
        return null
    }

    private fun findNode(node: AccessibilityNodeInfo, text: String): AccessibilityNodeInfo? {
        if (node.text?.toString()?.split('\n')?.contains(text) == true || node.contentDescription?.toString() == text) return node
        for (index in 0 until node.childCount) {
            node.getChild(index)?.let { findNode(it, text)?.let { found -> return found } }
        }
        return null
    }

    private fun swipe(forward: Boolean) {
        val metrics = instrumentation.targetContext.resources.displayMetrics
        val x = metrics.widthPixels * 0.5f
        val start = metrics.heightPixels * if (forward) 0.75f else 0.3f
        val end = metrics.heightPixels * if (forward) 0.3f else 0.75f
        val downTime = SystemClock.uptimeMillis()
        fun send(action: Int, y: Float) {
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.uiAutomation.injectInputEvent(event, true)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, start)
        for (step in 1..12) {
            SystemClock.sleep(16)
            send(MotionEvent.ACTION_MOVE, start + (end - start) * step / 12f)
        }
        // Rest before lifting, so the page stops here instead of flinging past the row being looked for.
        repeat(6) {
            SystemClock.sleep(16)
            send(MotionEvent.ACTION_MOVE, end)
        }
        send(MotionEvent.ACTION_UP, end)
        SystemClock.sleep(400)
    }

    private fun click(text: String) {
        // Down past the end of the page at the largest text size, then all the way back up.
        repeat(40) { attempt ->
            val root = instrumentation.uiAutomation.rootInActiveWindow
            val match = root?.let { findNode(it, text) }
            if (match?.isVisibleToUser == true) {
                var node = requireNotNull(match)
                while (!node.isClickable && node.parent != null) node = node.parent
                if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    instrumentation.waitForIdleSync()
                    SystemClock.sleep(200)
                    return
                }
            }
            swipe(forward = attempt < 16)
        }
        throw AssertionError("Unreachable control: $text")
    }

    private fun awaitCondition(condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(32)
        }
        throw AssertionError("Agent behavior UI did not reach the expected state")
    }
}

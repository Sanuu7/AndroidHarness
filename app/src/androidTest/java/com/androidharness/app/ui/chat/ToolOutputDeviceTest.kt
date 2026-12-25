package com.androidharness.app.ui.chat

import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.androidharness.app.core.ChatMessage
import com.androidharness.app.core.Role
import com.androidharness.app.core.ToolCallData
import com.androidharness.app.ui.chat.components.ToolActivityReader
import com.androidharness.app.ui.chat.components.ToolCallCard
import com.androidharness.app.ui.theme.HarnessTheme
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Tool output reads as plain text, with the duration at the end of its caption row (#161). */
@RunWith(AndroidJUnit4::class)
class ToolOutputDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    private fun texts(): List<Pair<String, Rect>> {
        // Removed Compose nodes can linger in the cache long after they left the screen.
        if (android.os.Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
        val all = mutableListOf<Pair<String, Rect>>()
        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null) return
            n.text?.let { all += it.toString() to Rect().also(n::getBoundsInScreen) }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(instrumentation.uiAutomation.rootInActiveWindow)
        return all
    }
    private fun await(text: String): Rect {
        val end = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < end) { texts().firstOrNull { it.first == text }?.let { return it.second }; SystemClock.sleep(50) }
        throw AssertionError("Missing \"$text\" in ${texts().map { it.first }}")
    }
    private fun tap(text: String) {
        val end = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < end) {
            // A tappable row merges its texts into one label, such as "Ran command, first".
            fun find(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? = when {
                n == null -> null
                listOfNotNull(n.text, n.contentDescription).any { text in it } -> n
                else -> (0 until n.childCount).firstNotNullOfOrNull { find(n.getChild(it)) }
            }
            var n = find(instrumentation.uiAutomation.rootInActiveWindow)
            while (n != null && !n.isClickable) n = n.parent
            if (n?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) return
            SystemClock.sleep(50)
        }
        throw AssertionError("Cannot tap $text")
    }
    private fun screenshot(name: String) {
        SystemClock.sleep(500)
        java.io.File(instrumentation.targetContext.getExternalFilesDir(null), "$name.png").outputStream().use {
            instrumentation.uiAutomation.takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it)
        }
    }
    private fun result(text: String, error: Boolean = false) = ChatMessage(Role.TOOL, text = text, isError = error)

    private val success = "exit code: 0\nstdout (JSON string): \"README.md\\nsrc/main \\\"app\\\"\\nbuild.gradle.kts\"\n[took 0.4s]"
    private val failure = "exit code: 2\nstdout (JSON string): \"compiling\"\nstderr (JSON string): \"error: missing file\"\n[took 1.2s]"

    @Test fun codeCardsShowCleanOutput() {
        ActivityScenario.launch(ChatListTestActivity::class.java).use { scenario ->
            scenario.onActivity { a -> a.setContent { HarnessTheme(dynamicColor = false) { Surface(Modifier.fillMaxSize().systemBarsPadding()) {
                Column(Modifier.padding(12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolCallCard(ToolCallData("ok", "shell", "{\"command\":\"first\"}"), result(success), false, { _, _ -> })
                    ToolCallCard(ToolCallData("bad", "shell", "{\"command\":\"second\"}"), result(failure, true), false, { _, _ -> })
                    ToolCallCard(ToolCallData("none", "shell", "{\"command\":\"third\"}"), result("exit code: 0\n(no output)\n[took 0.0s]"), false, { _, _ -> })
                }
            } } } }
            for (command in listOf("third", "second", "first")) tap(command)
            await("README.md\nsrc/main \"app\"\nbuild.gradle.kts")
            val header = await("Output"); val time = await("0.4s")
            assertTrue("Duration shares the caption row", time.top < header.bottom && header.top < time.bottom)
            assertTrue("Duration sits at the end", time.left > header.left + 200)
            for (text in listOf("Exit 2 · 1.2s", "compiling", "Errors", "error: missing file", "No output")) await(text)
            assertTrue(texts().none { "JSON string" in it.first || "[took" in it.first || "exit code: 0" in it.first })
            screenshot("tool-output-code")
        }
    }

    @Test fun fullViewShowsTheSameCleanText() {
        ActivityScenario.launch(ChatListTestActivity::class.java).use { scenario ->
            scenario.onActivity { a -> a.setContent { HarnessTheme(dynamicColor = false) {
                ToolActivityReader(ToolCallData("bad", "shell", "{\"command\":\"second\"}"), result(failure, true)) {}
            } } }
            await("compiling\n\nErrors:\nerror: missing file")
            await("Exit 2 · 1.2s")
            screenshot("tool-output-reader")
        }
    }
}

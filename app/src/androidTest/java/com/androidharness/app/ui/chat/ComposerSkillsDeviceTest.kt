package com.androidharness.app.ui.chat

import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.androidharness.app.ui.chat.components.MessageComposer
import com.androidharness.app.ui.theme.HarnessTheme
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Several skills can go with one message, each removable on a line above the text field (#167). */
@RunWith(AndroidJUnit4::class)
class ComposerSkillsDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    private fun find(match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        // Removed Compose nodes can linger in the cache long after they left the screen.
        if (android.os.Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
        fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? =
            if (n == null || match(n)) n else (0 until n.childCount).firstNotNullOfOrNull { walk(n.getChild(it)) }
        return walk(instrumentation.uiAutomation.rootInActiveWindow)
    }
    private fun chip(name: String) = find { n -> n.isClickable && !n.isEditable && listOfNotNull(n.text, n.contentDescription).any { name in it } ||
        n.text?.toString() == name }
    private fun <T : Any> await(what: String, get: () -> T?): T {
        val end = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < end) { get()?.let { return it }; SystemClock.sleep(50) }
        throw AssertionError("Timed out: $what")
    }
    private fun bounds(n: AccessibilityNodeInfo) = Rect().also(n::getBoundsInScreen)

    @Test fun skillsSitAboveTheFieldAndAreRemovedOneByOne() {
        var skills by mutableStateOf(emptyList<String>())
        ActivityScenario.launch(ChatListTestActivity::class.java).use { scenario ->
            scenario.onActivity { a -> a.setContent { HarnessTheme(dynamicColor = false) { Surface(Modifier.fillMaxSize().systemBarsPadding()) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Bottom) {
                    MessageComposer(false, TextFieldValue(), skills, {}, { skills = skills - it }, {}, {}, {}, {})
                }
            } } } }
            val width = bounds(await("field") { find { it.isEditable } }).width()
            instrumentation.runOnMainSync { skills = listOf("git", "debug") }
            val git = await("first chip") { chip("git") }
            await("second chip") { chip("debug") }
            SystemClock.sleep(400)
            val field = bounds(find { it.isEditable }!!)
            assertEquals("The text field keeps its width", width, field.width())
            assertTrue("Chips sit above the field", bounds(git).centerY() < field.top)
            var node: AccessibilityNodeInfo? = chip("git")
            while (node != null && !node.isClickable) node = node.parent
            assertTrue(node!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            await("only one left") { skills.takeIf { it == listOf("debug") } }
        }
    }
}

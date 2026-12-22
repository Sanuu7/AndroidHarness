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
import com.androidharness.app.R
import com.androidharness.app.data.AppSettings
import com.androidharness.app.data.SettingsRepository
import com.androidharness.app.tools.AppSettingsChangeTool
import com.androidharness.app.tools.ToolContext
import com.androidharness.app.workspace.FileFs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import com.androidharness.app.ui.chat.components.MessageComposer
import com.androidharness.app.ui.theme.HarnessTheme
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** The mic beside send can be hidden, and dictation then starts from the + menu (#159). */
@RunWith(AndroidJUnit4::class)
class ComposerMicButtonDeviceTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private fun text(id: Int) = instrumentation.targetContext.getString(id)

    private fun find(match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        // Removed Compose nodes can linger in the cache long after they left the screen.
        if (android.os.Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
        fun walk(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (n == null) return null
            if (match(n)) return n
            for (i in 0 until n.childCount) walk(n.getChild(i))?.let { return it }
            return null
        }
        return instrumentation.uiAutomation.windows.firstNotNullOfOrNull { walk(it.root) } ?: walk(instrumentation.uiAutomation.rootInActiveWindow)
    }
    private fun described(id: Int) = find { it.contentDescription?.toString() == text(id) }
    private fun labelled(id: Int) = find { it.text?.toString() == text(id) }
    private fun <T : Any> await(what: String, get: () -> T?): T {
        val end = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < end) { get()?.let { return it }; SystemClock.sleep(50) }
        throw AssertionError("Timed out: $what")
    }
    private fun click(node: AccessibilityNodeInfo) {
        var n: AccessibilityNodeInfo? = node
        while (n != null && !n.isClickable) n = n.parent
        assertTrue(requireNotNull(n).performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }
    private fun fieldWidth() = find { it.isEditable }?.let { Rect().also(it::getBoundsInScreen).width() } ?: 0

    @Test fun hiddenMicFreesItsSpaceAndMovesToThePlusMenuButReturnsWhileListening() {
        instrumentation.uiAutomation.serviceInfo = instrumentation.uiAutomation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        var show by mutableStateOf(true)
        var listening by mutableStateOf(false)
        var engine by mutableStateOf(AppSettings.VOICE_ENGINE_INBUILT)
        val lockedStarts = mutableListOf<Boolean>()
        ActivityScenario.launch(ChatListTestActivity::class.java).use { scenario ->
            scenario.onActivity { activity -> activity.setContent {
                HarnessTheme(dynamicColor = false) { Surface(Modifier.fillMaxSize().systemBarsPadding()) {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Bottom) {
                        MessageComposer(false, TextFieldValue(), emptyList(), {}, {}, {}, {}, {}, {}, chatOnly = true,
                            voiceEngine = engine, isInbuiltListening = listening, showMicButton = show,
                            onToggleInbuiltVoice = { listening = !listening }, onStartGroqRecord = { lockedStarts += it })
                    }
                } }
            } }
            await("mic shown by default") { described(R.string.settings_page_voice_title) }
            val before = fieldWidth()
            click(await("plus") { described(R.string.ui_message_actions) })
            await("menu") { labelled(R.string.ui_any_file) }
            assertNull("The menu item is only for a hidden mic", labelled(R.string.composer_voice_input))
            click(requireNotNull(labelled(R.string.ui_any_file)))

            instrumentation.runOnMainSync { show = false }
            await("mic hidden") { (described(R.string.settings_page_voice_title) == null).takeIf { it } }
            await("field takes the space") { (fieldWidth() > before).takeIf { it } }

            click(await("plus") { described(R.string.ui_message_actions) })
            click(await("voice item") { labelled(R.string.composer_voice_input) })
            await("stop button while listening") { described(R.string.ui_stop_voice_input) }.let(::click)
            await("hidden again") { (described(R.string.ui_stop_voice_input) == null && described(R.string.settings_page_voice_title) == null).takeIf { it } }

            instrumentation.runOnMainSync { engine = "groq" }
            click(await("plus") { described(R.string.ui_message_actions) })
            click(await("voice item") { labelled(R.string.composer_voice_input) })
            await("locked recording") { lockedStarts.toList().takeIf { it.isNotEmpty() } }
            assertEquals(listOf(true), lockedStarts)
        }
    }

    @Test fun agentSettingsToolSavesTheSwitchBothWays() = runBlocking {
        val repository = SettingsRepository(instrumentation.targetContext)
        val original = repository.settings.first().showMicButton
        val tool = AppSettingsChangeTool(repository) { repository.settings.first() }
        val ctx = ToolContext(FileFs(instrumentation.targetContext.cacheDir))
        try {
            repository.setShowMicButton(true)
            for (value in listOf(false, true)) {
                val args = Json.parseToJsonElement("""{"changes":[{"key":"show_mic_button","value":"$value"}]}""").jsonObject
                val result = tool.execute(args, ctx)
                assertTrue(result.output, result.ok)
                assertEquals(value, repository.settings.first().showMicButton)
            }
        } finally { repository.setShowMicButton(original) }
    }
}

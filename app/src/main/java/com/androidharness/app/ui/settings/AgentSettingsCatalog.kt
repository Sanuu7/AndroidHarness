package com.androidharness.app.ui.settings

import androidx.annotation.StringRes
import com.androidharness.app.R
import com.androidharness.app.agent.PermissionMode
import com.androidharness.app.caveman.CavemanIntensity
import com.androidharness.app.data.AppSettings
import com.androidharness.app.data.ChatStartMode
import com.androidharness.app.data.CodeStartMode
import com.androidharness.app.data.ConversationConfig
import com.androidharness.app.data.CustomSettingsSections
import com.androidharness.app.data.CustomThemePalette
import com.androidharness.app.data.ImageFrequency
import com.androidharness.app.data.LiveModeSettings
import com.androidharness.app.data.ProgressBarStyle
import com.androidharness.app.data.RUMBLE_MAX_SPACING_MS
import com.androidharness.app.data.RUMBLE_MIN_SPACING_MS
import com.androidharness.app.data.RumbleEngine
import com.androidharness.app.data.SearchDepth
import com.androidharness.app.data.SettingsRepository
import com.androidharness.app.data.StartScreen
import com.androidharness.app.data.SteeringMode
import com.androidharness.app.data.ThemeMode
import com.androidharness.app.data.ThemePalette
import com.androidharness.app.data.WorkspaceLayoutMode
import com.androidharness.app.data.parseThemeHex
import com.androidharness.app.data.themeHex
import java.util.Locale

/** How a setting's value is shaped. Values travel as canonical strings. */
internal sealed interface SettingKind {
    data object Toggle : SettingKind
    data class Range(val min: Double, val max: Double, val unit: RangeUnit, val wholeNumber: Boolean = false) : SettingKind
    data class Choice(
        val options: (AppSettings) -> List<String>,
        val labels: Map<String, Int> = emptyMap(),
        /** Other spellings the model may use, mapped to an option, like a saved palette's name to its custom: id. */
        val aliases: (AppSettings) -> Map<String, String> = { emptyMap() },
    ) : SettingKind
    data class Text(val maxLength: Int) : SettingKind
}

internal enum class RangeUnit(val suffix: String) { PERCENT("%"), MS(" ms"), SECONDS(" s"), MINUTES(" min"), SPEED("x"), COUNT(""), TOKENS(" tokens") }

/**
 * One app setting the agent can read and change from a conversation.
 *
 * [key] is the stable name the model uses. [about] is English for the model;
 * [title] is what the change card shows, next to the page title for context,
 * unless [name] gives one for an entry made at runtime, like a skill.
 *
 * Every setting sits in one of three tiers:
 * - ordinary: applies at once when the user allows settings changes, with Undo on the card;
 * - [sensitive]: anything that widens what the agent may do, shares data between
 *   areas or sends it off the phone, or weakens privacy. It waits for the user's
 *   approval in every mode, Full access included;
 * - [userOnlyValues]: values the agent may never pick, even with approval, such as
 *   raising its own permissions or switching on something behind a warning dialog.
 *   The card links the user to the setting instead.
 */
internal class AgentSetting(
    val key: String,
    @StringRes val title: Int,
    val page: SettingsPage,
    val kind: SettingKind,
    val about: String,
    @StringRes val anchor: Int? = null,
    val keywords: String = "",
    val sensitive: Boolean = false,
    /** Another setting (key to value) that must also be set when this one is turned on, or it has no effect. */
    val requires: Pair<String, String>? = null,
    /**
     * Values only the user may choose. The agent can read them and can leave them
     * alone, but a request to set one is refused and sent to the user instead.
     */
    val userOnlyValues: Set<String> = emptySet(),
    val name: String? = null,
    val read: (AppSettings) -> String,
    val write: suspend (SettingsRepository, String) -> Unit,
) {
    /** The canonical form of [input], or a message explaining what is allowed. */
    fun normalize(input: String, settings: AppSettings): Result<String> {
        val raw = input.trim()
        return when (kind) {
            SettingKind.Toggle -> when (raw.lowercase(Locale.ROOT)) {
                "true", "on", "yes", "1", "enable", "enabled" -> Result.success("true")
                "false", "off", "no", "0", "disable", "disabled" -> Result.success("false")
                else -> fail("$key is on/off: use true or false.")
            }
            is SettingKind.Range -> {
                val number = raw.removeSuffix(kind.unit.suffix.trim()).removeSuffix("%").trim().toDoubleOrNull()
                if (number == null || !number.isFinite() || number < kind.min || number > kind.max) fail("$key must be a number from ${format(kind.min)} to ${format(kind.max)}${kind.unit.suffix}.")
                else if (kind.wholeNumber && number % 1.0 != 0.0) fail("$key must be a whole number.")
                else Result.success(format(number))
            }
            is SettingKind.Choice -> {
                val options = kind.options(settings)
                val aliases = kind.aliases(settings).filterValues { it in options }
                fun norm(value: String) = value.lowercase(Locale.ROOT).replace(' ', '_').replace('-', '_')
                options.firstOrNull { norm(it) == norm(raw) }?.let { Result.success(it) }
                    ?: aliases.entries.firstOrNull { norm(it.key) == norm(raw) }?.let { Result.success(it.value) }
                    ?: run {
                        // Name saved palettes and other aliased options the way the user knows them, not by id.
                        val named = aliases.entries.associate { it.value to "\"${it.key}\"" }
                        fail("$key must be one of: ${options.joinToString { named[it] ?: it }}.")
                    }
            }
            is SettingKind.Text -> if (input.length > kind.maxLength) fail("$key is limited to ${kind.maxLength} characters.") else Result.success(input.trim())
        }
    }

    /** One line for the model: key, current value, allowed values, where it lives. */
    fun describe(settings: AppSettings): String {
        val allowed = when (kind) {
            SettingKind.Toggle -> "true|false"
            is SettingKind.Range -> "${format(kind.min)}..${format(kind.max)}${kind.unit.suffix}"
            is SettingKind.Choice -> kind.options(settings).let { options ->
                val named = kind.aliases(settings).entries.associate { it.value to it.key }
                options.joinToString("|") { option -> named[option]?.let { "$option \"$it\"" } ?: option }
            }
            is SettingKind.Text -> "text up to ${kind.maxLength} chars"
        }
        val current = read(settings).let { if (kind is SettingKind.Text) "\"${it.take(80)}${if (it.length > 80) "…" else ""}\"" else it }
        val limit = if (userOnlyValues.isNotEmpty()) " · only the user can set it to ${userOnlyValues.joinToString(" or ")}" else ""
        return "$key = $current ($allowed) · ${page.name}${if (sensitive) " · needs approval" else ""}$limit · $about"
    }

    private fun fail(message: String) = Result.failure<String>(IllegalArgumentException(message))
}

internal fun formatSettingNumber(value: Double): String =
    if (value % 1.0 == 0.0) value.toLong().toString() else "%.2f".format(Locale.ROOT, value).trimEnd('0').trimEnd('.')

private fun format(value: Double) = formatSettingNumber(value)
private fun bool(value: String) = value == "true"
private fun enumChoice(values: Array<out Enum<*>>, labels: Map<String, Int> = emptyMap()) =
    SettingKind.Choice({ values.map { it.name } }, labels)

private fun paletteChoice(settings: AppSettings): String = when {
    settings.activeCustomPaletteId != null && settings.customPalettes.any { it.id == settings.activeCustomPaletteId } -> "custom:${settings.activeCustomPaletteId}"
    settings.dynamicColor -> "WALLPAPER"
    else -> settings.colorPalette.name
}

internal object AgentSettingsCatalog {
    const val PALETTE = "color_palette"

    val all: List<AgentSetting> = listOf(
        // Appearance
        AgentSetting("theme_mode", R.string.settings_search_theme_title, SettingsPage.APPEARANCE,
            enumChoice(ThemeMode.entries.toTypedArray(), mapOf("SYSTEM" to R.string.settings_theme_system, "LIGHT" to R.string.settings_theme_light,
                "DARK" to R.string.settings_theme_dark, "AMOLED" to R.string.settings_theme_amoled)),
            "Light, dark, pure black AMOLED, or follow the system.", R.string.settings_anchor_theme, "dark mode light night black",
            read = { it.themeMode.name }, write = { r, v -> r.setThemeMode(ThemeMode.valueOf(v)) }),
        AgentSetting(PALETTE, R.string.theme_color_palette, SettingsPage.APPEARANCE,
            SettingKind.Choice({ s -> listOf("WALLPAPER") + ThemePalette.entries.map { it.name } + s.customPalettes.map { "custom:${it.id}" } },
                mapOf("WALLPAPER" to R.string.theme_wallpaper_colors) + ThemePalette.entries.associate { it.name to it.labelRes() },
                aliases = { s -> s.customPalettes.associate { it.name to "custom:${it.id}" } }),
            "App accent colors: WALLPAPER (dynamic), a preset, or a saved custom palette by its custom: id or name. " +
                "To make and apply a new one, use create_palette alone; it is applied as soon as it is saved.",
            R.string.settings_anchor_dynamic_color, "color colour accent dynamic material you wallpaper custom palette",
            read = ::paletteChoice, write = { r, v -> when {
                v == "WALLPAPER" -> r.setDynamicColor(true)
                v.startsWith("custom:") -> r.selectCustomPalette(v.removePrefix("custom:"))
                else -> r.setColorPalette(ThemePalette.valueOf(v))
            } }),
        AgentSetting("frosted_glass", R.string.glass_enable, SettingsPage.APPEARANCE, SettingKind.Toggle,
            "Frosted glass bars and sheets.", R.string.glass_title, "blur transparent glass",
            read = { it.harnessGlassEnabled.toString() }, write = { r, v -> r.setHarnessGlassEnabled(bool(v)) }),
        AgentSetting("liquid_glass", R.string.glass_liquid, SettingsPage.APPEARANCE, SettingKind.Toggle,
            "Liquid glass refraction on top of frosted glass. Reads as off while frosted glass is off; turning it on also turns frosted glass on.",
            R.string.glass_liquid, "refraction glass", requires = "frosted_glass" to "true",
            read = { (it.harnessLiquidGlass && it.harnessGlassEnabled).toString() }, write = { r, v -> r.setHarnessLiquidGlass(bool(v)) }),
        AgentSetting("glass_transparency", R.string.glass_transparency, SettingsPage.APPEARANCE, SettingKind.Range(0.0, 100.0, RangeUnit.PERCENT),
            "How see-through liquid glass is. Only takes effect while liquid glass is on.", R.string.glass_title, "glass opacity transparent",
            read = { format(Math.round(it.harnessGlassTransparency * 100.0).toDouble()) }, write = { r, v -> r.setHarnessGlassTransparency(v.toFloat() / 100f) }),
        AgentSetting("motion_blur", R.string.motion_blur_enable, SettingsPage.APPEARANCE, SettingKind.Toggle,
            "Motion blur while scrolling. A fast flick smears the moving content vertically; slow reading stays sharp. Needs Android 12 or later.",
            R.string.motion_blur_title, "motion blur scroll scrolling smear camera pan",
            read = { it.motionBlurEnabled.toString() }, write = { r, v -> r.setMotionBlurEnabled(bool(v)) }),
        AgentSetting("motion_blur_intensity", R.string.motion_blur_intensity, SettingsPage.APPEARANCE, SettingKind.Range(0.0, 100.0, RangeUnit.PERCENT),
            "How strong the scroll motion blur is. Only takes effect while motion blur is on.",
            R.string.motion_blur_title, "motion blur strength intensity amount", requires = "motion_blur" to "true",
            read = { format(Math.round(it.motionBlurIntensity * 100.0).toDouble()) }, write = { r, v -> r.setMotionBlurIntensity(v.toFloat() / 100f) }),
        AgentSetting("canvas", R.string.theme_canvas_enabled, SettingsPage.APPEARANCE, SettingKind.Toggle,
            "Show the Harness Canvas background image (the image itself is picked on the page).", R.string.theme_canvas_title, "background wallpaper image canvas",
            read = { it.harnessCanvas.enabled.toString() }, write = { r, v -> r.updateHarnessCanvas { c -> c.copy(enabled = bool(v)) } }),
        AgentSetting("canvas_dim", R.string.theme_canvas_dim, SettingsPage.APPEARANCE, SettingKind.Range(0.0, 100.0, RangeUnit.PERCENT),
            "How much the canvas image is dimmed.", R.string.theme_canvas_title, "background dim darken",
            read = { format(Math.round(it.harnessCanvas.dim * 100.0).toDouble()) }, write = { r, v -> r.updateHarnessCanvas { c -> c.copy(dim = v.toFloat() / 100f) } }),
        AgentSetting("canvas_in_chat", R.string.theme_canvas_chat, SettingsPage.APPEARANCE, SettingKind.Toggle,
            "Show the Harness Canvas behind Chat conversations.", keywords = "background wallpaper image canvas chat",
            read = { it.harnessCanvas.chat.toString() }, write = { r, v -> r.updateHarnessCanvas { c -> c.copy(chat = bool(v)) } }),
        AgentSetting("canvas_in_code", R.string.theme_canvas_code, SettingsPage.APPEARANCE, SettingKind.Toggle,
            "Show the Harness Canvas behind Code conversations.", keywords = "background wallpaper image canvas code",
            read = { it.harnessCanvas.code.toString() }, write = { r, v -> r.updateHarnessCanvas { c -> c.copy(code = bool(v)) } }),
        AgentSetting("progress_bar_style", R.string.settings_search_progress_bar_title, SettingsPage.APPEARANCE, enumChoice(ProgressBarStyle.entries.toTypedArray()),
            "Flat or squiggly progress bars.", R.string.settings_anchor_progress_bar_style, "progress wavy squiggly",
            read = { it.progressBarStyle.name }, write = { r, v -> r.setProgressBarStyle(ProgressBarStyle.valueOf(v)) }),
        AgentSetting("workspace_layout", R.string.settings_search_layout_title, SettingsPage.APPEARANCE, enumChoice(WorkspaceLayoutMode.entries.toTypedArray()),
            "Desktop workspace on wide screens, or phone screens.", R.string.settings_anchor_layout, "desktop tablet layout",
            read = { it.workspaceLayout.name }, write = { r, v -> r.setWorkspaceLayout(WorkspaceLayoutMode.valueOf(v)) }),
        // AH Rumble
        AgentSetting("rumble", R.string.rumble_title, SettingsPage.RUMBLE, SettingKind.Toggle,
            "Haptic pulses as the agent moves through a turn.", R.string.rumble_title, "haptics vibration vibrate",
            read = { it.rumbleEnabled.toString() }, write = { r, v -> r.setRumbleEnabled(bool(v)) }),
        AgentSetting("rumble_strength", R.string.rumble_strength, SettingsPage.RUMBLE, SettingKind.Range(0.0, 100.0, RangeUnit.PERCENT),
            "Vibration strength.", keywords = "haptics vibration intensity strong weak",
            read = { it.rumbleStrength.toString() }, write = { r, v -> r.setRumbleStrength(v.toDouble().toInt()) }),
        AgentSetting("rumble_smoothness", R.string.rumble_feel, SettingsPage.RUMBLE, SettingKind.Range(0.0, 100.0, RangeUnit.PERCENT),
            "0 is a crisp tick, 100 a long soft swell.", keywords = "haptics feel crisp smooth soft",
            read = { it.rumbleSmoothness.toString() }, write = { r, v -> r.setRumbleSmoothness(v.toDouble().toInt()) }),
        AgentSetting("rumble_engine", R.string.rumble_engine_title, SettingsPage.RUMBLE,
            enumChoice(RumbleEngine.entries.toTypedArray(), mapOf("AUTO" to R.string.rumble_engine_auto, "SYSTEM" to R.string.rumble_engine_system, "CUSTOM" to R.string.rumble_engine_custom)),
            "Which haptic engine plays the pulses.", R.string.rumble_engine_title, "haptics engine",
            read = { it.rumbleEngine.name }, write = { r, v -> r.setRumbleEngine(RumbleEngine.valueOf(v)) }),
        AgentSetting("rumble_in_chat", R.string.rumble_in_chat, SettingsPage.RUMBLE, SettingKind.Toggle,
            "Rumble in Chat conversations.", keywords = "haptics chat",
            read = { it.rumbleInChat.toString() }, write = { r, v -> r.setRumbleInChat(bool(v)) }),
        AgentSetting("rumble_in_code", R.string.rumble_in_code, SettingsPage.RUMBLE, SettingKind.Toggle,
            "Rumble in Code conversations.", R.string.rumble_in_code, "haptics code",
            read = { it.rumbleInCode.toString() }, write = { r, v -> r.setRumbleInCode(bool(v)) }),
        AgentSetting("rumble_flow", R.string.rumble_flow_title, SettingsPage.RUMBLE, SettingKind.Toggle,
            "A smooth rumble while a Chat reply streams in.", R.string.rumble_flow_title, "haptics streaming flow",
            read = { it.rumbleFlow.toString() }, write = { r, v -> r.setRumbleFlow(bool(v)) }),
        AgentSetting("rumble_spacing", R.string.rumble_spacing, SettingsPage.RUMBLE,
            SettingKind.Range(RUMBLE_MIN_SPACING_MS.toDouble(), RUMBLE_MAX_SPACING_MS.toDouble(), RangeUnit.MS),
            "Pulses closer together than this are dropped.", keywords = "haptics spacing gap",
            read = { it.rumbleSpacingMs.toString() }, write = { r, v -> r.setRumbleSpacing(v.toDouble().toInt()) }),
        AgentSetting("rumble_battery_saver", R.string.rumble_battery_saver, SettingsPage.RUMBLE, SettingKind.Toggle,
            "Pause rumble while battery saver is on.", keywords = "haptics battery",
            read = { it.rumbleSkipOnBatterySaver.toString() }, write = { r, v -> r.setRumbleSkipOnBatterySaver(bool(v)) }),
        // Chat options
        AgentSetting("start_screen", R.string.settings_start_screen, SettingsPage.CHAT_OPTIONS, enumChoice(StartScreen.entries.toTypedArray(),
            mapOf("LAST_SELECTED" to R.string.settings_start_last_selected)),
            "What the app opens to: CODE, CHAT, or the last one used.", R.string.settings_start_screen, "launch open startup",
            read = { it.startScreen.name }, write = { r, v -> r.setStartScreen(StartScreen.valueOf(v)) }),
        AgentSetting("chat_start", R.string.settings_chat_start, SettingsPage.CHAT_OPTIONS, enumChoice(ChatStartMode.entries.toTypedArray(),
            mapOf("NEW_CHAT" to R.string.settings_chat_start_new, "LAST_CHAT" to R.string.settings_chat_start_last)),
            "Chat opens a new chat or continues the last one.", R.string.settings_chat_start, "resume continue new chat",
            read = { it.chatStart.name }, write = { r, v -> r.setChatStart(ChatStartMode.valueOf(v)) }),
        AgentSetting("code_start", R.string.settings_start_code, SettingsPage.CODING, enumChoice(CodeStartMode.entries.toTypedArray(),
            mapOf("NEW_CODE" to R.string.settings_start_code_new, "LAST_CODE" to R.string.settings_start_code_last)),
            "Code opens a new conversation or continues the last one.", R.string.settings_start_code, "resume continue code",
            read = { it.codeStart.name }, write = { r, v -> r.setCodeStart(CodeStartMode.valueOf(v)) }),
        AgentSetting("code_search_chat_chats", R.string.code_search_chat_chats, SettingsPage.CODING, SettingKind.Toggle,
            "Let Code find and read past Chat conversations when the user asks about them.",
            R.string.code_search_chat_chats, "history past conversations search chat chats cross share recall",
            sensitive = true, read = { it.codeSearchChatChats.toString() }, write = { r, v -> r.setCodeSearchChatChats(bool(v)) }),
        AgentSetting("chat_instructions", R.string.chat_global_instructions, SettingsPage.CHAT_OPTIONS, SettingKind.Text(ConversationConfig.MAX_INSTRUCTIONS_CHARS),
            "Custom instructions added to every Chat conversation.", R.string.chat_global_instructions, "custom instructions persona system prompt",
            sensitive = true, read = { it.chatInstructions }, write = { r, v -> r.setChatInstructions(v) }),
        AgentSetting("search_depth", R.string.ui_search_depth, SettingsPage.CHAT_OPTIONS, enumChoice(SearchDepth.entries.toTypedArray(),
            mapOf("OFF" to R.string.ui_search_depth_off, "INSTANT" to R.string.ui_search_depth_instant, "DEEP" to R.string.ui_search_depth_deep,
                "AUTO" to R.string.ui_search_depth_auto, "DEEP_RESEARCH" to R.string.ui_search_depth_research, "MAX_RESEARCH" to R.string.ui_search_depth_max)),
            "Default web research effort for Chat.", keywords = "web research sources search",
            read = { it.searchDepth.name }, write = { r, v -> r.setSearchDepth(SearchDepth.valueOf(v)) }),
        AgentSetting("image_frequency", R.string.settings_image_frequency, SettingsPage.CHAT_OPTIONS, enumChoice(ImageFrequency.entries.toTypedArray(),
            mapOf("NONE" to R.string.chat_image_frequency_none, "LESS" to R.string.chat_image_frequency_less, "DEFAULT" to R.string.chat_image_frequency_default,
                "MORE" to R.string.chat_image_frequency_more, "ALWAYS" to R.string.chat_image_frequency_always)),
            "How often Chat answers include pictures.", keywords = "images pictures photos",
            read = { it.chatImageFrequency.name }, write = { r, v -> r.setChatImageFrequency(ImageFrequency.valueOf(v)) }),
        AgentSetting("chat_reminders", R.string.reminders_title, SettingsPage.CHAT_OPTIONS, SettingKind.Toggle,
            "Lets Chat set reminders that show as notifications.", keywords = "reminders remind alarm notification",
            read = { it.chatRemindersEnabled.toString() }, write = { r, v -> r.setChatRemindersEnabled(bool(v)) }),
        AgentSetting("chat_search_code_chats", R.string.chat_search_code_chats, SettingsPage.CHAT_OPTIONS, SettingKind.Toggle,
            "Let Chat find and read past Code conversations across projects when the user asks about them.",
            R.string.chat_search_code_chats, "history past conversations search code chats cross share recall",
            sensitive = true, read = { it.chatSearchCodeChats.toString() }, write = { r, v -> r.setChatSearchCodeChats(bool(v)) }),
        AgentSetting("keep_thinking_collapsed", R.string.chat_keep_thinking_collapsed, SettingsPage.CHAT_OPTIONS, SettingKind.Toggle,
            "Keep the model's thinking folded away while it streams.", keywords = "reasoning thoughts expand",
            read = { it.chatKeepThinkingCollapsed.toString() }, write = { r, v -> r.setChatKeepThinkingCollapsed(bool(v)) }),
        // Memory
        AgentSetting("memory", R.string.settings_memory, SettingsPage.MEMORY, SettingKind.Toggle,
            "Master switch for saved memories.", keywords = "remember recall memories",
            read = { it.memoryEnabled.toString() }, write = { r, v -> r.setMemoryEnabled(bool(v)) }),
        AgentSetting("chat_memory", R.string.memory_chat_enabled, SettingsPage.MEMORY, SettingKind.Toggle,
            "Memory in Chat.", keywords = "remember chat",
            read = { it.chatMemoryEnabled.toString() }, write = { r, v -> r.setSectionMemoryEnabled(com.androidharness.app.data.MemorySection.CHAT, bool(v)) }),
        AgentSetting("code_memory", R.string.memory_code_enabled, SettingsPage.MEMORY, SettingKind.Toggle,
            "Memory in Code.", keywords = "remember code",
            read = { it.codeMemoryEnabled.toString() }, write = { r, v -> r.setSectionMemoryEnabled(com.androidharness.app.data.MemorySection.CODE, bool(v)) }),
        AgentSetting("chat_recall_code_memory", R.string.memory_chat_cross, SettingsPage.MEMORY, SettingKind.Toggle,
            "Let Chat look up memories saved in Code.", keywords = "memory cross share chat code recall",
            sensitive = true, read = { it.chatRecallCodeMemory.toString() },
            write = { r, v -> r.setCrossSectionMemory(com.androidharness.app.data.MemorySection.CHAT, bool(v)) }),
        AgentSetting("code_recall_chat_memory", R.string.memory_code_cross, SettingsPage.MEMORY, SettingKind.Toggle,
            "Let Code look up memories saved in Chat.", keywords = "memory cross share chat code recall",
            sensitive = true, read = { it.codeRecallChatMemory.toString() },
            write = { r, v -> r.setCrossSectionMemory(com.androidharness.app.data.MemorySection.CODE, bool(v)) }),
        AgentSetting("memory_entry_unlimited", R.string.memory_entry_unlimited, SettingsPage.MEMORY, SettingKind.Toggle,
            "Remove the per-entry character limit for Chat and Code memories. Off by default.",
            keywords = "memory unlimited characters length size limit",
            read = { it.memoryEntryUnlimited.toString() }, write = { r, v -> r.setMemoryEntryUnlimited(bool(v)) }),
        AgentSetting("memory_entry_max_chars", R.string.memory_entry_max_chars, SettingsPage.MEMORY,
            SettingKind.Range(1.0, Int.MAX_VALUE.toDouble(), RangeUnit.COUNT, wholeNumber = true),
            "Characters per memory when memory_entry_unlimited is false; default 600. Existing entries are kept.",
            keywords = "memory custom characters length size maximum limit",
            read = { it.memoryEntryMaxChars.toString() }, write = { r, v -> r.setMemoryEntryMaxChars(v.toInt()) }),
        // Agent
        AgentSetting("permission_mode", R.string.settings_search_permission_mode_title, SettingsPage.AGENT, enumChoice(PermissionMode.entries.toTypedArray()),
            "Default approvals for Code: CONFIRM_ALL, CONFIRM_RISKY, FULL_AUTO, FULL_ACCESS. You can make it stricter with the user's approval; " +
                "only the user can loosen it to FULL_AUTO or FULL_ACCESS.", R.string.settings_anchor_default_permission,
            "approvals permissions full access auto", sensitive = true, userOnlyValues = setOf("FULL_AUTO", "FULL_ACCESS"),
            read = { it.permissionMode.name }, write = { r, v -> r.setPermissionMode(PermissionMode.valueOf(v)) }),
        AgentSetting("max_iterations", R.string.settings_search_tool_iterations_title, SettingsPage.AGENT, SettingKind.Range(0.0, 1_000.0, RangeUnit.COUNT),
            "Tool steps per run; 0 is unlimited.", R.string.settings_anchor_tool_iterations, "steps limit loops",
            read = { it.maxIterations.toString() }, write = { r, v -> r.setMaxIterations(v.toDouble().toInt()) }),
        AgentSetting("max_context", R.string.settings_search_max_context_title, SettingsPage.AGENT, SettingKind.Range(8_000.0, 2_000_000.0, RangeUnit.TOKENS),
            "Context cap in tokens before older messages are compacted.", R.string.settings_anchor_max_context, "context window tokens compact",
            read = { it.maxContextTokens.toString() }, write = { r, v -> r.setMaxContextTokens(v.toDouble().toInt()) }),
        AgentSetting("auto_compact", R.string.auto_compact_title, SettingsPage.AGENT,
            SettingKind.Range(0.0, 2_000_000.0, RangeUnit.TOKENS, wholeNumber = true),
            "Context size that triggers an automatic compact; 0 lets the app decide. Values from 1 to 1023 are raised to 1024.",
            R.string.auto_compact_title, "compact compaction summarize context threshold",
            read = { it.autoCompactTokens.toString() }, write = { r, v -> r.setAutoCompactTokens(v.toInt().let { n -> if (n in 1..1_023) 1_024 else n }) }),
        AgentSetting("resume_prompt", R.string.resume_prompt_title, SettingsPage.AGENT, SettingKind.Text(com.androidharness.app.agent.RunRecovery.MAX_PROMPT_CHARS),
            "The message sent to the agent to continue an interrupted run. Empty restores the built-in message.",
            R.string.resume_prompt_title, "resume continue interrupted retry recovery prompt",
            sensitive = true, read = { it.resumePrompt }, write = { r, v -> r.setResumePrompt(v) }),
        AgentSetting("auto_continue_questions", R.string.auto_continue_title, SettingsPage.AGENT, SettingKind.Toggle,
            "Code questions the user leaves unanswered for 5 minutes continue with the recommended option. Off makes them wait for the user.",
            R.string.auto_continue_title, "question ask continue automatically recommended timeout wait answer",
            sensitive = true, read = { it.autoContinueQuestions.toString() }, write = { r, v -> r.setAutoContinueQuestions(bool(v)) }),
        AgentSetting("steering", R.string.settings_anchor_steering, SettingsPage.AGENT,
            enumChoice(SteeringMode.entries.toTypedArray(), mapOf("AH_AUTO" to R.string.steering_mode_auto, "AFTER_TASK" to R.string.steering_mode_after_task)),
            "AH_AUTO reads messages sent mid-task at the next step; AFTER_TASK waits for the task to end.", R.string.settings_anchor_steering, "steer queue messages",
            read = { it.steeringMode.name }, write = { r, v -> r.setSteeringMode(SteeringMode.valueOf(v)) }),
        AgentSetting("stream_stall_timeout", R.string.stall_timeout_title, SettingsPage.AGENT,
            SettingKind.Range(0.0, com.androidharness.app.agent.StreamRetrier.MAX_STALL_TIMEOUT_SECONDS.toDouble(), RangeUnit.SECONDS, wholeNumber = true),
            "Seconds a reply may send nothing before the task pauses. 0 never pauses; values from 1 to " +
                "${com.androidharness.app.agent.StreamRetrier.MIN_STALL_TIMEOUT_SECONDS - 1} are raised to ${com.androidharness.app.agent.StreamRetrier.MIN_STALL_TIMEOUT_SECONDS}.",
            R.string.stall_timeout_title, "stream stall timeout slow model silent pause wait longer stuck",
            read = { it.streamStallTimeoutSeconds.toString() },
            write = { r, v -> r.setStreamStallTimeoutSeconds(v.toInt().let { n ->
                if (n == com.androidharness.app.agent.StreamRetrier.STALL_TIMEOUT_NEVER) n else n.coerceAtLeast(com.androidharness.app.agent.StreamRetrier.MIN_STALL_TIMEOUT_SECONDS) }) }),
        AgentSetting("stream_file_writes_as_text", R.string.stream_writes_title, SettingsPage.AGENT, SettingKind.Toggle,
            "Ask models to stream large file writes as text so they show up live and do not stall.",
            R.string.stream_writes_title, "stream file writes text large files live stall",
            read = { it.streamFileWritesAsText.toString() }, write = { r, v -> r.setStreamFileWritesAsText(bool(v)) }),
        AgentSetting("defer_tools", R.string.defer_tools_title, SettingsPage.AGENT, SettingKind.Toggle,
            "Send only the main tools in full with each request and list the rest by name; the model loads others with tool_search when it needs them. Saves prompt tokens.",
            R.string.defer_tools_title, "defer tools load on demand tool search tokens context prompt size",
            read = { it.deferTools.toString() }, write = { r, v -> r.setDeferTools(bool(v)) }),
        AgentSetting("components_on_demand", R.string.components_on_demand_title, SettingsPage.AGENT, SettingKind.Toggle,
            "Keep the JSON shapes of rarer rich answer components out of every prompt; the model reads them with visual_guide when it first uses one.",
            R.string.components_on_demand_title, "rich components layouts catalog on demand tokens context prompt size",
            read = { it.componentsOnDemand.toString() }, write = { r, v -> r.setComponentsOnDemand(bool(v)) }),
        AgentSetting("persistent_mode", R.string.persistent_mode_title, SettingsPage.AGENT, SettingKind.Toggle,
            "Universal Persistent Mode: every new Code task keeps running, turn after turn, until a separate check says it is done. " +
                "Works with any tool-capable model and stops when the task is done, the budget runs out or the user stops it.",
            R.string.persistent_mode_title, "persistent mode autonomous continue until done goal loop uninterrupted",
            sensitive = true, read = { it.persistentMode.toString() }, write = { r, v -> r.setPersistentMode(bool(v)) }),
        AgentSetting("tips", R.string.tips_setting_title, SettingsPage.AGENT, SettingKind.Toggle,
            "Occasional tips while the agent works.", R.string.tips_setting_title, "hints tips help",
            read = { it.runTipsEnabled.toString() }, write = { r, v -> r.setRunTipsEnabled(bool(v)) }),
        AgentSetting("show_live_code", R.string.settings_search_show_live_code_title, SettingsPage.CHAT, SettingKind.Toggle,
            "Stream file edits as live code in Code.", R.string.settings_anchor_show_live_code, "live code preview edits",
            read = { it.showLiveCode.toString() }, write = { r, v -> r.setShowLiveCode(bool(v)) }),
        AgentSetting("show_todo_list", R.string.show_todo_title, SettingsPage.CHAT, SettingKind.Toggle,
            "Show the agent's to-do list in Code. Off only hides it; the agent still keeps one.",
            R.string.show_todo_title, "todo tasks checklist plan progress hide",
            read = { it.showTodoList.toString() }, write = { r, v -> r.setShowTodoList(bool(v)) }),
        AgentSetting("repo_map", R.string.settings_search_repo_map_title, SettingsPage.CHAT, SettingKind.Toggle,
            "Give the Code agent a compact symbol map of the project.", R.string.settings_anchor_repo_map, "symbols index map",
            read = { it.repoMapEnabled.toString() }, write = { r, v -> r.setRepoMapEnabled(bool(v)) }),
        AgentSetting("dual_planning", R.string.settings_search_dual_planning_title, SettingsPage.MODELS, SettingKind.Toggle,
            "Separate planning and execution models (models are picked on the page).", R.string.settings_anchor_dual_planning, "plan model execute two models",
            read = { it.planningModelsEnabled.toString() }, write = { r, v -> r.setPlanningModelsEnabled(bool(v)) }),
        // Sub-agents
        AgentSetting("subagents_enabled", R.string.subagents_enable_title, SettingsPage.SUBAGENT, SettingKind.Toggle,
            "Master switch for subagents. Off removes the subagent tools and stops running subagents. You can turn it off for the user but never back on.",
            R.string.subagents_enable_title, "subagent sub-agent subagents disable off turn off delegate task parallel", userOnlyValues = setOf("true"),
            read = { it.subagentsEnabled.toString() }, write = { r, v -> r.setSubagentsEnabled(bool(v)) }),
        AgentSetting("subagent_action_tools", R.string.settings_search_subagent_tools_title, SettingsPage.SUBAGENT, SettingKind.Toggle,
            "Let subagents use the main agent's tools in Act mode, including edits, commands, plugins and MCP, under the same permission mode. " +
                "Off keeps them read-only. Background subagents are always read-only.", R.string.settings_anchor_subagent_tools, "subagent edit commands plugin mcp permission", sensitive = true,
            read = { it.subagentFullAccess.toString() }, write = { r, v -> r.setSubagentFullAccess(bool(v)) }),
        AgentSetting("background_subagents", R.string.subagents_allow_background, SettingsPage.SUBAGENT, SettingKind.Toggle,
            "Allow read-only subagents to keep working in the background.", keywords = "subagent background delegation",
            read = { it.backgroundSubagents.toString() }, write = { r, v -> r.setBackgroundSubagents(bool(v)) }),
        AgentSetting("subagent_notifications", R.string.subagents_notify_completion, SettingsPage.SUBAGENT, SettingKind.Toggle,
            "Notify when a background subagent finishes.", keywords = "subagent notification done",
            read = { it.subagentCompletionNotifications.toString() }, write = { r, v -> r.setSubagentCompletionNotifications(bool(v)) }),
        // Caveman
        AgentSetting("caveman", R.string.settings_page_caveman_title, SettingsPage.CAVEMAN, SettingKind.Toggle,
            "Install or remove the Caveman token-saving reply style.", keywords = "caveman install brevity tokens short",
            read = { it.cavemanInstalled.toString() }, write = { r, v -> r.setCavemanInstalled(bool(v)) }),
        AgentSetting("caveman_level", R.string.as_caveman_level, SettingsPage.CAVEMAN, enumChoice(CavemanIntensity.entries.toTypedArray()),
            "How terse Caveman replies are; needs caveman installed.", keywords = "caveman intensity lite full ultra",
            read = { it.cavemanIntensity.name }, write = { r, v -> r.setCavemanIntensity(CavemanIntensity.valueOf(v)) }),
        AgentSetting("caveman_classical_chinese", R.string.settings_caveman_classical_chinese, SettingsPage.CAVEMAN, SettingKind.Toggle,
            "Caveman in classical Chinese (wenyan).", keywords = "caveman wenyan chinese",
            read = { it.cavemanWenyan.toString() }, write = { r, v -> r.setCavemanWenyan(bool(v)) }),
        // Voice
        AgentSetting("speech_to_text", R.string.settings_search_stt_title, SettingsPage.VOICE,
            SettingKind.Choice({ listOf(AppSettings.VOICE_ENGINE_INBUILT) + com.androidharness.app.data.audio.VoicePresets.presets.map { it.id } }),
            "Voice input engine: inbuilt Android, or a configured voice provider id (groq, openai, elevenlabs, deepgram, assemblyai, or a custom endpoint). " +
                "A provider sends the user's recordings to that service.", R.string.settings_anchor_stt, "voice dictation whisper microphone transcript provider",
            sensitive = true, read = { it.voiceEngine }, write = { r, v -> r.setVoiceEngine(v) }),
        AgentSetting("text_to_speech", R.string.settings_search_tts_title, SettingsPage.VOICE,
            SettingKind.Choice({ listOf(AppSettings.TTS_ENGINE_SYSTEM) + com.androidharness.app.data.audio.VoicePresets.presets.filter { it.supportsTts }.map { it.id } }),
            "Read-aloud engine: system Android voice, or a configured voice provider id (groq, openai, elevenlabs, deepgram, cartesia, or a custom endpoint). " +
                "A provider receives the text it reads.", R.string.settings_anchor_tts, "read aloud voice speech provider",
            sensitive = true, read = { it.ttsEngine }, write = { r, v -> r.setTtsEngine(v) }),
        AgentSetting("speech_speed", R.string.settings_tts_speed, SettingsPage.VOICE, SettingKind.Range(0.5, 2.0, RangeUnit.SPEED),
            "Read-aloud speed multiplier.", R.string.settings_anchor_tts, "read aloud rate fast slow",
            read = { format(it.ttsSpeed.toDouble()) }, write = { r, v -> r.setTtsSpeed(v.toFloat()) }),
        AgentSetting("always_read_aloud", R.string.settings_tts_always_speak, SettingsPage.VOICE, SettingKind.Toggle,
            "Read every finished reply aloud automatically.", R.string.settings_anchor_tts, "read aloud automatic speak",
            read = { it.ttsAlwaysSpeak.toString() }, write = { r, v -> r.setTtsAlwaysSpeak(bool(v)) }),
        AgentSetting("groq_whisper_model", R.string.settings_anchor_whisper, SettingsPage.VOICE,
            SettingKind.Choice({ com.androidharness.app.data.audio.VoicePresets.groqSttModels }),
            "Groq Whisper model for voice input: whisper-large-v3 is the most accurate, the turbo model is faster.",
            R.string.settings_anchor_whisper, "voice dictation whisper groq model turbo accurate fast",
            read = { it.groqWhisperModel }, write = { r, v -> r.setGroqWhisperModel(v) }),
        AgentSetting("show_mic_button", R.string.settings_voice_mic_button, SettingsPage.VOICE, SettingKind.Toggle,
            "Show the mic button beside send in the message field. When off, voice input moves into the + button menu.", R.string.settings_voice_mic_button, "voice mic microphone button hide show dictation composer accidental tap",
            read = { it.showMicButton.toString() }, write = { r, v -> r.setShowMicButton(bool(v)) }),
        AgentSetting("voice_auto_send", R.string.settings_voice_auto_send, SettingsPage.VOICE, SettingKind.Toggle,
            "Send the prompt automatically once the user stops speaking, without waiting for the send button. Works with the locked Groq recording (auto-stops after the silence timeout) and the inbuilt recognizer (finishes on silence).", R.string.settings_anchor_auto_send, "voice auto send dictation automatic prompt silence",
            read = { it.voiceAutoSend.toString() }, write = { r, v -> r.setVoiceAutoSend(bool(v)) }),
        AgentSetting("voice_auto_send_timeout", R.string.settings_voice_auto_send_timeout, SettingsPage.VOICE,
            SettingKind.Range(1000.0, 5000.0, RangeUnit.MS, wholeNumber = true),
            "Milliseconds of silence before auto-sending dictated text (1000 to 5000, 100ms steps — e.g. 1500 = 1.5s, 1700 = 1.7s, 2500 = 2.5s).", R.string.settings_anchor_auto_send, "voice auto send silence timeout seconds wait pause milliseconds",
            read = { it.voiceAutoSendTimeoutMs.toString() }, write = { r, v -> r.setVoiceAutoSendTimeoutMs(v.toDouble().toInt()) }),
        AgentSetting("voice_auto_send_show_in_plus", R.string.settings_voice_auto_send_show_in_plus, SettingsPage.VOICE, SettingKind.Toggle,
            "Offer the Auto Send switch inside the + button menu of the composer for a quick toggle.", R.string.settings_anchor_auto_send, "voice auto send plus menu shortcut composer",
            read = { it.voiceAutoSendShowInPlus.toString() }, write = { r, v -> r.setVoiceAutoSendShowInPlus(bool(v)) }),
        // Live Mode
        AgentSetting("live_mode", R.string.live_settings_enable, SettingsPage.LIVE_MODE, SettingKind.Toggle,
            "Experimental hands-free voice conversation in Chat. Off by default.", R.string.live_settings_enable,
            "live mode voice conversation hands free talk experimental",
            read = { it.liveMode.enabled.toString() }, write = { r, v -> r.updateLiveMode { m -> m.copy(enabled = bool(v)) } }),
        AgentSetting("live_mode_abilities", R.string.live_settings_access, SettingsPage.LIVE_MODE,
            enumChoice(com.androidharness.app.data.LiveModeAccess.entries.toTypedArray(), mapOf("TALK" to R.string.live_access_talk,
                "READ" to R.string.live_access_read, "START_TASKS" to R.string.live_access_tasks)),
            "What Live Mode may do: TALK (no tools), READ (read files and search), START_TASKS (also hand tasks to the main agent).",
            R.string.live_settings_access, "live mode tools read start tasks talk only abilities",
            sensitive = true, read = { it.liveMode.access.name },
            write = { r, v -> r.updateLiveMode { m -> m.copy(access = com.androidharness.app.data.LiveModeAccess.valueOf(v)) } }),
        AgentSetting("live_speak_replies", R.string.live_settings_speak, SettingsPage.LIVE_MODE, SettingKind.Toggle,
            "Read each Live Mode reply aloud.", R.string.live_settings_speak, "live voice conversation speak read aloud reply",
            read = { it.liveMode.speakReplies.toString() }, write = { r, v -> r.updateLiveMode { m -> m.copy(speakReplies = bool(v)) } }),
        AgentSetting("live_silence", R.string.live_settings_silence, SettingsPage.LIVE_MODE,
            SettingKind.Range(LiveModeSettings.MIN_SILENCE_MS.toDouble(), LiveModeSettings.MAX_SILENCE_MS.toDouble(), RangeUnit.MS, wholeNumber = true),
            "How long the user can stop talking before Live Mode answers.", R.string.live_settings_silence, "live voice conversation pause silence wait cut off",
            read = { it.liveMode.silenceMs.toString() }, write = { r, v -> r.updateLiveMode { m -> m.copy(silenceMs = v.toInt()) } }),
        // Local models
        AgentSetting("local_model_agent_context", R.string.settings_local_models_system_tools, SettingsPage.LOCAL_MODELS, SettingKind.Toggle,
            "Give on-device models the Harness instructions and tools. Slower and heavier; off by default.",
            keywords = "local model on device offline instructions tools slow memory",
            sensitive = true, read = { it.localModelAgentContext.toString() }, write = { r, v -> r.setLocalModelAgentContext(bool(v)) }),
        AgentSetting("local_model_experimental", R.string.local_experimental_title, SettingsPage.LOCAL_MODELS, SettingKind.Toggle,
            "Experimental on-device model features. Turning them on shows a warning only the user can accept, so you can only turn them off.",
            R.string.local_experimental_title, "local model on device experimental acceleration gpu npu",
            userOnlyValues = setOf("true"),
            read = { it.localModelExperimental.toString() }, write = { r, v -> r.setLocalModelExperimental(bool(v)) }),
        // Web search
        // Web search: one switch per provider. Every one that is on and has a key (or needs none) takes part.
        *com.androidharness.app.tools.SearchProviders.ids.map { id ->
            val name = com.androidharness.app.tools.SearchProviders.name(id) ?: "the keyless public engines"
            AgentSetting("web_search_$id", R.string.settings_search_web_title, SettingsPage.SEARCH, SettingKind.Toggle,
                "Lets web_search use $name. On by default; " +
                    (if (id == com.androidharness.app.tools.SearchProviders.KEYLESS || com.androidharness.app.tools.SearchProviders.info(id)?.sharedKey != null)
                        "it needs no key." else "it only works once a key is saved on the Web search page.") +
                    " Every provider that is on and ready can be used, and web_search picks between them.",
                keywords = "search engine provider $id ${name.lowercase()}",
                read = { (id !in it.disabledSearchProviders).toString() },
                write = { r, v -> r.setSearchProviderEnabled(id, bool(v)) })
        }.toTypedArray(),
        // Terminal and device
        AgentSetting("storage_cards", R.string.settings_storage_cards_title, SettingsPage.ENVIRONMENT, SettingKind.Toggle,
            "Let the agent show a card with buttons to Android's storage pages when a task needs file access. It never grants anything itself.",
            R.string.settings_anchor_shared_storage, "storage access files permission card all files",
            read = { it.storageAccessCards.toString() }, write = { r, v -> r.setStorageAccessCards(bool(v)) }),
        // Background
        AgentSetting("run_in_background", R.string.background_run_title, SettingsPage.BACKGROUND, SettingKind.Toggle,
            "Keep runs going when the app is in the background.", R.string.background_run_title, "background minimize screen off",
            read = { it.runInBackground.toString() }, write = { r, v -> r.setRunInBackground(bool(v)) }),
        AgentSetting("notifications", R.string.background_notifications_title, SettingsPage.BACKGROUND, SettingKind.Toggle,
            "Notify when a background run finishes or needs approval.", R.string.background_notifications_title, "notifications alerts",
            read = { it.notificationsEnabled.toString() }, write = { r, v -> r.setNotificationsEnabled(bool(v)) }),
        AgentSetting("missed_automations", R.string.automation_missed_title, SettingsPage.AUTOMATIONS,
            SettingKind.Choice({ listOf("run", "skip") }, mapOf("run" to R.string.automation_missed_run, "skip" to R.string.automation_missed_skip)),
            "What hourly and daily automations do with a late run: run when possible, or skip it.", R.string.automation_missed_title,
            "automation schedule missed late skip",
            read = { if (it.skipMissedAutomations) "skip" else "run" }, write = { r, v -> r.setSkipMissedAutomations(v == "skip") }),
        AgentSetting("automation_quiet_hours", R.string.automation_quiet_title, SettingsPage.AUTOMATIONS, SettingKind.Toggle,
            "Hold back hourly and daily automations during quiet hours. The user picks the start and end time on the page.",
            R.string.automation_quiet_title, "automation schedule quiet hours night",
            read = { it.automationQuietHours.toString() }, write = { r, v -> r.setAutomationQuietHours(bool(v)) }),
        AgentSetting("keep_runs_alive", R.string.settings_env_keep_alive, SettingsPage.BACKGROUND, SettingKind.Toggle,
            "Hold a wake lock so long runs survive the screen turning off.", keywords = "wakelock alive screen off",
            read = { it.keepAlive.toString() }, write = { r, v -> r.setKeepAlive(bool(v)) }),
        AgentSetting("live_updates", R.string.settings_agent_live_updates, SettingsPage.BACKGROUND, SettingKind.Toggle,
            "Show runs as an Android 16 Live Update.", R.string.settings_agent_live_updates, "live update status bar chip",
            read = { it.liveUpdatesEnabled.toString() }, write = { r, v -> r.setLiveUpdatesEnabled(bool(v)) }),
        // Privacy
        AgentSetting("app_lock", R.string.settings_search_app_lock_title, SettingsPage.PRIVACY, SettingKind.Toggle,
            "Require fingerprint, face or PIN to open the app.", keywords = "biometric fingerprint lock security", sensitive = true,
            read = { it.biometricLockEnabled.toString() }, write = { r, v -> r.setBiometricLockEnabled(bool(v)) }),
        AgentSetting("auto_lock_minutes", R.string.settings_search_autolock_title, SettingsPage.PRIVACY, SettingKind.Range(0.0, 60.0, RangeUnit.MINUTES),
            "Minutes in the background before the app locks again; 0 locks at once.", keywords = "lock timeout grace", sensitive = true,
            read = { it.biometricLockTimeoutMinutes.toString() }, write = { r, v -> r.setBiometricLockTimeout(v.toDouble().toInt()) }),
        AgentSetting("allow_screenshots", R.string.settings_search_screenshots_title, SettingsPage.PRIVACY, SettingKind.Toggle,
            "Allow screenshots and the recents preview.", keywords = "screenshot recents privacy secure", sensitive = true,
            read = { it.allowScreenshots.toString() }, write = { r, v -> r.setAllowScreenshots(bool(v)) }),
    ).filter { com.androidharness.app.data.FeatureAvailability.HARNESS_GLASS || it.key !in setOf("frosted_glass", "liquid_glass", "glass_transparency") }

    private val byKey = all.associateBy { it.key }

    /** Skills are switched on and off as "skill:<name>"; the names come from the skill store at run time. */
    const val SKILL_PREFIX = "skill:"

    fun skill(name: String): AgentSetting = AgentSetting(SKILL_PREFIX + name, R.string.settings_page_skills_title, SettingsPage.SKILLS,
        SettingKind.Toggle, "Whether the agent may use the skill \"$name\".", keywords = "skill skills playbook $name", name = name,
        read = { (name !in it.disabledSkills).toString() }, write = { r, v -> r.setSkillEnabled(name, bool(v)) })

    /**
     * The whole "Your sections" tree as one value, so a call that edits sections gets one
     * card row with Undo. It is left out of [all]: the agent edits it with sections steps,
     * never by sending the value, and it is not a control a section could hold.
     */
    const val SECTIONS = "custom_sections"

    val sections = AgentSetting(SECTIONS, R.string.custom_sections_group, SettingsPage.APPEARANCE, SettingKind.Text(Int.MAX_VALUE),
        "The user's own settings sections. Change them with the sections steps of app_settings_change.",
        read = { CustomSettingsSections.encode(it.customSections) },
        write = { r, v -> r.setCustomSections(requireNotNull(CustomSettingsSections.parse(v)) { "Those sections could not be read." }) })

    operator fun get(key: String): AgentSetting? = byKey[key]
        ?: sections.takeIf { key == SECTIONS }
        ?: key.takeIf { it.startsWith(SKILL_PREFIX) }?.removePrefix(SKILL_PREFIX)?.takeIf { it.isNotBlank() }?.let(::skill)

    /** Settings matching any word of [query], best first; everything when blank. */
    fun search(query: String): List<AgentSetting> {
        val words = query.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 }
        if (words.isEmpty()) return all
        return all.map { setting ->
            val hay = "${setting.key.replace('_', ' ')} ${setting.about} ${setting.keywords} ${setting.page.name} ${setting.page.keywords}".lowercase(Locale.ROOT)
            setting to words.count { it in hay } + words.count { it in setting.key }
        }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
    }

    /** Pages the agent can point the user at for things it cannot change itself. */
    fun pages(query: String): List<SettingsPage> {
        val words = query.lowercase(Locale.ROOT).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 1 }
        return SettingsPage.entries.filter { page ->
            val hay = "${page.name.replace('_', ' ')} ${page.keywords}".lowercase(Locale.ROOT)
            words.isEmpty() || words.any { it in hay }
        }
    }

    /** Validates a palette the agent wants to create. */
    fun palette(id: String, name: String, primary: String, secondary: String?, tertiary: String?): Result<CustomThemePalette> {
        val main = parseThemeHex(primary) ?: return Result.failure(IllegalArgumentException("primary must be a hex color like #1E88E5."))
        val second = secondary?.takeIf { it.isNotBlank() }?.let { parseThemeHex(it) ?: return Result.failure(IllegalArgumentException("secondary must be a hex color like #26A69A.")) }
        val third = tertiary?.takeIf { it.isNotBlank() }?.let { parseThemeHex(it) ?: return Result.failure(IllegalArgumentException("tertiary must be a hex color like #FFB300.")) }
        val clean = name.trim().take(40).ifBlank { themeHex(main) }
        return Result.success(CustomThemePalette(id, clean, main, second, third))
    }
}

package com.kyrope.ahr.ui.chat.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyrope.ahr.R
import com.kyrope.ahr.agent.AgentMode
import com.kyrope.ahr.agent.PermissionMode
import com.kyrope.ahr.data.AppSettings
import com.kyrope.ahr.data.SteeringMode
import com.kyrope.ahr.ui.chat.GroqRecordState
import com.kyrope.ahr.ui.common.ExpressiveDropdownMenu as DropdownMenu
import com.kyrope.ahr.ui.common.ExpressiveDropdownMenuItem as DropdownMenuItem
import com.kyrope.ahr.ui.common.ExpressiveIconButton
import com.kyrope.ahr.ui.common.localizedOption
import com.kyrope.ahr.ui.theme.HarnessGlassMode
import com.kyrope.ahr.ui.theme.HarnessGlassSurface as Surface
import com.kyrope.ahr.ui.theme.LocalHarnessGlass
import com.kyrope.ahr.ui.theme.expressiveSpatialSpec
import com.kyrope.ahr.ui.theme.harnessGlassChrome
import com.kyrope.ahr.ui.theme.HarnessCardCorner
import com.kyrope.ahr.ui.theme.HarnessRoundedShape

/*
 * Geometry of the composer, measured from Conduit: a 16 dp card shell with the prompt on top and
 * a row of 32 dp faces under it. Each face sits in a 40 dp target so the row stays easy to hit.
 */
private val ComposerCorner = HarnessCardCorner
private val ComposerRow = 40.dp
private val ComposerFace = 32.dp

/**
 * The message composer: a rounded box with the prompt on top and a row of controls under it.
 * - A + button whose menu holds attachments, voice, a side question, the coding permission mode,
 *   scheduling and Live Mode
 * - The Plan / Act switch for coding conversations, with its menu opening above the row
 * - A send face that queues a draft while the agent works, stops it when there is none, and
 *   steers on a long press
 * - A compact waveform capsule while Groq Whisper records; inbuilt audio toggles from the menu
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun MessageComposer(
    busy: Boolean,
    value: TextFieldValue,
    attachedSkill: String?,
    onValueChange: (TextFieldValue) -> Unit,
    onClearSkill: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onAttachImage: () -> Unit,
    onAttachFile: () -> Unit,
    voiceEngine: String = AppSettings.VOICE_ENGINE_INBUILT,
    groqRecordState: GroqRecordState = GroqRecordState.IDLE,
    recordingDurationMs: Long = 0L,
    levels: List<Float> = emptyList(),
    cancelArmed: Boolean = false,
    onToggleInbuiltVoice: () -> Unit = {},
    isInbuiltListening: Boolean = false,
    onStartGroqRecord: (locked: Boolean) -> Unit = {},
    onCancelGroqRecord: () -> Unit = {},
    onStopAndTranscribeGroq: () -> Unit = {},
    hasAttachments: Boolean = false,
    sendAllowed: Boolean = true,
    onSchedule: (() -> Unit)? = null,
    scheduleUnavailableReason: String? = null,
    chatOnly: Boolean = false,
    /** Shown in the + menu while busy: ask the typed text as a /btw side question. */
    onAskAside: (() -> Unit)? = null,
    /** Opens hands-free Live Mode; null while the experiment is switched off. */
    onLiveMode: (() -> Unit)? = null,
    /** When true, send `onSilenceDetected` to auto-transcribe an idle locked recording. */
    autoSendEnabled: Boolean = false,
    /** Silence before auto-send in milliseconds (1000..5000, 100ms steps). */
    autoSendTimeoutMs: Int = 2000,
    onSilenceDetected: () -> Unit = {},
    /** Toggle for auto-send, shown in the + menu. */
    onToggleAutoSend: (() -> Unit)? = null,
    /** Whether to show the Auto Send item in the + menu. */
    autoSendShowInPlus: Boolean = true,
    /** Coding-only context reading; long-pressing + opens its details. */
    contextRing: ContextRing? = null,
    /** Coding-only permission mode; a row of the + menu opens its menu. Null in Chat. */
    permissionMode: PermissionMode? = null,
    onSetPermissionMode: (PermissionMode) -> Unit = {},
    /** Coding-only Plan / Act switch on the bottom row; Chat has no modes. */
    mode: AgentMode = AgentMode.ACT,
    onSetMode: (AgentMode) -> Unit = {},
    modifier: Modifier = Modifier,
    attachments: @Composable () -> Unit = {},
    /** Images pasted or inserted from the keyboard; null leaves image paste off. */
    onPasteImages: ((List<android.net.Uri>) -> Unit)? = null,
    /** Coding-only: holding send while the agent works picks when this one message is read. */
    onSendSteered: ((SteeringMode) -> Unit)? = null,
) {
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    val desktop = com.kyrope.ahr.ui.LocalDesktopLayout.current
    val desktopInput = com.kyrope.ahr.ui.LocalDesktopInput.current
    val inputFocus = com.kyrope.ahr.ui.LocalComposerFocus.current
    val focusManager = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scheme = MaterialTheme.colorScheme
    var inputLineCount by remember { mutableIntStateOf(1) }

    // The field keeps its own TextFieldState (the only kind that can receive pasted
    // images), mirrored to the caller's TextFieldValue in both directions.
    val fieldState = rememberTextFieldState(value.text, value.selection)
    val echo = remember { arrayOf(value) }
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    SideEffect {
        // Only a value the caller set itself (clear after send, voice, slash pick) is
        // pushed in. Echoes of our own edits are skipped so typing is never rewound.
        val last = echo[0]
        if (value.text != last.text || value.selection != last.selection) {
            echo[0] = value
            if (fieldState.text.toString() != value.text || fieldState.selection != value.selection) {
                fieldState.edit {
                    replace(0, length, value.text)
                    selection = TextRange(value.selection.start.coerceIn(0, length), value.selection.end.coerceIn(0, length))
                }
            }
        }
    }
    LaunchedEffect(fieldState) {
        snapshotFlow { TextFieldValue(fieldState.text.toString(), fieldState.selection, fieldState.composition) }
            .collect { next ->
                val last = echo[0]
                if (next.text != last.text || next.selection != last.selection) {
                    echo[0] = next
                    latestOnValueChange(next)
                }
            }
    }

    val isGroq = voiceEngine != AppSettings.VOICE_ENGINE_INBUILT
    val isGroqActive = isGroq && groqRecordState != GroqRecordState.IDLE
    val isGroqLocked = groqRecordState == GroqRecordState.LOCKED
    val isGroqTranscribing = groqRecordState == GroqRecordState.TRANSCRIBING

    val canSend = value.text.isNotBlank() || !attachedSkill.isNullOrBlank() || hasAttachments
    val showQueueSend = busy && canSend
    val showStopOnly = busy && !canSend

    // Auto-send: detect silence in a locked Groq recording.
    // Only fires AFTER the user actually spoke (avoids sending "." for silence).
    var silenceSamples by remember { mutableIntStateOf(0) }
    var hasSpoken by remember { mutableStateOf(false) }
    LaunchedEffect(autoSendEnabled, autoSendTimeoutMs, isGroqLocked, levels) {
        if (!autoSendEnabled || !isGroqLocked) {
            silenceSamples = 0
            hasSpoken = false
        } else {
            val last = levels.lastOrNull() ?: 0f
            // Lower thresholds than before: 0.03 speech, 0.02 silence floor.
            if (last > 0.03f) {
                hasSpoken = true
                if (silenceSamples >= 0) silenceSamples = 0
            } else if (hasSpoken && last <= 0.02f) {
                silenceSamples += 1
                val threshold = (autoSendTimeoutMs / 60).coerceAtLeast(1)
                if (silenceSamples >= threshold) {
                    silenceSamples = -Int.MAX_VALUE / 2 // fire only once per recording
                    onSilenceDetected()
                }
            }
        }
    }

    // Conduit keeps the composer on the page surface and defines it with a quiet
    // one-pixel border. The placeholder remains secondary text, never a filled accent.
    val panel = scheme.surface
    val dark = panel.luminance() < 0.5f
    val muted = scheme.onSurfaceVariant.copy(alpha = if (dark) 0.78f else 0.9f)
    val idleFill = scheme.onSurfaceVariant.copy(alpha = 0.5f).compositeOver(panel)
    val glass = LocalHarnessGlass.current.mode != HarnessGlassMode.OFF
    val boxShape = RoundedCornerShape(ComposerCorner)

    Column(
        modifier.fillMaxWidth()
            .padding(
                horizontal = if (desktopInput) 12.dp else if (desktop) 20.dp else 16.dp,
                vertical = if (desktopInput) 6.dp else if (desktop) 12.dp
                else 8.dp * com.kyrope.ahr.ui.theme.LocalChatLayout.current.density.scale,
            )
            .testTag("message-composer"),
    ) {
        if (!isGroqActive) attachments()
        Column(
            Modifier.fillMaxWidth()
                .clip(boxShape)
                .harnessGlassChrome(panel, boxShape, centerOpacityFloor = if (glass) .32f else 0f)
                .border(1.dp, scheme.outlineVariant, boxShape)
                .animateContentSize(animationSpec = expressiveSpatialSpec(), alignment = Alignment.BottomCenter),
        ) {
            if (isGroqActive) {
                // Recording takes the whole box: discard, the waveform, and the finish action.
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DiscardRecordingButton(
                        transcribing = isGroqTranscribing,
                        size = ComposerRow,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onCancelGroqRecord()
                        },
                    )
                    VoiceRecorderCapsule(groqRecordState, recordingDurationMs, levels, cancelArmed, Modifier.weight(1f))
                    ComposerActionButton(
                        fill = scheme.primary,
                        contentColor = scheme.onPrimary,
                        enabled = !isGroqTranscribing,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            onStopAndTranscribeGroq()
                        },
                        label = uiContext.getString(R.string.ui_transcribe_voice_message),
                        tag = "composer-transcribe",
                    ) {
                        StopGlyph(color = scheme.onPrimary, size = 18.dp)
                    }
                }
            } else {
                // The prompt: placeholder, then the text, with an attached skill in front of it.
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp),
                    verticalAlignment = if (inputLineCount > 1) Alignment.Top else Alignment.CenterVertically,
                ) {
                    if (!attachedSkill.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = scheme.secondaryContainer,
                            contentColor = scheme.onSecondaryContainer,
                            onClick = onClearSkill,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            ) {
                                Text(
                                    attachedSkill,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 110.dp),
                                )
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = uiContext.getString(R.string.ui_remove_skill),
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                    }

                    val inputTextStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = scheme.onSurface,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
                    )
                    val heightLimit = if (desktopInput || !desktop) 140.dp else 180.dp
                    var measuredLineHeight by remember(density, inputTextStyle) { mutableStateOf<Dp?>(null) }
                    val lineHeight = measuredLineHeight ?: with(density) { inputTextStyle.lineHeight.toDp() }
                    val visibleLines = (heightLimit / lineHeight).toInt().coerceIn(1, 6)
                    BasicTextField(
                        state = fieldState,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(max = lineHeight * visibleLines)
                            .then(inputFocus?.let { Modifier.focusRequester(it) } ?: Modifier)
                            .semantics { contentDescription = uiContext.getString(R.string.ui_message_input) }
                            // Images from the keyboard (Gboard clipboard, stickers) or a long-press Paste
                            // become attachments; any text in the same clip still pastes as text.
                            .then(if (onPasteImages == null) Modifier else Modifier.contentReceiver { content ->
                                if (!content.hasMediaType(MediaType.Image)) content
                                else {
                                    val uris = mutableListOf<android.net.Uri>()
                                    val rest = content.consume { item -> item.uri?.also { uris += it } != null }
                                    if (uris.isNotEmpty()) onPasteImages(uris)
                                    rest
                                }
                            })
                            .onPreviewKeyEvent { event ->
                                if (desktopInput && !event.isCtrlPressed && event.key == Key.Tab) {
                                    if (event.type == KeyEventType.KeyDown) focusManager.moveFocus(
                                        if (event.isShiftPressed) FocusDirection.Previous else FocusDirection.Next)
                                    true
                                } else if (desktop && event.isCtrlPressed && (event.key == Key.Enter || event.key == Key.NumPadEnter)) {
                                    if (event.type == KeyEventType.KeyUp && canSend && sendAllowed) onSend()
                                    true
                                } else false
                            },
                        textStyle = inputTextStyle,
                        onTextLayout = { getResult ->
                            getResult()?.let { result ->
                                inputLineCount = result.lineCount
                                if (result.lineCount > 0) measuredLineHeight =
                                    (result.getLineBottom(0) - result.getLineTop(0)).toDp()
                            }
                        },
                        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = visibleLines),
                        cursorBrush = SolidColor(scheme.primary),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Default,
                        ),
                        decorator = TextFieldDecorator { innerTextField ->
                            // Placeholder, glyphs and cursor share one viewport.
                            // BasicTextField owns scrolling, selection and IME composition.
                            Box(
                                Modifier.fillMaxWidth().heightIn(min = 32.dp),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (fieldState.text.isEmpty()) Text(
                                    text = when {
                                        isInbuiltListening -> uiContext.getString(R.string.ui_listening)
                                        !attachedSkill.isNullOrBlank() -> uiContext.getString(R.string.ui_add_a_note_or_send)
                                        busy -> uiContext.getString(R.string.ui_queue_message)
                                        else -> uiContext.getString(R.string.ui_composer_placeholder)
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = inputTextStyle,
                                    color = if (isInbuiltListening) scheme.primary else muted,
                                )
                                innerTextField()
                            }
                        },
                    )
                }

                // The bottom row: attachments, the mode, and the send action.
                Row(
                    Modifier.fillMaxWidth().heightIn(min = ComposerRow).padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ComposerLeadingButton(
                        onPickImage = onAttachImage,
                        onPickFile = onAttachFile,
                        onSchedule = onSchedule,
                        scheduleUnavailableReason = scheduleUnavailableReason,
                        onLiveMode = onLiveMode,
                        autoSendEnabled = autoSendEnabled,
                        autoSendShowInPlus = autoSendShowInPlus,
                        onToggleAutoSend = onToggleAutoSend,
                        contextRing = if (chatOnly) null else contextRing,
                        permissionMode = if (chatOnly) null else permissionMode,
                        onSetPermissionMode = onSetPermissionMode,
                        agentMode = if (chatOnly) null else mode,
                        onSetAgentMode = onSetMode,
                        // Groq starts a hands-free take; inbuilt audio toggles its listener.
                        onVoice = if (isGroq) ({ onStartGroqRecord(true) }) else onToggleInbuiltVoice,
                        voiceLabel = uiContext.getString(
                            when {
                                isInbuiltListening -> R.string.ui_stop_voice_input
                                isGroq -> R.string.ui_record_voice_message
                                else -> R.string.settings_page_voice_title
                            },
                        ),
                        onAskAside = onAskAside.takeIf { busy && canSend },
                        muted = muted,
                    )
                    Spacer(Modifier.weight(1f))
                    when {
                        showQueueSend && onSendSteered != null -> QueueSendButton(
                            enabled = sendAllowed,
                            onSend = onSend,
                            onSendSteered = onSendSteered,
                        )

                        showQueueSend || canSend -> ComposerActionButton(
                            fill = if (sendAllowed) scheme.onSurface else idleFill,
                            contentColor = scheme.surface,
                            enabled = sendAllowed,
                            onClick = { if (sendAllowed) { haptics.performHapticFeedback(HapticFeedbackType.Confirm); onSend() } },
                            label = uiContext.getString(if (showQueueSend) R.string.ui_queue_message else R.string.ui_send_message),
                            tag = if (showQueueSend) "composer-queue-send" else "composer-send",
                        ) {
                            Icon(painterResource(R.drawable.ic_chat_arrow_up), null, Modifier.size(20.dp), tint = scheme.surface)
                        }

                        showStopOnly -> ComposerActionButton(
                            fill = scheme.error,
                            contentColor = scheme.onError,
                            onClick = { haptics.performHapticFeedback(HapticFeedbackType.Confirm); onStop() },
                            label = uiContext.getString(R.string.settings_action_stop),
                            tag = "composer-stop",
                        ) {
                            StopGlyph(color = scheme.onError, size = 18.dp)
                        }

                        else -> ComposerActionButton(
                            fill = idleFill,
                            contentColor = scheme.surface,
                            enabled = false,
                            onClick = {},
                            label = uiContext.getString(R.string.ui_send_message),
                            tag = "composer-send",
                        ) {
                            Icon(painterResource(R.drawable.ic_chat_arrow_up), null, Modifier.size(20.dp), tint = scheme.surface)
                        }
                    }
                }
            }
        }
    }
}

/**
 * One face of the composer's bottom row: a 32 dp rounded square inside a 40 dp target, with its
 * glyph drawn in [contentColor] on [fill].
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ComposerActionButton(
    fill: Color,
    contentColor: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
    label: String,
    tag: String,
    onLongClick: (() -> Unit)? = null,
    longLabel: String? = null,
    glyph: @Composable () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .92f else 1f, expressiveSpatialSpec(), label = "composerActionScale")
    Box(
        Modifier.size(ComposerRow)
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                interactionSource = interactions,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClickLabel = label,
                onLongClickLabel = longLabel,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .semantics { contentDescription = label }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(ComposerFace)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(8.dp))
                .background(fill)
                .indication(interactions, ripple(color = contentColor)),
            contentAlignment = Alignment.Center,
        ) {
            glyph()
        }
    }
}

// ---------------------------------------------------------------------------
// Leading Attachment Button
// ---------------------------------------------------------------------------

/**
 * The + on the bottom row. Its menu holds everything that is not typing: attachments, voice, a
 * side question, the coding permission mode, scheduling and Live Mode. A long press on a coding
 * conversation jumps straight to context and usage.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ComposerLeadingButton(
    onPickImage: () -> Unit,
    onPickFile: () -> Unit,
    onSchedule: (() -> Unit)?,
    scheduleUnavailableReason: String?,
    onLiveMode: (() -> Unit)?,
    autoSendEnabled: Boolean = false,
    autoSendShowInPlus: Boolean = true,
    onToggleAutoSend: (() -> Unit)? = null,
    contextRing: ContextRing? = null,
    permissionMode: PermissionMode? = null,
    onSetPermissionMode: (PermissionMode) -> Unit = {},
    agentMode: AgentMode? = null,
    onSetAgentMode: (AgentMode) -> Unit = {},
    onVoice: () -> Unit = {},
    voiceLabel: String,
    onAskAside: (() -> Unit)? = null,
    muted: Color,
) {
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    var expanded by remember { mutableStateOf(false) }
    var contextOpen by remember { mutableStateOf(false) }
    var permissionOpen by remember { mutableStateOf(false) }
    val actions = uiContext.getString(R.string.ui_message_actions)
    val contextLabel = uiContext.getString(R.string.ui_context_and_usage)
    val openContext: (() -> Unit)? = if (contextRing != null) ({
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        contextOpen = true
    }) else null

    Box {
        Box(
            Modifier.size(ComposerRow)
                .clip(RoundedCornerShape(12.dp))
                .combinedClickable(
                    interactionSource = interactions,
                    indication = null,
                    role = Role.Button,
                    onClickLabel = actions,
                    onLongClickLabel = if (contextRing != null) contextLabel else null,
                    onLongClick = openContext,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        expanded = true
                    },
                )
                .semantics {
                    contentDescription = actions
                    if (contextRing != null) stateDescription = "$contextLabel: ${contextRing.meter.summary}"
                }
                .testTag("composer-plus"),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(ComposerFace)
                    .clip(HarnessRoundedShape)
                    .indication(interactions, ripple(color = muted)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_chat_plus), null, Modifier.size(20.dp), tint = muted)
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            if (contextRing != null) {
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(uiContext.getString(R.string.ui_context_and_usage))
                            Text(contextRing.meter.summary, style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant)
                        }
                    },
                    leadingIcon = { ContextRingGlyph(contextRing.meter) },
                    onClick = { expanded = false; contextOpen = true },
                    modifier = Modifier.testTag("composer-context-item"),
                )
                androidx.compose.material3.HorizontalDivider()
            }
            DropdownMenuItem(
                text = { Text(uiContext.getString(R.string.ui_photo_or_image)) },
                leadingIcon = { ImageGlyph(color = scheme.onSurfaceVariant, size = 18.dp) },
                onClick = {
                    expanded = false
                    onPickImage()
                },
            )
            DropdownMenuItem(
                text = { Text(uiContext.getString(R.string.ui_any_file)) },
                leadingIcon = { Icon(Icons.Outlined.Description, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp)) },
                onClick = {
                    expanded = false
                    onPickFile()
                },
            )
            DropdownMenuItem(
                text = { Text(voiceLabel) },
                leadingIcon = { MicGlyph(color = scheme.onSurfaceVariant, size = 18.dp) },
                onClick = {
                    expanded = false
                    onVoice()
                },
                modifier = Modifier.testTag("composer-voice"),
            )
            if (onAskAside != null) {
                DropdownMenuItem(
                    text = { Text(uiContext.getString(R.string.btw_composer_action)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_chat_btw), null, Modifier.size(18.dp), tint = scheme.onSurfaceVariant) },
                    onClick = {
                        expanded = false
                        onAskAside()
                    },
                    modifier = Modifier.testTag("composer-ask-aside"),
                )
            }
            if (permissionMode != null) {
                val permissionLabel = uiContext.getString(R.string.ui_permission, localizedOption(permissionMode.label))
                androidx.compose.material3.HorizontalDivider()
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(uiContext.getString(R.string.settings_agent_group_permissions))
                            Text(localizedOption(permissionMode.label), style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant)
                        }
                    },
                    leadingIcon = { Icon(permissionMode.icon, null, Modifier.size(18.dp), tint = permissionMode.tint()) },
                    onClick = {
                        expanded = false
                        permissionOpen = true
                    },
                    modifier = Modifier.testTag("composer-permission")
                        .semantics { contentDescription = permissionLabel },
                )
            }
            if (onToggleAutoSend != null && autoSendShowInPlus) {
                androidx.compose.material3.HorizontalDivider()
                DropdownMenuItem(
                    text = {
                        androidx.compose.foundation.layout.Column {
                            Text(uiContext.getString(R.string.settings_voice_auto_send))
                            Text(uiContext.getString(R.string.settings_voice_auto_send_desc), style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant)
                        }
                    },
                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp)) },
                    trailingIcon = { Text(if (autoSendEnabled) "ON" else "OFF", style = MaterialTheme.typography.labelSmall, color = if (autoSendEnabled) scheme.primary else scheme.onSurfaceVariant) },
                    onClick = { expanded = false; onToggleAutoSend() },
                )
            }
            if (onLiveMode != null) {
                androidx.compose.material3.HorizontalDivider()
                DropdownMenuItem(
                    text = {
                        androidx.compose.foundation.layout.Column {
                            Text(uiContext.getString(R.string.live_title))
                            Text(uiContext.getString(R.string.live_experimental), style = MaterialTheme.typography.labelSmall,
                                color = scheme.tertiary)
                        }
                    },
                    leadingIcon = { LiveGlyph(color = scheme.onSurfaceVariant, size = 18.dp) },
                    onClick = { expanded = false; onLiveMode() },
                )
            }
            if (onSchedule != null) {
                androidx.compose.material3.HorizontalDivider()
                DropdownMenuItem(
                    text = {
                        androidx.compose.foundation.layout.Column {
                            Text(uiContext.getString(R.string.ui_schedule_message))
                            scheduleUnavailableReason?.let { Text(it, style = MaterialTheme.typography.labelSmall) }
                        }
                    },
                    leadingIcon = { Icon(androidx.compose.material.icons.Icons.Outlined.Schedule, null) },
                    enabled = scheduleUnavailableReason == null,
                    onClick = { expanded = false; onSchedule() },
                )
            }
        }
        if (permissionMode != null) {
            PermissionModeMenu(
                mode = permissionMode,
                onSetMode = onSetPermissionMode,
                expanded = permissionOpen,
                onDismissRequest = { permissionOpen = false },
                agentMode = agentMode,
                onSetAgentMode = onSetAgentMode,
            )
        }
        contextRing?.popover?.invoke(contextOpen) { contextOpen = false }
    }
}

/**
 * Send while the agent works. Tap queues with the Settings steering mode;
 * holding opens a menu to steer at the next step or wait for the task to end.
 */
@Composable
private fun QueueSendButton(
    enabled: Boolean,
    onSend: () -> Unit,
    onSendSteered: (SteeringMode) -> Unit,
) {
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    var menuOpen by remember { mutableStateOf(false) }
    val sendLabel = uiContext.getString(R.string.ui_queue_message)
    val chooseLabel = uiContext.getString(R.string.steering_send_menu_label)
    Box {
        ComposerActionButton(
            fill = if (enabled) scheme.onSurface else scheme.onSurfaceVariant.copy(alpha = 0.5f).compositeOver(scheme.surfaceContainerHigh),
            contentColor = scheme.surface,
            enabled = enabled,
            onClick = { haptics.performHapticFeedback(HapticFeedbackType.Confirm); onSend() },
            onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); menuOpen = true },
            longLabel = chooseLabel,
            label = sendLabel,
            tag = "composer-queue-send",
        ) {
            Icon(painterResource(R.drawable.ic_chat_arrow_up), null, Modifier.size(20.dp), tint = scheme.surface)
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            Text(
                chooseLabel,
                style = MaterialTheme.typography.labelLarge,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 4.dp),
            )
            SteerMenuItem(
                icon = Icons.Rounded.AltRoute,
                title = uiContext.getString(R.string.steering_send_steer),
                detail = uiContext.getString(R.string.steering_send_steer_desc),
                container = scheme.primaryContainer,
                content = scheme.onPrimaryContainer,
                tag = "composer-steer-next-step",
            ) { menuOpen = false; haptics.performHapticFeedback(HapticFeedbackType.Confirm); onSendSteered(SteeringMode.AH_AUTO) }
            SteerMenuItem(
                icon = Icons.Rounded.HourglassTop,
                title = uiContext.getString(R.string.steering_send_after),
                detail = uiContext.getString(R.string.steering_send_after_desc),
                container = scheme.tertiaryContainer,
                content = scheme.onTertiaryContainer,
                tag = "composer-steer-after-task",
            ) { menuOpen = false; haptics.performHapticFeedback(HapticFeedbackType.Confirm); onSendSteered(SteeringMode.AFTER_TASK) }
        }
    }
}

@Composable
private fun SteerMenuItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    detail: String,
    container: Color,
    content: Color,
    tag: String,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Column(Modifier.padding(vertical = 8.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        leadingIcon = {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(container), contentAlignment = Alignment.Center) {
                Icon(icon, null, Modifier.size(20.dp), tint = content)
            }
        },
        onClick = onClick,
        modifier = Modifier.testTag(tag),
    )
}

@Composable
private fun DiscardRecordingButton(onClick: () -> Unit, size: Dp = 52.dp, transcribing: Boolean = false) {
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    ExpressiveIconButton(
        onClick = onClick,
        modifier = Modifier.size(size)
            .semantics { contentDescription = uiContext.getString(if (transcribing) R.string.settings_action_cancel else R.string.ui_discard_recording) },
        shape = HarnessRoundedShape,
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    ) {
        Icon(Icons.Filled.Close, null, Modifier.size(22.dp))
    }
}

// ---------------------------------------------------------------------------
// Glyphs (Cleanly drawn with round-capped strokes)
// ---------------------------------------------------------------------------

/** Four bars of uneven height, the Live Mode mark. */
@Composable
fun LiveGlyph(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val weight = w * 0.12f
        listOf(0.38f, 0.72f, 0.52f, 0.30f).forEachIndexed { index, height ->
            val x = w * (0.2f + index * 0.2f)
            drawLine(color, Offset(x, h * (0.5f - height / 2f)), Offset(x, h * (0.5f + height / 2f)), weight, StrokeCap.Round)
        }
    }
}

/**
 * Stop, drawn as a rounded outline like [MicGlyph] rather than dropped in as a filled Material
 * icon, so the stop states of the send face read as one set instead of two.
 */
@Composable
fun StopGlyph(color: Color, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val weight = w * 0.115f
        val inset = w * 0.22f

        drawRoundRect(
            color = color,
            topLeft = Offset(inset, inset),
            size = Size(w - inset * 2f, h - inset * 2f),
            cornerRadius = CornerRadius(w * 0.16f),
            style = Stroke(width = weight, join = StrokeJoin.Round),
        )
    }
}

@Composable
fun MicGlyph(color: Color, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val weight = w * 0.115f
        val stroke = Stroke(width = weight, cap = StrokeCap.Round, join = StrokeJoin.Round)

        drawLine(
            color,
            Offset(w * 0.5f, h * 0.22f),
            Offset(w * 0.5f, h * 0.50f),
            w * 0.24f,
            StrokeCap.Round,
        )

        val cradle = Path().apply {
            moveTo(w * 0.24f, h * 0.48f)
            cubicTo(w * 0.24f, h * 0.74f, w * 0.76f, h * 0.74f, w * 0.76f, h * 0.48f)
        }
        drawPath(cradle, color, style = stroke)

        drawLine(color, Offset(w * 0.5f, h * 0.72f), Offset(w * 0.5f, h * 0.86f), weight, StrokeCap.Round)
    }
}

@Composable
fun ImageGlyph(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val weight = w * 0.1f

        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.16f, h * 0.2f),
            size = Size(w * 0.68f, h * 0.6f),
            cornerRadius = CornerRadius(w * 0.1f, w * 0.1f),
            style = Stroke(width = weight, join = StrokeJoin.Round),
        )
        drawCircle(color, w * 0.06f, Offset(w * 0.36f, h * 0.38f))
        val ridge = Path().apply {
            moveTo(w * 0.2f, h * 0.72f)
            lineTo(w * 0.42f, h * 0.52f)
            lineTo(w * 0.56f, h * 0.62f)
            lineTo(w * 0.72f, h * 0.44f)
            lineTo(w * 0.8f, h * 0.52f)
        }
        drawPath(ridge, color, style = Stroke(width = weight, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

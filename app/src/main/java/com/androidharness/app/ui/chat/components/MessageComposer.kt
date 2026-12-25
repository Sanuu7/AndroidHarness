package com.androidharness.app.ui.chat.components

import androidx.compose.runtime.CompositionLocalProvider
import com.androidharness.app.ui.theme.LocalHarnessGlassBackdrop
import com.androidharness.app.ui.theme.LocalHarnessGlassChromeBackdrop
import com.androidharness.app.ui.theme.harnessGlassChrome
import com.androidharness.app.ui.theme.harnessGlass
import com.androidharness.app.data.SteeringMode
import com.androidharness.app.ui.theme.LocalHarnessGlass
import com.androidharness.app.ui.theme.HarnessGlassMode
import com.androidharness.app.ui.common.ExpressiveDropdownMenu as DropdownMenu
import com.androidharness.app.ui.common.ExpressiveDropdownMenuItem as DropdownMenuItem

import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.onPreviewKeyEvent

import androidx.compose.ui.input.key.type

import androidx.compose.ui.input.key.key

import androidx.compose.ui.input.key.isCtrlPressed

import androidx.compose.ui.input.key.KeyEventType

import androidx.compose.ui.input.key.Key

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.TextRange
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AltRoute
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import com.androidharness.app.ui.theme.HarnessGlassSurface as Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.painterResource
import com.androidharness.app.R
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.androidharness.app.data.AppSettings
import com.androidharness.app.ui.chat.GroqRecordState
import com.androidharness.app.ui.theme.defaultEffectsSpec
import com.androidharness.app.ui.theme.fastSpatialSpec
import com.androidharness.app.ui.common.ExpressiveIconButton
import com.androidharness.app.ui.theme.expressiveEffectsSpec
import com.androidharness.app.ui.theme.expressiveSpatialSpec
import kotlin.math.abs

/** How far left the finger travels before releasing cancels the take. */
private val CancelDistance = 92.dp

/** How far up the finger travels before the recording keeps itself open. */
private val LockDistance = 68.dp

/**
 * The message composer with a floating mobile pill that gently opens on focus:
 * - Theme-colored Send, separate voice and attachment controls
 * - Soft-square leading button for attachments & skills
 * - Morphing send/mic action button
 * - Compact waveform capsule and gesture guidance for Groq Whisper
 * - Inbuilt audio fallback
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun MessageComposer(
    busy: Boolean,
    value: TextFieldValue,
    attachedSkills: List<String>,
    onValueChange: (TextFieldValue) -> Unit,
    onRemoveSkill: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onAttachImage: () -> Unit,
    onAttachFile: () -> Unit,
    voiceEngine: String = AppSettings.VOICE_ENGINE_INBUILT,
    groqRecordState: GroqRecordState = GroqRecordState.IDLE,
    recordingDurationMs: Long = 0L,
    levels: List<Float> = emptyList(),
    cancelArmed: Boolean = false,
    onCancelArmedChange: (Boolean) -> Unit = {},
    onToggleInbuiltVoice: () -> Unit = {},
    isInbuiltListening: Boolean = false,
    onStartGroqRecord: (locked: Boolean) -> Unit = {},
    onLockGroqRecord: () -> Unit = {},
    onCancelGroqRecord: () -> Unit = {},
    onStopAndTranscribeGroq: () -> Unit = {},
    hasAttachments: Boolean = false,
    sendAllowed: Boolean = true,
    onSchedule: (() -> Unit)? = null,
    scheduleUnavailableReason: String? = null,
    chatOnly: Boolean = false,
    /** Shown beside the queue button while busy: ask the typed text as a /btw side question. */
    onAskAside: (() -> Unit)? = null,
    /** Opens hands-free Live Mode; null while the experiment is switched off. */
    onLiveMode: (() -> Unit)? = null,
    /** False keeps the mic out of the row until dictation runs, and offers it in the + menu instead. */
    showMicButton: Boolean = true,
    /** Rewrites the typed draft for review; null hides the button beside the field. */
    onImprovePrompt: (() -> Unit)? = null,
    /** When true, send `onSilenceDetected` to auto-transcribe an idle locked recording. */
    autoSendEnabled: Boolean = false,
    /** Silence before auto-send in milliseconds (1000..5000, 100ms steps). */
    autoSendTimeoutMs: Int = 2000,
    onSilenceDetected: () -> Unit = {},
    /** Toggle for auto-send, shown in the + menu. */
    onToggleAutoSend: (() -> Unit)? = null,
    /** Whether to show the Auto Send item in the + menu. */
    autoSendShowInPlus: Boolean = true,
    /** Coding-only context ring drawn around the + button; long-press opens its details. */
    contextRing: ContextRing? = null,
    /** Coding-only permission mode control, anchored immediately to the left of the text field. */
    permissionControl: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    attachments: @Composable () -> Unit = {},
    /** Images pasted or inserted from the keyboard; null leaves image paste off. */
    onPasteImages: ((List<android.net.Uri>) -> Unit)? = null,
    /** Coding-only: holding send while the agent works picks when this one message is read. */
    onSendSteered: ((SteeringMode) -> Unit)? = null,
) {
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    val desktop = com.androidharness.app.ui.LocalDesktopLayout.current
    val desktopInput = com.androidharness.app.ui.LocalDesktopInput.current
    val inputFocus = com.androidharness.app.ui.LocalComposerFocus.current
    val focusManager = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current
    var focused by remember { mutableStateOf(false) }
    var inputLineCount by remember { mutableIntStateOf(1) }
    // A draft that wraps moves above the buttons, so a narrow phone keeps more than two
    // words per line. It moves back only once the text clearly fits beside them again.
    var stacked by remember { mutableStateOf(false) }
    var besideButtonsWidth by remember { mutableFloatStateOf(0f) }
    val inputAlignment = if (inputLineCount > 1) Alignment.Bottom else Alignment.CenterVertically

    // The field keeps its own TextFieldState (the only kind that can receive pasted
    // images), mirrored to the caller's TextFieldValue in both directions.
    val fieldState = rememberTextFieldState(value.text, value.selection)
    // The improve button waits until typing pauses and hides again on the next keystroke,
    // so it never pops up under the thumb mid-sentence. Its slot stays, so text never reflows.
    // Paused means the text still matches what it was when the last pause ended, so the
    // very first keystroke hides the button in the same frame instead of after a flash.
    val liveText = fieldState.text.toString()
    var settledText by remember { mutableStateOf(liveText) }
    LaunchedEffect(liveText) {
        kotlinx.coroutines.delay(IMPROVE_BUTTON_PAUSE_MS)
        settledText = liveText
    }
    val typingPaused = settledText == liveText
    // Pops in with a little spin and bounce, slips away quickly when typing resumes.
    val improveShown by animateFloatAsState(
        if (typingPaused) 1f else 0f,
        if (typingPaused) androidx.compose.animation.core.spring(dampingRatio = 0.5f,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow) else tween(120),
        label = "improveShown",
    )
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

    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }

    val density = LocalDensity.current
    val cancelDistancePx = with(density) { CancelDistance.toPx() }
    val lockDistancePx = with(density) { LockDistance.toPx() }

    val cancelProgress = (-dragX / cancelDistancePx).coerceIn(0f, 1f)
    val lockProgress = (-dragY / lockDistancePx).coerceIn(0f, 1f)

    val canSend = value.text.isNotBlank() || attachedSkills.isNotEmpty() || hasAttachments
    val showQueueSend = busy && canSend
    // Running dictation always shows its button: that is how it is stopped.
    val micShown = showMicButton || isInbuiltListening || isGroqActive
    val showStopOnly = busy && !canSend

    val ringAlpha by animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = defaultEffectsSpec(),
        label = "composerRing",
    )

    val buttonColor by animateColorAsState(
        targetValue = when {
            showStopOnly -> MaterialTheme.colorScheme.error
            canSend || isGroqLocked -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.surfaceContainerHighest
        },
        animationSpec = expressiveEffectsSpec(),
        label = "sendColor",
    )
    val iconColor by animateColorAsState(
        targetValue = when {
            showStopOnly -> MaterialTheme.colorScheme.onError
            canSend || isGroqLocked -> MaterialTheme.colorScheme.onPrimary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = expressiveEffectsSpec(),
        label = "sendIconColor",
    )
    val corner by animateDpAsState(
        targetValue = if (canSend || isGroqLocked || showStopOnly) 26.dp else 17.dp,
        animationSpec = expressiveSpatialSpec(),
        label = "sendCorner",
    )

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

    val actionSize = if (desktopInput) 36.dp else if (desktop) 52.dp else 44.dp
    val leading: @Composable () -> Unit = {
        // Leading button: discard recording when locked, otherwise attachments/skills
        if (isGroqActive) {
            DiscardRecordingButton(
                transcribing = isGroqTranscribing,
                size = actionSize,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onCancelGroqRecord()
                },
            )
        } else {
            ComposerLeadingButton(
                onPickImage = onAttachImage,
                onPickFile = onAttachFile,
                onSchedule = onSchedule,
                scheduleUnavailableReason = scheduleUnavailableReason,
                onLiveMode = onLiveMode,
                // A menu item cannot be held, so a provider recording starts locked.
                onVoiceInput = if (micShown) null else fun() { if (isGroq) onStartGroqRecord(true) else onToggleInbuiltVoice() },
                autoSendEnabled = autoSendEnabled,
                autoSendShowInPlus = autoSendShowInPlus,
                onToggleAutoSend = onToggleAutoSend,
                size = actionSize,
                contextRing = if (chatOnly) null else contextRing,
            )
        }

    }
    val field: @Composable () -> Unit = {
        if (isGroqActive) {
            VoiceRecorderCapsule(groqRecordState, recordingDurationMs, levels, cancelArmed, Modifier.fillMaxWidth())
        } else {
            // Floating text pill with soft ring on focus
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(26.dp))
                    .background(Color.Transparent),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (!desktop || desktopInput) 8.dp else 16.dp),
                ) {
                    val inputTextStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
                    )
                    val inputPadding = if (desktop && !desktopInput) 12.dp else 10.dp
                    val heightLimit = if (desktopInput || !desktop) 140.dp else 180.dp
                    var measuredLineHeight by remember(density, inputTextStyle) { mutableStateOf<Dp?>(null) }
                    val lineHeight = measuredLineHeight ?: with(density) { inputTextStyle.lineHeight.toDp() }
                    val visibleLines = ((heightLimit - inputPadding * 2) / lineHeight).toInt().coerceIn(1, 6)
                    BasicTextField(
                        state = fieldState,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(max = lineHeight * visibleLines + inputPadding * 2)
                            .then(inputFocus?.let { Modifier.focusRequester(it) } ?: Modifier)
                            .semantics { contentDescription = uiContext.getString(R.string.ui_message_input) }
                            .onFocusChanged { focused = it.isFocused }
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
                                if (!stacked) besideButtonsWidth = result.size.width.toFloat()
                                stacked = !desktop && if (!stacked) result.lineCount > 1 else
                                    !(result.lineCount == 1 && result.getLineRight(0) < besideButtonsWidth * 0.85f)
                                if (result.lineCount > 0) measuredLineHeight =
                                    (result.getLineBottom(0) - result.getLineTop(0)).toDp()
                            }
                        },
                        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = visibleLines),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Default,
                        ),
                        decorator = TextFieldDecorator { innerTextField ->
                            // Placeholder, glyphs and cursor share one padded viewport.
                            // BasicTextField owns scrolling, selection and IME composition.
                            Box(
                                Modifier.fillMaxWidth()
                                    .heightIn(min = if (desktop && !desktopInput) 72.dp else 44.dp)
                                    .padding(vertical = inputPadding),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (fieldState.text.isEmpty()) Text(
                                    text = when {
                                        isInbuiltListening -> uiContext.getString(R.string.ui_listening)
                                        attachedSkills.isNotEmpty() -> uiContext.getString(R.string.ui_add_a_note_or_send)
                                        busy -> uiContext.getString(R.string.ui_queue_message)
                                        desktop && !chatOnly -> uiContext.getString(R.string.ui_describe_a_task)
                                        else -> uiContext.getString(R.string.ui_message)
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = inputTextStyle,
                                    color = if (isInbuiltListening) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                // The decorator's inner field measures as wide as its widest
                                // line, so a short or multi-line draft sat as a narrow,
                                // centred strip and only that strip took taps, selection and
                                // paste. Stretch it across the field so text always starts at
                                // the left edge and the whole composer is touchable.
                                Layout(content = { innerTextField() }, modifier = Modifier.fillMaxWidth()) { measurables, constraints ->
                                    val width = if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth
                                    val placeable = measurables.firstOrNull()?.measure(
                                        constraints.copy(minWidth = width, maxWidth = width),
                                    )
                                    layout(width, placeable?.height ?: 0) { placeable?.place(0, 0) }
                                }
                            }
                        },
                    )
                }
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .border(
                            width = 1.dp,
                            color = if (desktop || !isGroqActive) Color.Transparent else if (ringAlpha > 0f) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f * ringAlpha)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                            },
                            shape = RoundedCornerShape(26.dp),
                        ),
                )
            }
        }

    }
    val voice: @Composable () -> Unit = {
        when {
            isGroq -> {
                // Groq Whisper mode: Hold to talk, swipe up to lock, swipe left to cancel
                Box(Modifier.size(actionSize), contentAlignment = Alignment.Center) {
                    LockRail(
                        visible = isGroqActive && !isGroqTranscribing && !cancelArmed && !isGroqLocked,
                        progress = lockProgress,
                    )
                    HuliaMicButton(
                        size = actionSize,
                        recording = isGroqActive,
                        cancelArmed = cancelArmed,
                        available = true,
                        level = levels.lastOrNull() ?: 0f,
                        dragX = dragX,
                        dragY = dragY,
                        onStart = { onStartGroqRecord(false) },
                        onTapLock = { onStartGroqRecord(true) },
                        onFinish = onStopAndTranscribeGroq,
                        onCancel = onCancelGroqRecord,
                        onLock = onLockGroqRecord,
                        onCancelArmedChange = onCancelArmedChange,
                        onDrag = { x, y ->
                            dragX = x
                            dragY = y
                        },
                    )
                }
            }

            else -> {
                // Inbuilt voice mode: Simple tap toggle without gesture overlays
                ExpressiveIconButton(
                    onClick = onToggleInbuiltVoice,
                    glassDecoration = false,
                    modifier = Modifier.size(actionSize)
                        .semantics { contentDescription = if (isInbuiltListening) uiContext.getString(R.string.ui_stop_voice_input) else uiContext.getString(R.string.settings_page_voice_title) },
                    shape = RoundedCornerShape(corner),
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = if (isInbuiltListening) MaterialTheme.colorScheme.primary else Color.Transparent,
                        contentColor = if (isInbuiltListening) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                ) {
                    Icon(painterResource(R.drawable.ic_chat_mic), null, Modifier.size(18.dp))
                }
            }
        }
    }
    val trailing: @Composable () -> Unit = {
        // Action button on the right.
        //
        // Native press feedback changes the painted shape, keeping actionSize
        // and the clickable area steady while the input grows or shrinks.
        when {
            isGroqActive && isGroqLocked -> {
                ExpressiveIconButton(preserveFill = true,
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        onStopAndTranscribeGroq()
                    },
                    modifier = Modifier.size(actionSize)
                        .semantics { contentDescription = uiContext.getString(R.string.ui_transcribe_voice_message) },
                    shape = CircleShape,
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    StopGlyph(color = MaterialTheme.colorScheme.onPrimary)
                }
            }

            isGroqActive -> voice()

            showQueueSend && onSendSteered != null -> QueueSendButton(
                size = actionSize,
                enabled = sendAllowed,
                onSend = onSend,
                onSendSteered = onSendSteered,
            )

            showQueueSend -> {
                ExpressiveIconButton(preserveFill = true,
                    onClick = { if (sendAllowed) { haptics.performHapticFeedback(HapticFeedbackType.Confirm); onSend() } },
                    enabled = sendAllowed,
                    modifier = Modifier.size(actionSize)
                        .semantics { contentDescription = uiContext.getString(R.string.ui_queue_message) },
                    shape = RoundedCornerShape(corner),
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Icon(painterResource(R.drawable.ic_chat_arrow_up), null, Modifier.size(20.dp))
                }
            }


            showStopOnly -> {
                ExpressiveIconButton(preserveFill = true,
                    onClick = { haptics.performHapticFeedback(HapticFeedbackType.Confirm); onStop() },
                    modifier = Modifier.size(actionSize)
                        .semantics { contentDescription = uiContext.getString(R.string.settings_action_stop) },
                    shape = RoundedCornerShape(corner),
                    colors = IconButtonDefaults.iconButtonColors(containerColor = buttonColor, contentColor = iconColor),
                ) {
                    StopGlyph(color = iconColor)
                }
            }

            canSend -> {
                ExpressiveIconButton(preserveFill = true,
                    onClick = { if (sendAllowed) { haptics.performHapticFeedback(HapticFeedbackType.Confirm); onSend() } },
                    enabled = sendAllowed,
                    modifier = Modifier.size(actionSize)
                        .semantics { contentDescription = uiContext.getString(R.string.ui_send_message) },
                    shape = RoundedCornerShape(corner),
                    colors = IconButtonDefaults.iconButtonColors(containerColor = buttonColor, contentColor = iconColor),
                ) {
                    Icon(painterResource(R.drawable.ic_chat_arrow_up), null, Modifier.size(20.dp))
                }
            }

            else -> voice()
        }
    }
    val slotSize = actionSize.coerceAtLeast(48.dp)
    val askAsideShown = showQueueSend && !isGroqActive && onAskAside != null
    val voiceSlot = updateTransition(isGroqLocked || isGroqTranscribing || !(micShown || askAsideShown), label = "voice slot")
    val voiceSlotWidth by voiceSlot.animateDp(
        transitionSpec = { expressiveSpatialSpec() }, label = "voiceSlotWidth",
    ) { collapsed -> if (collapsed) 0.dp else slotSize }
    val recorderContent: @Composable () -> Unit = {
        CompositionLocalProvider(LocalHarnessGlassBackdrop provides (LocalHarnessGlassChromeBackdrop.current ?: LocalHarnessGlassBackdrop.current)) {
        // animateContentSize clips drawing outside its bounds, including the hold-to-lock rail.
        Column(if (isGroqActive) Modifier else Modifier.animateContentSize(
            animationSpec = expressiveSpatialSpec(), alignment = Alignment.BottomCenter,
        )) {
            if (!isGroqActive) {
                if (attachedSkills.isNotEmpty()) AttachedSkillsRow(attachedSkills, onRemoveSkill)
                attachments()
            }
            // One layout for both shapes: the field keeps its place in the tree, so focus and
            // the keyboard survive the switch between one row and text-above-buttons.
            ComposerInputLayout(
                stacked = stacked && !isGroqActive && !desktop,
                bottomAligned = !isGroqActive && inputAlignment == Alignment.Bottom,
                modifier = Modifier.fillMaxWidth().heightIn(min = if (isGroqActive) 64.dp else 0.dp).padding(horizontal = 4.dp,
                    vertical = if (isGroqActive || focused && !desktop && LocalHarnessGlass.current.mode == HarnessGlassMode.OFF) 8.dp else 4.dp),
            ) {
                Box(Modifier.layoutId(ComposerSlot.LEADING).width(slotSize), contentAlignment = Alignment.Center) { leading() }
                if (!chatOnly && !isGroqActive) permissionControl?.let { control ->
                    Box(Modifier.layoutId(ComposerSlot.PERMISSION).width(48.dp), contentAlignment = Alignment.Center) { control() }
                }
                Box(Modifier.layoutId(ComposerSlot.FIELD)) { field() }
                if (onImprovePrompt != null && !isGroqActive && value.text.isNotBlank() && !busy &&
                    !value.text.trimStart().startsWith("/")) {
                    Box(Modifier.layoutId(ComposerSlot.IMPROVE).size(48.dp, actionSize), contentAlignment = Alignment.Center) {
                        if (improveShown > 0f) ImprovePromptButton(
                            modifier = Modifier.graphicsLayer {
                                alpha = improveShown.coerceIn(0f, 1f)
                                scaleX = .4f + .6f * improveShown
                                scaleY = .4f + .6f * improveShown
                                rotationZ = (1f - improveShown) * -90f
                            },
                            onClick = { if (typingPaused) onImprovePrompt() },
                        )
                    }
                }
                // The held mic retains its node and position until release or lock.
                Box(Modifier.layoutId(ComposerSlot.VOICE).width(voiceSlotWidth.coerceAtLeast(0.dp)), contentAlignment = Alignment.Center) {
                    // Expose a touch target only after the slot has fully reopened.
                    if (!voiceSlot.currentState && !voiceSlot.targetState) {
                        if (askAsideShown && onAskAside != null) AskAsideButton(actionSize, onAskAside) else voice()
                    }
                }
                Box(Modifier.layoutId(ComposerSlot.SEND).width(slotSize), contentAlignment = Alignment.Center) {
                    when {
                        isGroqLocked -> trailing()
                        isGroqActive -> Spacer(Modifier.size(actionSize))
                        canSend || showStopOnly -> trailing()
                        onLiveMode != null -> ExpressiveIconButton(preserveFill = true,
                            onClick = { haptics.performHapticFeedback(HapticFeedbackType.Confirm); onLiveMode() },
                            modifier = Modifier.size(actionSize).semantics { contentDescription = uiContext.getString(R.string.live_start) },
                            shape = CircleShape,
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary)) {
                            LiveGlyph(color = MaterialTheme.colorScheme.onPrimary)
                        }
                        else -> ExpressiveIconButton(preserveFill = true, onClick = {}, enabled = false,
                            modifier = Modifier.size(actionSize).semantics { contentDescription = uiContext.getString(R.string.ui_send_message) },
                            shape = CircleShape,
                            colors = IconButtonDefaults.iconButtonColors(
                                disabledContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = .38f),
                                disabledContentColor = if (com.androidharness.app.ui.theme.LocalHarnessGlass.current.mode != com.androidharness.app.ui.theme.HarnessGlassMode.OFF) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onPrimary)) {
                            Icon(painterResource(R.drawable.ic_chat_arrow_up), null, Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
        }
    }
    val scheme = MaterialTheme.colorScheme
    val glass = LocalHarnessGlass.current.mode != HarnessGlassMode.OFF
    if (!desktop) {
        val expanded = focused && !isGroqActive
        val inset by animateDpAsState(if (glass) 16.dp else if (expanded) 10.dp else 16.dp,
            expressiveSpatialSpec(), label = "composerInset")
        val pillCorner by animateDpAsState(if (glass || isGroqActive) 32.dp else if (expanded) 30.dp else 28.dp,
            expressiveSpatialSpec(), label = "composerCorner")
        val elevation by animateDpAsState(if (expanded && !glass) 2.dp else 0.dp,
            expressiveSpatialSpec(), label = "composerElevation")
        val outline by animateColorAsState(when {
            glass -> if (expanded) scheme.primary.copy(alpha = .18f) else Color.Transparent
            isGroqActive -> Color.Transparent
            expanded -> scheme.primary.copy(alpha = .55f)
            else -> scheme.outlineVariant.copy(alpha = .55f)
        }, expressiveEffectsSpec(), label = "composerOutline")
        Column(modifier.fillMaxWidth().padding(horizontal = inset, vertical = 8.dp * com.androidharness.app.ui.theme.LocalChatLayout.current.density.scale)
            .testTag("message-composer")
            .shadow(elevation, RoundedCornerShape(pillCorner), clip = false)
            .harnessGlassChrome(if (glass) Color.Transparent else if (isGroqActive) scheme.surfaceContainer else scheme.surfaceContainerHigh,
                RoundedCornerShape(pillCorner), centerOpacityFloor = if (glass) .32f else 0f)
            .border(1.dp, outline, RoundedCornerShape(pillCorner))) { recorderContent() }
    } else {
        Column(modifier.fillMaxWidth()
            .padding(horizontal = if (desktopInput) 12.dp else 20.dp, vertical = if (desktopInput) 6.dp else 12.dp)
            .harnessGlassChrome(if (glass) Color.Transparent else scheme.surfaceContainerHigh, RoundedCornerShape(if (glass || isGroqActive) 24.dp else 14.dp),
                centerOpacityFloor = if (glass) .32f else 0f)
            .border(1.dp, if (isGroqActive) Color.Transparent else if (focused) scheme.primary else scheme.outlineVariant,
                RoundedCornerShape(if (isGroqActive) 24.dp else 14.dp))) { recorderContent() }
    }

}

/** The skills going with this message, on their own line so the text field keeps its width. Tap one to remove it. */
@Composable
private fun AttachedSkillsRow(skills: List<String>, onRemove: (String) -> Unit) {
    val removeLabel = androidx.compose.ui.res.stringResource(R.string.ui_remove_skill)
    val scroll = rememberScrollState()
    // A skill added past the edge scrolls into view.
    LaunchedEffect(skills.size, scroll.maxValue) { scroll.animateScrollTo(scroll.maxValue) }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(scroll).padding(start = 12.dp, end = 12.dp, top = 4.dp).testTag("composer-skills"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        skills.forEach { skill ->
            androidx.compose.runtime.key(skill) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    onClick = { onRemove(skill) },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    ) {
                        Text(skill, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 180.dp))
                        Icon(Icons.Filled.Close, contentDescription = removeLabel, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
    }
}

/**
 * Small tap target at the end of the field: rewrites the draft for review.
 * It never sends or edits by itself; the preview decides.
 */
@Composable
private fun ImprovePromptButton(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    val haptics = LocalHapticFeedback.current
    Box(
        modifier = modifier
            .padding(start = 2.dp)
            .size(36.dp)
            .clip(CircleShape)
            .clickable {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                onClick()
            }
            .semantics { contentDescription = uiContext.getString(R.string.prompt_improve_action) }
            .testTag("composer-improve-prompt"),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Outlined.AutoAwesome, contentDescription = null,
            tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
    }
}

/** Tonal twin of the queue button; the answer opens in the /btw sheet and never joins the chat. */
@Composable
private fun AskAsideButton(size: Dp, onClick: () -> Unit) {
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    val haptics = LocalHapticFeedback.current
    ExpressiveIconButton(preserveFill = true,
        onClick = { haptics.performHapticFeedback(HapticFeedbackType.Confirm); onClick() },
        modifier = Modifier.size(size).testTag("composer-ask-aside")
            .semantics { contentDescription = uiContext.getString(R.string.btw_composer_action) },
        shape = RoundedCornerShape(size / 2),
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
    ) {
        Icon(painterResource(R.drawable.ic_chat_btw), null, Modifier.size(19.dp))
    }
}

// ---------------------------------------------------------------------------
// Lock Rail
// ---------------------------------------------------------------------------

@Composable
private fun LockRail(
    visible: Boolean,
    progress: Float,
) {
    val appear by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = defaultEffectsSpec(),
        label = "lockRailAppear",
    )
    if (appear <= 0.01f) return

    val fill = progress * progress * (3f - 2f * progress)

    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val filled = MaterialTheme.colorScheme.primary
    val glyphColor = if (progress > 0.72f) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    val chevron by animateFloatAsState(-4f * progress, fastSpatialSpec(), label = "lockRailChevron")

    Box(
        modifier = Modifier
            .offset(y = (-84).dp)
            .graphicsLayer {
                alpha = appear
                translationY = (1f - appear) * 24.dp.toPx()
                scaleX = 0.9f + 0.1f * appear + 0.08f * progress
                scaleY = scaleX
            }
            .requiredSize(width = 42.dp, height = 76.dp)
            .shadow(3.dp, RoundedCornerShape(21.dp), clip = false)
            .clip(RoundedCornerShape(21.dp))
            .background(track),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(fraction = fill.coerceIn(0f, 1f))
                .background(filled),
        )
        Column(
            modifier = Modifier.fillMaxSize().padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            LockGlyph(color = glyphColor, size = 18.dp, open = 1f - progress)
            UpGlyph(
                color = glyphColor.copy(alpha = 0.55f + 0.45f * progress),
                size = 16.dp,
                modifier = Modifier.graphicsLayer { translationY = chevron * (1f - progress) },
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Mic Button with Gestures
// ---------------------------------------------------------------------------

@Composable
private fun HuliaMicButton(
    recording: Boolean,
    cancelArmed: Boolean,
    available: Boolean,
    level: Float,
    dragX: Float,
    dragY: Float,
    onStart: () -> Unit,
    onTapLock: () -> Unit = {},
    onFinish: () -> Unit,
    onCancel: () -> Unit,
    onLock: () -> Unit,
    onCancelArmedChange: (Boolean) -> Unit,
    onDrag: (Float, Float) -> Unit,
    size: Dp = 52.dp,
) {
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    val haptics = LocalHapticFeedback.current

    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    var windowPosition by remember { mutableStateOf(Offset.Zero) }
    val start by rememberUpdatedState(onStart)
    val tapLock by rememberUpdatedState(onTapLock)
    val finish by rememberUpdatedState(onFinish)
    val cancel by rememberUpdatedState(onCancel)
    val lock by rememberUpdatedState(onLock)
    val armCancel by rememberUpdatedState(onCancelArmedChange)
    val drag by rememberUpdatedState(onDrag)

    val background by animateColorAsState(
        targetValue = when {
            cancelArmed -> MaterialTheme.colorScheme.error
            recording -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.surfaceContainerHighest
        },
        animationSpec = expressiveEffectsSpec(),
        label = "micColor",
    )
    val glyphColor by animateColorAsState(
        targetValue = when {
            cancelArmed -> MaterialTheme.colorScheme.onError
            recording -> MaterialTheme.colorScheme.onPrimary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = expressiveEffectsSpec(),
        label = "micGlyphColor",
    )
    val corner by animateDpAsState(
        targetValue = if (LocalHarnessGlass.current.mode != HarnessGlassMode.OFF) size / 2 else if (recording) 26.dp else 17.dp,
        animationSpec = expressiveSpatialSpec(),
        label = "micCorner",
    )
    val buttonScale by animateFloatAsState(
        targetValue = if (pressed || recording) 1.03f else 1f,
        animationSpec = expressiveSpatialSpec(),
        label = "micScale",
    )

    val density = LocalDensity.current
    val cancelDistancePx = with(density) { CancelDistance.toPx() }
    val lockDistancePx = with(density) { LockDistance.toPx() }

    Box(contentAlignment = Alignment.Center) {

        Box(
            modifier = Modifier
                .size(size)
                // Track window coordinates because opening the recording panel
                // changes the input height while this gesture is still in progress.
                .onGloballyPositioned { windowPosition = it.positionInWindow() }
                .pointerInput(available) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)

                        if (!available) return@awaitEachGesture
                        val press = PressInteraction.Press(down.position)
                        interactions.tryEmit(press)
                        val origin = down.position + windowPosition
                        val deadline = down.uptimeMillis + viewConfiguration.longPressTimeoutMillis
                        var armed = false
                        var locked = false
                        var started = false
                        try {
                            while (true) {
                                val event = if (started) awaitPointerEvent() else withTimeoutOrNull(
                                    (deadline - android.os.SystemClock.uptimeMillis()).coerceAtLeast(1L)
                                ) { awaitPointerEvent() }
                                if (event == null) {
                                    started = true
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    start()
                                    continue
                                }
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                val delta = change.position + windowPosition - origin
                                if (!started && delta.getDistance() > viewConfiguration.touchSlop) {
                                    started = true
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    start()
                                }
                                if (!started) continue
                                change.consume()
                                drag(delta.x, delta.y)
                                val vertical = -delta.y > abs(delta.x)
                                if (vertical && -delta.y >= lockDistancePx) {
                                    locked = true
                                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                                    lock()
                                    break
                                }
                                val away = !vertical && delta.x <= -cancelDistancePx
                                if (away != armed) {
                                    armed = away
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    armCancel(away)
                                }
                            }
                            if (!started) {
                                down.consume()
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                tapLock()
                            } else if (!locked) {
                                if (armed) cancel() else finish()
                            }
                        } finally {
                            interactions.tryEmit(PressInteraction.Release(press))
                            drag(0f, 0f)
                            armCancel(false)
                        }
                    }
                }
                .semantics {
                    onClick {
                        if (available && !recording) onTapLock()
                        available && !recording
                    }
                    contentDescription = if (recording) {
                        uiContext.getString(R.string.ui_recording_release_to_send_slide_left_to)
                    } else {
                        uiContext.getString(R.string.ui_tap_to_lock_recording_hold_to_record)
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(size)
                    .graphicsLayer {
                        scaleX = buttonScale
                        scaleY = buttonScale
                        translationX = dragX.coerceIn(-cancelDistancePx * 1.15f, 0f)
                        translationY = dragY.coerceIn(-lockDistancePx, 0f)
                    }
                    .clip(RoundedCornerShape(corner))
                    .then(if (LocalHarnessGlass.current.mode != HarnessGlassMode.OFF && !recording && !cancelArmed) Modifier
                        else Modifier.harnessGlassChrome(background, RoundedCornerShape(corner)))
                    .indication(interactions, ripple(color = glyphColor)),
                contentAlignment = Alignment.Center,
            ) {
                Crossfade(targetState = cancelArmed, animationSpec = expressiveEffectsSpec(), label = "micCancelGlyph") { cancelling ->
                    if (cancelling) TrashGlyph(color = glyphColor) else MicGlyph(color = glyphColor)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Leading Attachment Button
// ---------------------------------------------------------------------------

@Composable
private fun ComposerLeadingButton(
    onPickImage: () -> Unit,
    onPickFile: () -> Unit,
    onSchedule: (() -> Unit)?,
    scheduleUnavailableReason: String?,
    onLiveMode: (() -> Unit)?,
    /** Set while the mic button is hidden. */
    onVoiceInput: (() -> Unit)? = null,
    autoSendEnabled: Boolean = false,
    autoSendShowInPlus: Boolean = true,
    onToggleAutoSend: (() -> Unit)? = null,
    size: Dp = 52.dp,
    contextRing: ContextRing? = null,
) {
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    val haptics = LocalHapticFeedback.current
    var expanded by remember { mutableStateOf(false) }
    var contextOpen by remember { mutableStateOf(false) }

    Box {
        if (contextRing != null) ContextRingPlusButton(
            meter = contextRing.meter,
            active = expanded || contextOpen,
            size = size,
            onClick = { haptics.performHapticFeedback(HapticFeedbackType.Confirm); expanded = true },
            onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); contextOpen = true },
        ) else ExpressiveIconButton(
            onClick = { haptics.performHapticFeedback(HapticFeedbackType.Confirm); expanded = true },
            glassDecoration = false,
            modifier = Modifier.size(size)
                .semantics { contentDescription = uiContext.getString(R.string.ui_message_actions) },
            shape = if (LocalHarnessGlass.current.mode != HarnessGlassMode.OFF) CircleShape else RoundedCornerShape(17.dp),
            colors = IconButtonDefaults.iconButtonColors(
                containerColor = if (expanded) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                contentColor = if (expanded) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        ) {
            Icon(painterResource(R.drawable.ic_chat_plus), null, Modifier.size(18.dp))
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
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                leadingIcon = { ImageGlyph(color = MaterialTheme.colorScheme.onSurfaceVariant, size = 18.dp) },
                onClick = {
                    expanded = false
                    onPickImage()
                },
            )
            DropdownMenuItem(
                text = { Text(uiContext.getString(R.string.ui_any_file)) },
                leadingIcon = { Icon(Icons.Outlined.Description, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp)) },
                onClick = {
                    expanded = false
                    onPickFile()
                },
            )
            if (onVoiceInput != null) DropdownMenuItem(
                text = { Text(uiContext.getString(R.string.composer_voice_input)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_chat_mic), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                onClick = { expanded = false; onVoiceInput() },
            )
            if (onToggleAutoSend != null && autoSendShowInPlus) {
                androidx.compose.material3.HorizontalDivider()
                DropdownMenuItem(
                    text = {
                        androidx.compose.foundation.layout.Column {
                            Text(uiContext.getString(R.string.settings_voice_auto_send))
                            Text(uiContext.getString(R.string.settings_voice_auto_send_desc), style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp)) },
                    trailingIcon = { Text(if (autoSendEnabled) "ON" else "OFF", style = MaterialTheme.typography.labelSmall, color = if (autoSendEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) },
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
                                color = MaterialTheme.colorScheme.tertiary)
                        }
                    },
                    leadingIcon = { LiveGlyph(color = MaterialTheme.colorScheme.onSurfaceVariant, size = 18.dp) },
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
        contextRing?.popover?.invoke(contextOpen) { contextOpen = false }
    }
}

/**
 * The + button for coding conversations: the context window fills a ring around it.
 * Tap opens the + menu, long-press jumps straight to context and usage.
 */
@Composable
private fun ContextRingPlusButton(
    meter: ContextMeter,
    active: Boolean,
    size: Dp,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .88f else 1f, expressiveSpatialSpec(), label = "plusRingScale")
    val progress by animateFloatAsState(meter.fraction, expressiveEffectsSpec(), label = "plusRingProgress")
    val container by animateColorAsState(if (active) scheme.secondaryContainer else Color.Transparent,
        expressiveEffectsSpec(), label = "plusRingContainer")
    val glyph by animateColorAsState(if (active) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
        expressiveEffectsSpec(), label = "plusRingGlyph")
    val ringSize = (size - 6.dp).coerceIn(30.dp, 40.dp)
    val actions = uiContext.getString(R.string.ui_message_actions)
    val contextLabel = uiContext.getString(R.string.ui_context_and_usage)
    Box(
        Modifier.size(size)
            .combinedClickable(
                interactionSource = interactions,
                indication = null,
                onClickLabel = actions,
                role = androidx.compose.ui.semantics.Role.Button,
                onLongClickLabel = contextLabel,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .semantics {
                contentDescription = actions
                stateDescription = "$contextLabel: ${meter.summary}"
            }
            .testTag("composer-plus"),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(ringSize)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(CircleShape)
                .background(container)
                .indication(interactions, ripple())
                .drawWithContent {
                    drawContent()
                    drawContextRing(meter, 2.5.dp, progress)
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_chat_plus), null, Modifier.size(18.dp), tint = glyph)
        }
    }
}

/**
 * Send while the agent works. Tap queues with the Settings steering mode;
 * holding opens a menu to steer at the next step or wait for the task to end.
 */
@Composable
private fun QueueSendButton(
    size: Dp,
    enabled: Boolean,
    onSend: () -> Unit,
    onSendSteered: (SteeringMode) -> Unit,
) {
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    var menuOpen by remember { mutableStateOf(false) }
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val held = pressed || menuOpen
    val corner by animateDpAsState(if (held) 12.dp else size / 2, expressiveSpatialSpec(), label = "queueSendCorner")
    val scale by animateFloatAsState(if (pressed) .9f else 1f, expressiveSpatialSpec(), label = "queueSendScale")
    val glass = LocalHarnessGlass.current.mode != HarnessGlassMode.OFF
    val face = if (glass) 40.dp else size
    val shape = RoundedCornerShape(corner.coerceAtMost(face / 2))
    val fill = if (enabled) scheme.primary else scheme.primary.copy(alpha = .38f)
    val sendLabel = uiContext.getString(R.string.ui_queue_message)
    val chooseLabel = uiContext.getString(R.string.steering_send_menu_label)
    Box {
        Box(
            Modifier.size(size)
                .combinedClickable(
                    interactionSource = interactions,
                    indication = null,
                    enabled = enabled,
                    role = androidx.compose.ui.semantics.Role.Button,
                    onClickLabel = sendLabel,
                    onLongClickLabel = chooseLabel,
                    onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); menuOpen = true },
                    onClick = { haptics.performHapticFeedback(HapticFeedbackType.Confirm); onSend() },
                )
                .semantics { contentDescription = sendLabel }
                .testTag("composer-queue-send"),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(face)
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .then(if (glass) Modifier.harnessGlass(fill, shape) else Modifier)
                    .clip(shape)
                    .background(if (glass) fill.copy(alpha = fill.alpha * .88f) else fill)
                    .indication(interactions, ripple(color = scheme.onPrimary)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_chat_arrow_up), null, Modifier.size(20.dp), tint = scheme.onPrimary)
            }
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
        shape = CircleShape,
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

@Composable
fun SendGlyph(color: Color, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val weight = w * 0.115f
        val tip = Offset(w / 2f, h * 0.16f)

        drawLine(color, Offset(w / 2f, h * 0.86f), tip, weight, StrokeCap.Round)
        drawLine(color, Offset(w * 0.20f, h * 0.48f), tip, weight, StrokeCap.Round)
        drawLine(color, Offset(w * 0.80f, h * 0.48f), tip, weight, StrokeCap.Round)
    }
}

/**
 * Stop, drawn as a rounded outline like [SendGlyph] and [MicGlyph] rather than
 * dropped in as a filled Material icon, so the send/stop/mic states of the same
 * button read as one set instead of two.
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
fun PlusGlyph(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val weight = w * 0.115f

        drawLine(color, Offset(w * 0.5f, h * 0.22f), Offset(w * 0.5f, h * 0.78f), weight, StrokeCap.Round)
        drawLine(color, Offset(w * 0.22f, h * 0.5f), Offset(w * 0.78f, h * 0.5f), weight, StrokeCap.Round)
    }
}

@Composable
fun TrashGlyph(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val weight = w * 0.11f

        drawLine(color, Offset(w * 0.20f, h * 0.28f), Offset(w * 0.80f, h * 0.28f), weight, StrokeCap.Round)
        drawLine(color, Offset(w * 0.40f, h * 0.16f), Offset(w * 0.60f, h * 0.16f), weight, StrokeCap.Round)
        drawLine(color, Offset(w * 0.30f, h * 0.40f), Offset(w * 0.35f, h * 0.82f), weight, StrokeCap.Round)
        drawLine(color, Offset(w * 0.70f, h * 0.40f), Offset(w * 0.65f, h * 0.82f), weight, StrokeCap.Round)
        drawLine(color, Offset(w * 0.35f, h * 0.82f), Offset(w * 0.65f, h * 0.82f), weight, StrokeCap.Round)
    }
}

@Composable
fun UpGlyph(color: Color, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val weight = w * 0.12f
        val tip = Offset(w / 2f, h * 0.36f)

        drawLine(color, Offset(w * 0.24f, h * 0.60f), tip, weight, StrokeCap.Round)
        drawLine(color, tip, Offset(w * 0.76f, h * 0.60f), weight, StrokeCap.Round)
    }
}

@Composable
fun BackGlyph(color: Color, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val weight = w * 0.115f
        val tip = Offset(w * 0.34f, h / 2f)

        drawLine(color, Offset(w * 0.84f, h / 2f), tip, weight, StrokeCap.Round)
        drawLine(color, Offset(w * 0.58f, h * 0.24f), tip, weight, StrokeCap.Round)
        drawLine(color, Offset(w * 0.58f, h * 0.76f), tip, weight, StrokeCap.Round)
    }
}

@Composable
fun LockGlyph(
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    open: Float = 0f,
) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val weight = w * 0.11f
        val lift = h * 0.10f * open.coerceIn(0f, 1f)

        drawArc(
            color = color,
            startAngle = 180f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.30f, h * 0.16f - lift),
            size = Size(w * 0.40f, h * 0.36f),
            style = Stroke(width = weight, cap = StrokeCap.Round),
        )
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.20f, h * 0.46f),
            size = Size(w * 0.60f, h * 0.38f),
            cornerRadius = CornerRadius(w * 0.13f),
        )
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

private fun formatClipDuration(durationMs: Int): String {
    val totalSec = (durationMs / 1000).coerceAtLeast(0)
    val min = totalSec / 60
    val sec = totalSec % 60
    return String.format("%02d:%02d", min, sec)
}

/** How long typing must pause before the improve button appears. */
private const val IMPROVE_BUTTON_PAUSE_MS = 1_200L

private enum class ComposerSlot { LEADING, PERMISSION, FIELD, IMPROVE, VOICE, SEND }

/**
 * Places the composer's pieces either in one row (buttons beside the text) or, when
 * [stacked], with the text across the full width and the buttons in a row below it.
 * The children never change order, so switching keeps the text field's focus.
 */
@Composable
private fun ComposerInputLayout(
    stacked: Boolean,
    bottomAligned: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(content, modifier) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        fun slot(id: ComposerSlot) = measurables.firstOrNull { it.layoutId == id }
        val start = listOfNotNull(slot(ComposerSlot.LEADING), slot(ComposerSlot.PERMISSION)).map { it.measure(loose) }
        val end = listOfNotNull(slot(ComposerSlot.IMPROVE), slot(ComposerSlot.VOICE), slot(ComposerSlot.SEND)).map { it.measure(loose) }
        val width = constraints.maxWidth
        val startWidth = start.sumOf { it.width }
        val endWidth = end.sumOf { it.width }
        val fieldWidth = if (stacked) width else (width - startWidth - endWidth).coerceAtLeast(0)
        val field = slot(ComposerSlot.FIELD)?.measure(loose.copy(minWidth = fieldWidth, maxWidth = fieldWidth))
        val buttonsHeight = (start + end).maxOfOrNull { it.height } ?: 0
        val fieldHeight = field?.height ?: 0
        val height = (if (stacked) fieldHeight + buttonsHeight else maxOf(fieldHeight, buttonsHeight))
            .coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) {
            if (stacked) {
                field?.place(0, 0)
                val rowTop = height - buttonsHeight
                var x = 0
                start.forEach { it.place(x, rowTop + (buttonsHeight - it.height) / 2); x += it.width }
                x = width - endWidth
                end.forEach { it.place(x, rowTop + (buttonsHeight - it.height) / 2); x += it.width }
            } else {
                fun y(h: Int) = if (bottomAligned) height - h else (height - h) / 2
                var x = 0
                start.forEach { it.place(x, y(it.height)); x += it.width }
                field?.let { it.place(x, y(it.height)); x += it.width }
                end.forEach { it.place(x, y(it.height)); x += it.width }
            }
        }
    }
}

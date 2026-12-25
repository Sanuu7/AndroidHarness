package com.androidharness.app.ui.chat

import com.androidharness.app.ui.theme.HarnessGlassSwitch as Switch
import com.androidharness.app.R
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.graphicsLayer

import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidharness.app.agent.*
import com.androidharness.app.core.Role
import com.androidharness.app.ui.common.Button
import com.androidharness.app.ui.common.FilledTonalButton
import com.androidharness.app.ui.common.IconButton
import com.androidharness.app.ui.common.TextButton

/** True while a paused task is worth a card; the list host and the card share this gate. */
internal fun shouldShowTaskProgress(record: TaskRecord, busy: Boolean): Boolean =
    record.resumable && record.status != "running" && !busy && record.goal?.quotaWait == null &&
        !com.androidharness.app.llm.HarnessFreeLimit.suppressRecovery(record.reason, record.provider)

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun TaskProgressCard(
    record: TaskRecord, busy: Boolean, onResume: () -> Unit, onSettings: () -> Unit,
    /** Opens the resume prompt editor; null keeps the plain Resume button. */
    onEditPrompt: (() -> Unit)? = null,
    /** Drops this chat's own prompt so it follows the app setting; null when there is nothing to drop. */
    onResetPrompt: (() -> Unit)? = null,
    /** True while any custom resume prompt (this chat's or the app's) is in effect. */
    customPrompt: Boolean = false,
    /** Leaves the paused state without retrying; null hides the button. */
    onDismiss: (() -> Unit)? = null,
    /** Opens the stall timeout picker; shown only when the stream stalled. */
    onWaitLonger: (() -> Unit)? = null,
) {
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    if (!shouldShowTaskProgress(record, busy)) return
    var details by remember { mutableStateOf(false) }
    val summary = PausedReason.summary(record.reason)
    val scheme = MaterialTheme.colorScheme
    val interrupted = record.status == "interrupted"
    MaterialTheme(motionScheme = MotionScheme.expressive()) {
        Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            shape = MaterialTheme.shapes.extraLarge, color = scheme.surfaceContainer,
            border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.5f))) {
            Column(Modifier.padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(shape = MaterialShapes.Cookie6Sided.toShape(), modifier = Modifier.size(36.dp),
                        color = if (interrupted) scheme.errorContainer else scheme.secondaryContainer) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(if (interrupted) Icons.Default.ErrorOutline else Icons.Default.Pause, null, Modifier.size(20.dp),
                                tint = if (interrupted) scheme.onErrorContainer else scheme.onSecondaryContainer)
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(if (interrupted) uiContext.getString(R.string.ui_task_interrupted) else uiContext.getString(R.string.ui_task_paused),
                            style = MaterialTheme.typography.titleMedium)
                        // A provider's raw error body can be kilobytes long; the card keeps
                        // one short lead and the full text stays behind Details.
                        Text(summary ?: uiContext.getString(R.string.ui_your_progress_is_saved_continue_from_the),
                            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                            maxLines = PausedReason.SUMMARY_LINES, overflow = TextOverflow.Ellipsis)
                    }
                    record.reason?.let { CopyIconButton(it) }
                }
                if (record.autoContinue && record.autoContinueAttempts >= record.autoContinueLimit.coerceIn(1, 5)) {
                    Text(uiContext.getString(R.string.ui_auto_continue_limit_reached_resume_manually_to),
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    if (customPrompt && onEditPrompt != null) CustomPromptChip(onClick = onEditPrompt)
                    if (PausedReason.hasMore(record.reason))
                        TextButton(onClick = { details = true }) { Text(uiContext.getString(R.string.ui_details)) }
                    onDismiss?.let { dismiss ->
                        TextButton(onClick = dismiss) { Text(uiContext.getString(R.string.settings_action_close)) }
                    }
                    if (onWaitLonger != null && StreamRetrier.isStallFailure(record.reason))
                        TextButton(onClick = onWaitLonger) { Text(uiContext.getString(R.string.stall_timeout_wait_longer)) }
                    else TextButton(onClick = onSettings) { Text(uiContext.getString(R.string.ui_context_limits)) }
                    ResumeSplitButton(uiContext.getString(R.string.ui_resume_task), onResume,
                        onEditPrompt = onEditPrompt, onResetPrompt = onResetPrompt)
                }
            }
        }
    }
    if (details) AlertDialog(
        onDismissRequest = { details = false },
        title = {
            Text(uiContext.getString(if (interrupted) R.string.ui_task_interrupted else R.string.ui_task_paused))
        },
        text = {
            // Scrolls inside the dialog: the alert itself never grows past the screen.
            SelectionContainer {
                Text(record.reason.orEmpty(), style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()))
            }
        },
        confirmButton = {
            TextButton(onClick = { details = false }) { Text(uiContext.getString(R.string.settings_action_close)) }
        },
    )
}

@Composable
fun MessageQueueCard(
    queue: List<QueuedPrompt>, onEdit: (String, String) -> Unit, onRemove: (String) -> Unit,
    onMove: (String, Int) -> Unit, onSendNow: (String) -> Unit,
    /** AH Auto while a run works: the agent reads these at its next step. */
    readAtNextStep: Boolean = false,
) {
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    if (queue.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<QueuedPrompt?>(null) }
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column {
            Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 14.dp)
                .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                    Text(uiContext.getString(R.string.ui_queued_extra69, (queue.size).toString()), style = MaterialTheme.typography.labelLarge)
                    if (readAtNextStep) Text(uiContext.getString(R.string.steering_queue_badge), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary)
                    if (!expanded) {
                        val first = queue.first()
                        // Show the queued message the way the sent bubble will look: its text,
                        // then its attached images and files as chips, never the raw inline
                        // file block hidden inside the message text.
                        val (previewText, previewFiles) = remember(first.text) {
                            FileAttachments.splitForDisplay(com.androidharness.app.core.response.UserMessageContent.visibleText(first.text))
                        }
                        if (previewText.isNotBlank()) Text(previewText, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        QueuedAttachmentChips(first.images, previewFiles)
                    }
                }
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, uiContext.getString(R.string.ui_manage_queue))
            }
            if (expanded) Column(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
                Text(uiContext.getString(if (readAtNextStep) R.string.steering_queue_next_step else R.string.ui_sends_after_this_chat_s_run_finished), modifier = Modifier.padding(12.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                queue.forEachIndexed { index, item ->
                    HorizontalDivider()
                    Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
                        val (itemText, itemFiles) = remember(item.text) {
                            FileAttachments.splitForDisplay(com.androidharness.app.core.response.UserMessageContent.visibleText(item.text))
                        }
                        if (itemText.isNotBlank()) Text(itemText, maxLines = 3, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().clickable { editing = item }.padding(4.dp),
                            style = MaterialTheme.typography.bodySmall)
                        Box(Modifier.fillMaxWidth().clickable { editing = item }.padding(horizontal = 4.dp)) {
                            QueuedAttachmentChips(item.images, itemFiles)
                        }
                        FlowRow(Modifier.fillMaxWidth()) {
                            IconButton(onClick = { onMove(item.id, -1) }, enabled = index > 0) {
                                Icon(Icons.Default.KeyboardArrowUp, uiContext.getString(R.string.ui_move_message_up))
                            }
                            IconButton(onClick = { onMove(item.id, 1) }, enabled = index < queue.lastIndex) {
                                Icon(Icons.Default.KeyboardArrowDown, uiContext.getString(R.string.ui_move_message_down))
                            }
                            IconButton(onClick = { editing = item }) { Icon(Icons.Default.Edit, uiContext.getString(R.string.ui_edit_queued_message)) }
                            IconButton(onClick = { onRemove(item.id) }) { Icon(Icons.Default.Close, uiContext.getString(R.string.ui_remove_queued_message)) }
                            TextButton(onClick = { onSendNow(item.id) }) { Text(uiContext.getString(R.string.ui_send_now)) }
                        }
                    }
                }
            }
        }
    }
    editing?.let { item ->
        // Keep file blocks out of the editable text, then put them back on save so the
        // queued message still carries its files (and their chips) when it is sent.
        val (initialText, blocks) = remember(item.id) {
            com.androidharness.app.core.response.UserMessageContent.visibleText(item.text).let { visible ->
                FileAttachments.splitForEdit(visible).let { (text, files) -> text to files.map { it.raw } }
            }
        }
        var text by remember(item.id) { mutableStateOf(initialText) }
        AlertDialog(onDismissRequest = { editing = null }, title = { Text(uiContext.getString(R.string.ui_edit_queued_message)) },
            text = { OutlinedTextField(text, { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 8) },
            confirmButton = { TextButton(onClick = {
                onEdit(item.id, com.androidharness.app.core.response.UserMessageContent.edit(FileAttachments.rejoin(text, blocks), item.text))
                editing = null
            }, enabled = text.isNotBlank() || blocks.isNotEmpty() || item.images.isNotEmpty()) { Text(uiContext.getString(R.string.settings_action_save)) } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(uiContext.getString(R.string.settings_action_cancel)) } })
    }
}

/** Attached images and files of a queued message, drawn as the chips the sent bubble will show. */
@Composable
private fun QueuedAttachmentChips(
    images: List<com.androidharness.app.core.ImageRef>,
    files: List<FileAttachments.Block>,
) {
    if (images.isEmpty() && files.isEmpty()) return
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.padding(vertical = 3.dp),
    ) {
        images.forEach { ref ->
            com.androidharness.app.ui.chat.components.AttachmentChip(
                ref.caption ?: ref.name, "", Icons.Outlined.Image)
        }
        files.forEach { chip ->
            com.androidharness.app.ui.chat.components.AttachmentChip(
                chip.name, chip.sizeLabel, Icons.Outlined.Description)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskSettingsSheet(
    state: ChatUiState, onDismiss: () -> Unit,
    onSave: (String, String?, TaskLimits, Boolean) -> Unit,
    onRecoveryChange: (Boolean, Int) -> Unit,
    /** Null clears this chat's own resume prompt so it follows the app setting. */
    onResumePrompt: (String?) -> Unit = {},
) {
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    val record = state.taskControl
    var editPrompt by rememberSaveable { mutableStateOf(false) }
    val savedSummary = record.summaryOverride ?: state.messages.lastOrNull {
        it.role == Role.SYSTEM && it.text.startsWith(AgentEngine.COMPACTION_PREFIX)
    }?.text?.removePrefix(AgentEngine.COMPACTION_PREFIX)?.trim().orEmpty()
    var pins by remember(state.sessionId) { mutableStateOf(record.pins) }
    var summary by remember(state.sessionId) { mutableStateOf(savedSummary) }
    var tokens by remember { mutableStateOf(record.limits.tokens.takeIf { it > 0 }?.toString().orEmpty()) }
    var cost by remember { mutableStateOf(record.limits.cost.takeIf { it > 0 }?.toString().orEmpty()) }
    var minutes by remember { mutableStateOf(record.limits.minutes.takeIf { it > 0 }?.toString().orEmpty()) }
    var clearOlder by remember { mutableStateOf(false) }
    val valid = (tokens.isBlank() || (tokens.toLongOrNull() ?: -1) > 0) &&
        (cost.isBlank() || cost.toDoubleOrNull()?.let { it.isFinite() && it > 0 } == true) &&
        (minutes.isBlank() || (minutes.toLongOrNull() ?: -1) in 1..525600)
    if (editPrompt) {
        ResumePromptSheet(
            description = uiContext.getString(R.string.resume_prompt_chat_detail),
            current = RunRecovery.resolvePrompt(record.resumePrompt, state.resumePrompt),
            fallback = RunRecovery.resolvePrompt(null, state.resumePrompt),
            isCustom = record.resumePrompt != null,
            resetLabel = uiContext.getString(R.string.resume_prompt_reset_chat),
            onSave = onResumePrompt,
            onDismiss = { editPrompt = false },
        )
    }
    val isChat = state.conversation.isChat
    // Usage first; the other pages exist only for coding tasks.
    val pages = if (isChat) listOf(0) else listOf(0, 1, 2, 3)
    var page by rememberSaveable { mutableIntStateOf(0) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp)) {
            Text(uiContext.getString(if (isChat) R.string.ui_context_and_usage else R.string.ui_context_limits),
                style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 12.dp))
            if (pages.size > 1) ContextSheetTabs(page) { page = it }
            AnimatedContent(page, transitionSpec = {
                val forward = targetState > initialState
                (slideInHorizontally(spring(dampingRatio = 0.8f, stiffness = 420f)) { if (forward) it / 3 else -it / 3 } +
                    fadeIn(tween(200, delayMillis = 40))) togetherWith
                    (slideOutHorizontally(tween(160)) { if (forward) -it / 4 else it / 4 } + fadeOut(tween(110))) using
                    SizeTransform(clip = false) { _, _ -> spring(dampingRatio = 0.85f, stiffness = 420f) }
            }, label = "Context sheet page", modifier = Modifier.weight(1f, fill = false)) { current ->
                Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(top = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (state.busy && (current == 1 || current == 2)) PauseNote(uiContext.getString(R.string.ui_pause_the_task_to_edit_these_settings))
                    when (current) {
                        0 -> ContextUsageContent(state)
                        1 -> {
                        Text(uiContext.getString(R.string.ui_keep_the_instructions_that_matter_and_choose),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(pins, { pins = it }, label = { Text(uiContext.getString(R.string.ui_pinned_instructions)) },
                            placeholder = { Text(uiContext.getString(R.string.ui_use_kotlin_keep_the_current_theme)) },
                            modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 5, enabled = !state.busy)
                        OutlinedTextField(summary, { summary = it }, label = { Text(uiContext.getString(R.string.ui_saved_summary)) },
                            placeholder = { Text(uiContext.getString(R.string.ui_no_summary_saved_yet)) },
                            modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 7, enabled = !state.busy)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(uiContext.getString(R.string.ui_remove_older_context), style = MaterialTheme.typography.bodyMedium)
                                Text(uiContext.getString(R.string.ui_keep_the_latest_user_turn_summary_and),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(clearOlder, { clearOlder = it }, enabled = !state.busy)
                        }
}
                        2 -> {
                        Text(uiContext.getString(R.string.ui_optional_limits_for_the_whole_task_including),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedTextField(tokens, { tokens = it }, label = { Text(uiContext.getString(R.string.ui_total_tokens)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !state.busy)
                        OutlinedTextField(cost, { cost = it }, label = { Text(uiContext.getString(R.string.ui_estimated_cost_usd)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !state.busy)
                        OutlinedTextField(minutes, { minutes = it }, label = { Text(uiContext.getString(R.string.ui_active_time_minutes)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !state.busy)
                        Text(uiContext.getString(R.string.ui_pauses_before_the_next_request_or_action),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (record.usedTokens > 0 || record.elapsedMs > 0) Text(
                            uiContext.getString(R.string.ui_used_tokens_min, (record.usedTokens).toString(), ("%.4f".format(record.usedCost)).toString(), (record.elapsedMs / 60000).toString()),
                            style = MaterialTheme.typography.labelMedium)
                        if (!valid) Text(uiContext.getString(R.string.ui_enter_a_positive_number_or_leave_blank), color = MaterialTheme.colorScheme.error)

                            LimitMeters(record, tokens, cost, minutes)
                        }
                        else -> {
                        Row(Modifier.fillMaxWidth().clickable {
                            onRecoveryChange(!record.autoContinue, record.autoContinueLimit)
                        }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(uiContext.getString(R.string.ui_auto_continue), style = MaterialTheme.typography.bodyLarge)
                                Text(uiContext.getString(R.string.ui_resume_saved_progress_after_a_server_or),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(record.autoContinue, { onRecoveryChange(it, record.autoContinueLimit) })
                        }
                        Text(uiContext.getString(R.string.ui_uses_the_same_prompt_as_resume_task),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Surface(onClick = { editPrompt = true }, shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 48.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(uiContext.getString(R.string.resume_prompt_title), style = MaterialTheme.typography.bodyLarge)
                                    Text(uiContext.getString(when {
                                        record.resumePrompt != null -> R.string.resume_prompt_value_chat
                                        state.resumePrompt.isNotBlank() -> R.string.resume_prompt_value_app
                                        else -> R.string.resume_prompt_value_builtin
                                    }), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                                    Text(RunRecovery.resolvePrompt(record.resumePrompt, state.resumePrompt), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Default.Edit, uiContext.getString(R.string.resume_prompt_edit), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(uiContext.getString(R.string.ui_retry_limit_per_task), modifier = Modifier.weight(1f))
                            IconButton(onClick = { onRecoveryChange(record.autoContinue, record.autoContinueLimit - 1) },
                                enabled = record.autoContinueLimit > 1) { Icon(Icons.Default.Remove, uiContext.getString(R.string.ui_decrease_retry_limit)) }
                            Text("${record.autoContinueLimit.coerceIn(1, 5)}")
                            IconButton(onClick = { onRecoveryChange(record.autoContinue, record.autoContinueLimit + 1) },
                                enabled = record.autoContinueLimit < 5) { Icon(Icons.Default.Add, uiContext.getString(R.string.ui_increase_retry_limit)) }
                        }
                        Text(uiContext.getString(R.string.ui_automatic_continues_used_a_new_task_resets, (record.autoContinueAttempts).toString()),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(uiContext.getString(R.string.ui_changes_are_saved_immediately), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            val action = when (page) { 0, 3 -> 0; else -> 1 }
            AnimatedContent(action, transitionSpec = {
                (fadeIn(tween(180)) + scaleIn(spring(dampingRatio = 0.6f, stiffness = 500f), initialScale = 0.92f)) togetherWith fadeOut(tween(90))
            }, label = "Context sheet action") { kind ->
                if (kind == 0) FilledTonalButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
                    Text(uiContext.getString(if (page == 0) R.string.settings_action_close else R.string.settings_action_done))
                } else Button(onClick = {
                    onSave(pins, if (summary == savedSummary && !clearOlder) record.summaryOverride else summary,
                        TaskLimits(tokens.toLongOrNull() ?: 0, cost.toDoubleOrNull() ?: 0.0, minutes.toLongOrNull() ?: 0), clearOlder)
                    onDismiss()
                }, enabled = valid && !state.busy, modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
                    Text(uiContext.getString(R.string.settings_root_browser_save_confirm))
                }
            }
        }
    }
}


/** Material 3 Expressive connected button group: the picked page's button widens its corners into a pill. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ContextSheetTabs(page: Int, onPage: (Int) -> Unit) {
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    val tabs = listOf(
        Icons.Default.DataUsage to R.string.settings_page_usage_title,
        Icons.Default.PushPin to R.string.ui_context,
        Icons.Default.Speed to R.string.context_tab_limits,
        Icons.Default.Restore to R.string.ui_recovery,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        tabs.forEachIndexed { index, (icon, label) ->
            ToggleButton(
                checked = page == index,
                onCheckedChange = { onPage(index) },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    tabs.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { role = androidx.compose.ui.semantics.Role.Tab },
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val pop by animateFloatAsState(if (page == index) 1.15f else 1f, spring(dampingRatio = 0.4f, stiffness = 600f), label = "Tab icon pop")
                    Icon(icon, null, Modifier.size(18.dp).graphicsLayer { scaleX = pop; scaleY = pop })
                    Text(uiContext.getString(label), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun PauseNote(text: String) {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Default.PauseCircle, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onTertiaryContainer)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
        }
    }
}

/** How much of each set limit this task has used, as wavy meters that fill when shown. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LimitMeters(record: com.androidharness.app.agent.TaskRecord, tokens: String, cost: String, minutes: String) {
    val uiContext = androidx.compose.ui.platform.LocalContext.current
    val meters = listOfNotNull(
        tokens.toLongOrNull()?.takeIf { it > 0 }?.let { Triple(uiContext.getString(R.string.ui_total_tokens), record.usedTokens.toFloat() / it,
            uiContext.getString(R.string.context_limit_used, com.androidharness.app.ui.common.formatTokenCount(record.usedTokens), com.androidharness.app.ui.common.formatTokenCount(it))) },
        cost.toDoubleOrNull()?.takeIf { it > 0 }?.let { Triple(uiContext.getString(R.string.ui_estimated_cost_usd), (record.usedCost / it).toFloat(),
            uiContext.getString(R.string.context_limit_used, "$%.4f".format(record.usedCost), "$%.2f".format(it))) },
        minutes.toLongOrNull()?.takeIf { it > 0 }?.let { Triple(uiContext.getString(R.string.ui_active_time_minutes), record.elapsedMs / 60000f / it,
            uiContext.getString(R.string.context_limit_used, "${record.elapsedMs / 60000}", "$it")) },
    )
    meters.forEachIndexed { index, (label, fraction, detail) ->
        val fill = remember { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(fraction) {
            kotlinx.coroutines.delay(80L * index)
            fill.animateTo(fraction.coerceIn(0f, 1f), spring(dampingRatio = 0.8f, stiffness = 90f))
        }
        val tight = fraction >= 0.85f
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                    Text(detail, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                com.androidharness.app.ui.common.AppLinearProgressIndicator(progress = { fill.value }, modifier = Modifier.fillMaxWidth(),
                    color = if (tight) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
            }
        }
    }
}

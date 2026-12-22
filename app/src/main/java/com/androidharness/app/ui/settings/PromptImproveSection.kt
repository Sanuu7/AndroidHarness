package com.androidharness.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.androidharness.app.AppContainer
import com.androidharness.app.R
import com.androidharness.app.data.AppSettings
import com.androidharness.app.data.PromptImproveStyle
import com.androidharness.app.llm.ModelCatalog
import com.androidharness.app.llm.effectiveApiKey
import com.androidharness.app.ui.chat.components.ModelPickerSheet
import com.androidharness.app.ui.common.TextButton
import kotlinx.coroutines.launch

/**
 * Model and options for the composer's "improve prompt" action.
 *
 * The rewrite defaults to the chat's own model, so the feature works without a
 * second key; picking another provider here keeps a heavy task chat from paying
 * for every rewrite.
 */
@Composable
internal fun PromptImproveSection(container: AppContainer, settings: AppSettings) {
    val uiContext = LocalContext.current
    val providers by container.providers.providers.collectAsStateWithLifecycle(initialValue = emptyList())
    val catalogs by container.providers.catalogs.collectAsStateWithLifecycle(initialValue = emptyMap())
    val scope = rememberCoroutineScope()
    var picking by rememberSaveable { mutableStateOf(false) }
    var managing by rememberSaveable { mutableStateOf(false) }
    var editingInstructions by rememberSaveable { mutableStateOf(false) }
    val selected = providers.firstOrNull { it.id == settings.promptImproveProviderId }
    val pickerProviderId = settings.promptImproveProviderId ?: settings.activeProviderId ?: providers.firstOrNull()?.id

    SettingsAnchor(R.string.settings_anchor_prompt_improve_model) {
        SettingsPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { picking = true },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            stringResource(R.string.settings_anchor_prompt_improve_model),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            when {
                                settings.promptImproveProviderId == null ->
                                    uiContext.getString(R.string.prompt_improve_use_chat_model)
                                selected == null -> uiContext.getString(R.string.ui_selected_provider_unavailable)
                                else -> "${selected.name} · ${settings.promptImproveModel ?: selected.model}"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.prompt_improve_settings_choose_model),
                    )
                }
                Text(
                    uiContext.getString(R.string.prompt_improve_settings_model_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (settings.promptImproveProviderId != null) {
                    TextButton(onClick = { scope.launch { container.settings.setPromptImproveModel(null, null) } }) {
                        Text(stringResource(R.string.prompt_improve_use_chat_model))
                    }
                }
            }
        }
    }

    SettingsAnchor(R.string.settings_anchor_prompt_improve_options) {
        SettingsPanel(Modifier.fillMaxWidth()) {
            Column {
                Row(
                    Modifier.fillMaxWidth()
                        .toggleable(value = settings.promptImproveEnabled, role = Role.Switch,
                            onValueChange = { enabled -> scope.launch { container.settings.setPromptImproveEnabled(enabled) } })
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.prompt_improve_show_title), style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource(R.string.prompt_improve_show_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = settings.promptImproveEnabled, onCheckedChange = null)
                }
                HorizontalDivider(
                    Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .4f),
                )
                Text(
                    stringResource(R.string.prompt_improve_style_title),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
                )
                Column(Modifier.selectableGroup()) {
                    PromptImproveStyle.entries.forEach { style ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 64.dp).selectable(
                                selected = settings.promptImproveStyle == style,
                                role = Role.RadioButton,
                                onClick = { scope.launch { container.settings.setPromptImproveStyle(style) } },
                            ).padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(stringResource(style.label()), style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    stringResource(style.description()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            RadioButton(selected = settings.promptImproveStyle == style, onClick = null)
                        }
                    }
                }
                Text(
                    stringResource(R.string.prompt_improve_style_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                )
            }
        }
    }

    SettingsAnchor(R.string.settings_anchor_prompt_improve_custom) {
        SettingsPanel(Modifier.fillMaxWidth()) {
            Column {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { editingInstructions = true }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            stringResource(R.string.settings_anchor_prompt_improve_custom),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            settings.promptImproveInstructions.ifBlank {
                                uiContext.getString(R.string.prompt_improve_custom_empty)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = stringResource(R.string.prompt_improve_custom_edit),
                    )
                }
                HorizontalDivider(
                    Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .4f),
                )
                Row(
                    Modifier.fillMaxWidth()
                        .toggleable(
                            value = settings.promptImproveReplaceInstructions,
                            role = Role.Switch,
                            onValueChange = { replace ->
                                scope.launch { container.settings.setPromptImproveReplaceInstructions(replace) }
                            },
                        )
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            stringResource(R.string.prompt_improve_custom_replace),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            stringResource(R.string.prompt_improve_custom_replace_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = settings.promptImproveReplaceInstructions, onCheckedChange = null)
                }
            }
        }
    }

    if (editingInstructions) {
        var draftInstructions by remember(settings.promptImproveInstructions) {
            mutableStateOf(settings.promptImproveInstructions)
        }
        AlertDialog(
            onDismissRequest = { editingInstructions = false },
            title = { Text(stringResource(R.string.settings_anchor_prompt_improve_custom)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draftInstructions,
                        onValueChange = { text ->
                            if (text.length <= AppSettings.MAX_PROMPT_IMPROVE_INSTRUCTIONS) draftInstructions = text
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 240.dp),
                        placeholder = { Text(stringResource(R.string.prompt_improve_custom_hint)) },
                        textStyle = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "${draftInstructions.length} / ${AppSettings.MAX_PROMPT_IMPROVE_INSTRUCTIONS}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(R.string.prompt_improve_custom_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { container.settings.setPromptImproveInstructions(draftInstructions) }
                    editingInstructions = false
                }) { Text(stringResource(R.string.settings_action_save)) }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = { draftInstructions = "" },
                        enabled = draftInstructions.isNotEmpty(),
                    ) { Text(stringResource(R.string.prompt_improve_custom_clear)) }
                    TextButton(onClick = { editingInstructions = false }) {
                        Text(stringResource(R.string.settings_action_cancel))
                    }
                }
            },
        )
    }

    if (picking) ModelPickerSheet(
        providers = providers,
        activeProviderId = pickerProviderId,
        activeModel = if (settings.promptImproveProviderId == null) settings.activeModel else settings.promptImproveModel,
        catalogs = catalogs,
        onDismiss = { picking = false },
        onSelect = { providerId, model ->
            scope.launch { container.settings.setPromptImproveModel(providerId, model) }
            picking = false
        },
        onRefreshCatalog = { providerId ->
            val provider = providers.firstOrNull { it.id == providerId }
            val key = container.providers.apiKey(providerId)
            when {
                provider == null -> uiContext.getString(R.string.ui_unknown_provider)
                else -> {
                    val usable = provider.effectiveApiKey(key)
                    if (usable.isBlank()) uiContext.getString(R.string.ui_no_api_key_for_this_provider)
                    else when (val result = ModelCatalog.listModels(provider, usable)) {
                        is ModelCatalog.Result.Models -> {
                            container.providers.saveCatalog(providerId, result.models)
                            null
                        }
                        is ModelCatalog.Result.Failed -> result.message
                    }
                }
            }
        },
        onAddCustomModel = { providerId, model, reasoning ->
            scope.launch { container.providers.addCustomModel(providerId, model, reasoning) }
        },
        onDeleteCustomModel = { providerId, model ->
            scope.launch { container.providers.removeCustomModel(providerId, model) }
        },
        onEnableProvider = { id -> scope.launch { container.providers.setEnabled(id, true) } },
        onManageProviders = { picking = false; managing = true },
    )

    if (managing) ProviderManagerSheet(
        providers = providers,
        activeProviderId = pickerProviderId,
        apiKeys = container.providers::apiKeys,
        onRename = container.providers::rename,
        onRemoveModel = container.providers::removeModel,
        onDismiss = { managing = false },
        onSetActive = { providerId ->
            scope.launch {
                container.settings.setPromptImproveModel(providerId, null)
                managing = false
                picking = true
            }
        },
        onDelete = { providerId -> scope.launch { container.providers.delete(providerId) } },
        onEnabledChange = { id, enabled -> scope.launch { container.providers.setEnabled(id, enabled) } },
        onMove = { id, direction, visible -> scope.launch { container.providers.move(id, direction, visible) } },
        onSave = { existing, name, type, baseUrl, model, apiKey, headers ->
            scope.launch {
                val provider = if (existing == null) container.providers.add(name, type, baseUrl, model, apiKey, headers)
                else existing.copy(name = name, type = type, baseUrl = baseUrl, model = model, headers = headers).also {
                    container.providers.update(it, apiKey)
                }
                container.settings.setPromptImproveModel(provider.id, null)
                managing = false
                picking = true
            }
        },
    )
}

private fun PromptImproveStyle.label(): Int = when (this) {
    PromptImproveStyle.BALANCED -> R.string.prompt_improve_style_balanced
    PromptImproveStyle.SHORTER -> R.string.prompt_improve_style_shorter
    PromptImproveStyle.STRUCTURED -> R.string.prompt_improve_style_structured
}

private fun PromptImproveStyle.description(): Int = when (this) {
    PromptImproveStyle.BALANCED -> R.string.prompt_improve_style_balanced_desc
    PromptImproveStyle.SHORTER -> R.string.prompt_improve_style_shorter_desc
    PromptImproveStyle.STRUCTURED -> R.string.prompt_improve_style_structured_desc
}

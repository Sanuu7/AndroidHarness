package com.kyrope.ahr.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kyrope.ahr.R
import com.kyrope.ahr.data.CustomThemePalette
import com.kyrope.ahr.data.parseThemeHex
import com.kyrope.ahr.data.themeHex
import com.kyrope.ahr.ui.theme.colorScheme
import java.util.UUID
import com.kyrope.ahr.ui.common.FilledTonalButton
import com.kyrope.ahr.ui.common.IconButton
import com.kyrope.ahr.ui.common.TextButton

@Composable
internal fun CustomPaletteSection(
    palettes: List<CustomThemePalette>, activeId: String?,
    onSave: (CustomThemePalette) -> Unit, onSelect: (String) -> Unit, onRemove: (String) -> Unit,
) {
    var editing by remember { mutableStateOf<CustomThemePalette?>(null) }
    var dialog by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<CustomThemePalette?>(null) }
    val dark = MaterialTheme.colorScheme.surface.luminance() < .5f
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.theme_custom_title), style = MaterialTheme.typography.titleSmall)
        palettes.forEach { palette ->
            val selected = palette.id == activeId
            val scheme = remember(palette, dark) { palette.colorScheme(dark) }
            Surface(shape = RoundedCornerShape(16.dp),
                color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = { onSelect(palette.id) })) {
                Row(Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PaletteSwatch(scheme, Modifier.size(38.dp))
                    Text(palette.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    IconButton(onClick = { editing = palette; dialog = true }) {
                        Icon(Icons.Rounded.Edit, stringResource(R.string.theme_custom_edit))
                    }
                }
            }
        }
        FilledTonalButton(onClick = { editing = null; dialog = true }, enabled = palettes.size < 24) {
            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.theme_custom_add))
        }
        if (palettes.size >= 24) Text(stringResource(R.string.theme_custom_limit), style = MaterialTheme.typography.bodySmall)
    }
    if (dialog) CustomPaletteDialog(editing, onDismiss = { dialog = false },
        onSave = { onSave(it); dialog = false }, onDelete = { deleting = it; dialog = false })
    deleting?.let { palette -> AlertDialog(onDismissRequest = { deleting = null },
        title = { Text(stringResource(R.string.theme_custom_delete)) }, text = { Text(stringResource(R.string.theme_custom_delete_message)) },
        confirmButton = { TextButton(onClick = { onRemove(palette.id); deleting = null }) { Text(stringResource(R.string.theme_custom_delete)) } },
        dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.settings_action_cancel)) } }) }
}

@Composable
internal fun CustomPaletteDialog(existing: CustomThemePalette?, onDismiss: () -> Unit, onSave: (CustomThemePalette) -> Unit, onDelete: (CustomThemePalette) -> Unit = {}) {
    val defaultName = stringResource(R.string.theme_custom_default)
    val initial = MaterialTheme.colorScheme.primary.toArgb().toLong() and 0xFFFFFFFF
    var name by remember { mutableStateOf(existing?.name ?: defaultName) }
    var main by remember { mutableLongStateOf(existing?.primary ?: initial) }
    var accent by remember { mutableStateOf(existing?.secondary) }
    var highlight by remember { mutableStateOf(existing?.tertiary) }
    var role by remember { mutableIntStateOf(0) }
    val dark = MaterialTheme.colorScheme.surface.luminance() < .5f
    val draft = CustomThemePalette(existing?.id ?: "preview", name, main, accent, highlight)
    val scheme = remember(main, accent, highlight, dark) { draft.colorScheme(dark) }
    val active = when (role) { 1 -> accent ?: (scheme.secondary.toArgb().toLong() and 0xFFFFFFFF); 2 -> highlight ?: (scheme.tertiary.toArgb().toLong() and 0xFFFFFFFF); else -> main }
    var hex by remember(role, active) { mutableStateOf(themeHex(active).removePrefix("#")) }
    LaunchedEffect(active) { hex = themeHex(active).removePrefix("#") }
    fun setColor(color: Long) { when (role) { 1 -> accent = color; 2 -> highlight = color; else -> main = color } }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(if (existing == null) R.string.theme_custom_add else R.string.theme_custom_edit)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(name, { name = it.take(40) }, label = { Text(stringResource(R.string.theme_custom_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.theme_custom_hint), style = MaterialTheme.typography.bodySmall)
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(R.string.theme_custom_main, R.string.theme_custom_accent, R.string.theme_custom_highlight).forEachIndexed { index, label ->
                    FilterChip(selected = role == index, onClick = { role = index }, label = { Text(stringResource(label), maxLines = 1) })
                }
            }
            // The colour is picked with the wheel, the sliders and the swatches; the
            // hex code is only shown, never typed.
            key(role) { ColorPickerBody(active, ::setColor) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(10.dp), color = Color(active.toInt()), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    Box(Modifier.size(38.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text(themeHex(active), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { accent = null; highlight = null }) { Text(stringResource(R.string.theme_custom_automatic)) }
            Surface(shape = RoundedCornerShape(16.dp), color = scheme.surfaceContainer, contentColor = scheme.onSurface) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PaletteSwatch(scheme, Modifier.size(40.dp)); Text(stringResource(R.string.theme_custom_preview), style = MaterialTheme.typography.labelLarge)
                }
            }
            if (existing != null) TextButton(onClick = { onDelete(existing) }) { Text(stringResource(R.string.theme_custom_delete), color = MaterialTheme.colorScheme.error) }
        } },
        confirmButton = { TextButton(enabled = name.isNotBlank(),
            onClick = { onSave(draft.copy(id = existing?.id ?: UUID.randomUUID().toString(), name = name.trim())) }) { Text(stringResource(R.string.theme_custom_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_action_cancel)) } })
}

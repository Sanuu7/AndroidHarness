package com.androidharness.app.ui.settings

import android.net.Uri
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.androidharness.app.AppContainer
import com.androidharness.app.R
import com.androidharness.app.data.AppSettings
import com.androidharness.app.data.AutoBackupState
import com.androidharness.app.ui.common.OutlinedButton
import com.androidharness.app.ui.common.TextButton
import com.androidharness.app.ui.theme.HarnessGlassAlertDialog
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Date

@Composable
internal fun AutoBackupSection(container: AppContainer, settings: AppSettings) {
    val context = LocalContext.current
    val backup = container.autoBackup
    val state by backup.state.collectAsStateWithLifecycle()
    val working by backup.working.collectAsStateWithLifecycle()
    var editingTime by rememberSaveable { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        problem = if (!backup.accepts(uri)) context.getString(R.string.auto_backup_private_folder)
            else runCatching { backup.enable(uri) }.exceptionOrNull()?.let { context.getString(R.string.auto_backup_error_folder) }
    }
    fun moment(at: Long): String = DateUtils.formatDateTime(context, at,
        DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL)

    SettingsPanel(Modifier.fillMaxWidth()) {
        SettingsAnchor(R.string.auto_backup_title) {
            Row(Modifier.fillMaxWidth().toggleable(state.enabled, role = Role.Switch) { on ->
                problem = null
                if (on && state.folder == null) pickFolder.launch(null) else backup.setEnabled(on)
            }.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.auto_backup_title), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.auto_backup_desc), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(state.enabled, onCheckedChange = null)
            }
        }
        val folder = state.folder
        if (state.enabled && folder != null) {
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            SettingRow(Icons.Rounded.Folder, stringResource(R.string.auto_backup_folder), folderLabel(folder), onClick = { pickFolder.launch(null) })
            SettingRow(Icons.Rounded.Schedule, stringResource(R.string.auto_backup_time), DateFormat.getTimeFormat(context).format(
                Date.from(LocalDate.now().atTime(LocalTime.of(state.time / 60, state.time % 60)).atZone(ZoneId.systemDefault()).toInstant())),
                onClick = { editingTime = true })
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.auto_backup_keep), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.auto_backup_keep_desc), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                SettingsChoiceGroup(
                    options = AutoBackupState.KEEP_CHOICES.map { it to it.toString() },
                    selected = { it == state.keep },
                    onSelect = backup::setKeep,
                )
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            val due = state.isDue(System.currentTimeMillis())
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(state.lastSuccessAt?.let { stringResource(R.string.auto_backup_last, moment(it)) } ?: stringResource(R.string.auto_backup_never),
                    style = MaterialTheme.typography.bodyMedium)
                state.lastError?.let {
                    Text(backup.errorText(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Text(when {
                    working -> stringResource(R.string.auto_backup_working)
                    due -> stringResource(R.string.auto_backup_waiting)
                    else -> state.nextRunAt?.let { stringResource(R.string.auto_backup_next, moment(it)) }.orEmpty()
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!settings.runInBackground) Text(stringResource(R.string.auto_backup_background_off),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = backup::backUpNow, enabled = !working && !due) { Text(stringResource(R.string.auto_backup_now)) }
            }
        }
        problem?.let {
            Text(it, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error)
        }
    }
    Text(stringResource(R.string.auto_backup_note), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))

    if (editingTime) BackupTimeDialog(state.time, onDone = { editingTime = false; backup.setTime(it) }, onCancel = { editingTime = false })
}

/** "primary:Documents/Chats" reads as "Documents/Chats". */
internal fun folderLabel(tree: String): String {
    val id = Uri.parse(tree).lastPathSegment ?: return tree
    return id.substringAfter(':').ifBlank { id.substringBefore(':') }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BackupTimeDialog(initial: Int, onDone: (Int) -> Unit, onCancel: () -> Unit) {
    val picker = rememberTimePickerState(initial / 60, initial % 60, DateFormat.is24HourFormat(LocalContext.current))
    HarnessGlassAlertDialog(onDismissRequest = onCancel, title = { Text(stringResource(R.string.auto_backup_time)) },
        text = { TimeInput(picker) },
        confirmButton = { TextButton(onClick = { onDone(picker.hour * 60 + picker.minute) }) { Text(stringResource(R.string.settings_action_done)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.settings_action_cancel)) } })
}

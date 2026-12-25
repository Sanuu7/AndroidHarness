package com.androidharness.app.ui.settings

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.androidharness.app.AppContainer
import com.androidharness.app.R
import com.androidharness.app.data.AppSettings
import com.androidharness.app.ui.common.TextButton
import com.androidharness.app.ui.theme.HarnessGlassAlertDialog
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Date
import kotlinx.coroutines.launch

@Composable
internal fun AutomationSettingsSection(container: AppContainer, settings: AppSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    fun time(minutes: Int): String = DateFormat.getTimeFormat(context).format(
        Date.from(LocalDate.now().atTime(LocalTime.of(minutes / 60, minutes % 60)).atZone(ZoneId.systemDefault()).toInstant()))

    SettingsPanel(Modifier.fillMaxWidth()) {
        SettingsAnchor(R.string.automation_missed_title) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.automation_missed_title), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.automation_missed_desc), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                SettingsChoiceGroup(
                    options = listOf(false to stringResource(R.string.automation_missed_run), true to stringResource(R.string.automation_missed_skip)),
                    selected = { it == settings.skipMissedAutomations },
                    onSelect = { scope.launch { container.settings.setSkipMissedAutomations(it) } },
                )
            }
        }
    }
    SettingsPanel(Modifier.fillMaxWidth()) {
        SettingsAnchor(R.string.automation_quiet_title) {
            Row(Modifier.fillMaxWidth().toggleable(settings.automationQuietHours, role = Role.Switch) {
                scope.launch { container.settings.setAutomationQuietHours(it) }
            }.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.automation_quiet_title), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(if (settings.skipMissedAutomations) R.string.automation_quiet_desc_skip else R.string.automation_quiet_desc),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(settings.automationQuietHours, onCheckedChange = null)
            }
        }
        if (settings.automationQuietHours) {
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            SettingRow(Icons.Rounded.Bedtime, stringResource(R.string.automation_quiet_start), time(settings.automationQuietStart), onClick = { editing = "start" })
            SettingRow(Icons.Rounded.WbSunny, stringResource(R.string.automation_quiet_end), time(settings.automationQuietEnd), onClick = { editing = "end" })
        }
    }
    Text(stringResource(R.string.automation_settings_note), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))

    editing?.let { which ->
        val start = which == "start"
        QuietTimeDialog(
            title = stringResource(if (start) R.string.automation_quiet_start else R.string.automation_quiet_end),
            initial = if (start) settings.automationQuietStart else settings.automationQuietEnd,
            other = if (start) settings.automationQuietEnd else settings.automationQuietStart,
            onDone = { minutes ->
                editing = null
                scope.launch {
                    if (start) container.settings.setAutomationQuietTimes(minutes, settings.automationQuietEnd)
                    else container.settings.setAutomationQuietTimes(settings.automationQuietStart, minutes)
                }
            },
            onCancel = { editing = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuietTimeDialog(title: String, initial: Int, other: Int, onDone: (Int) -> Unit, onCancel: () -> Unit) {
    val picker = rememberTimePickerState(initial / 60, initial % 60, DateFormat.is24HourFormat(LocalContext.current))
    val minutes = picker.hour * 60 + picker.minute
    HarnessGlassAlertDialog(onDismissRequest = onCancel, title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TimeInput(picker)
                if (minutes == other) Text(stringResource(R.string.automation_quiet_same), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { TextButton(onClick = { onDone(minutes) }, enabled = minutes != other) { Text(stringResource(R.string.settings_action_done)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.settings_action_cancel)) } })
}

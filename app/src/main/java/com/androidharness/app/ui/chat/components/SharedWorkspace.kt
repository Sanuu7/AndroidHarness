package com.androidharness.app.ui.chat.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidharness.app.R
import com.androidharness.app.ui.common.TextButton
import com.androidharness.app.ui.theme.HarnessGlassAlertDialog

/** One line above the message box while other chats work in the same folder. Tapping opens the first of them. */
@Composable
internal fun SharedWorkspaceNotice(titles: List<String>, onOpen: () -> Unit) {
    if (titles.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpen)
        .heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.Info, null, Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
        Text(if (titles.size == 1) stringResource(R.string.wp_shared_one, titles.first().trim().take(40))
            else stringResource(R.string.wp_shared_many, titles.size),
            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Asks before an undo, edit or retry replaces files that something other than this chat has changed. */
@Composable
internal fun ChangedFilesDialog(files: List<String>, onChoose: (keep: Boolean) -> Unit, onCancel: () -> Unit) {
    HarnessGlassAlertDialog(onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.wp_changed_files_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.wp_changed_files_body))
                files.take(MAX_LISTED).forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface) }
                if (files.size > MAX_LISTED) Text(stringResource(R.string.ui_more_file_s, (files.size - MAX_LISTED).toString()))
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = { onChoose(true) }) { Text(stringResource(R.string.wp_changed_files_keep)) }
                TextButton(onClick = { onChoose(false) }) {
                    Text(stringResource(R.string.wp_changed_files_restore), color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onCancel) { Text(stringResource(R.string.settings_action_cancel)) }
            }
        })
}

private const val MAX_LISTED = 8

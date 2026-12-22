package com.androidharness.app.ui.chat.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidharness.app.R
import com.androidharness.app.ui.common.ExpressiveIconBadge
import com.androidharness.app.ui.common.ExpressiveListRow

/** Everything the user can do with a message they sent, opened by holding it. [canChange] is false while the agent works. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MessageActionsSheet(
    text: String,
    canChange: Boolean,
    onCopy: () -> Unit,
    onEdit: () -> Unit,
    onRetry: () -> Unit,
    onUndoFiles: (() -> Unit)?,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    class Action(val icon: ImageVector, val title: String, val enabled: Boolean = true, val danger: Boolean = false, val run: () -> Unit)
    val actions = listOfNotNull(
        Action(Icons.Outlined.ContentCopy, stringResource(R.string.ui_copy), run = onCopy),
        Action(Icons.Outlined.Edit, stringResource(R.string.settings_action_edit), run = onEdit),
        Action(Icons.Outlined.Refresh, stringResource(R.string.ui_retry), enabled = canChange, run = onRetry),
        onUndoFiles?.let { Action(Icons.AutoMirrored.Outlined.Undo, stringResource(R.string.ui_undo_file_changes_165), run = it) },
        Action(Icons.Outlined.Delete, stringResource(R.string.chat_delete_message), enabled = canChange, danger = true, run = onDelete),
    )
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.ui_your_message), style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 4.dp))
            if (text.isNotBlank()) Text(text.take(200), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 10.dp))
            actions.forEachIndexed { index, action ->
                val danger = action.danger && action.enabled
                ExpressiveListRow(index, actions.size, action.title, dense = true, enabled = action.enabled,
                    modifier = if (action.enabled) Modifier else Modifier.alpha(0.5f),
                    titleColor = if (danger) scheme.error else androidx.compose.ui.graphics.Color.Unspecified,
                    onClick = { onDismiss(); action.run() },
                    leading = { ExpressiveIconBadge(action.icon, size = 36.dp,
                        container = if (danger) scheme.errorContainer else scheme.surfaceContainerHighest,
                        tint = if (danger) scheme.onErrorContainer else scheme.onSurfaceVariant) })
            }
        }
    }
}

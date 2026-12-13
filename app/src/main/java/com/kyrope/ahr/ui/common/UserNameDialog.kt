package com.kyrope.ahr.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kyrope.ahr.R

/**
 * The one-time question: what should the assistant call the user?
 *
 * The name is optional in the sense that the user may choose to stay unnamed,
 * but the question itself is not: the dialog has no dismiss gesture and no
 * outside tap, so the app always learns the answer.
 */
@Composable
fun UserNameDialog(
    currentName: String,
    onSave: (String) -> Unit,
    onSkip: () -> Unit,
) {
    var name by remember { mutableStateOf(currentName) }
    AlertDialog(
        // No dismiss request: the user answers with a name or by choosing none.
        onDismissRequest = {},
        icon = { Icon(Icons.Outlined.Person, null, Modifier.size(24.dp)) },
        title = { Text(stringResource(R.string.user_name_title)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.user_name_message),
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(60) },
                    label = { Text(stringResource(R.string.user_name_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name) }) { Text(stringResource(R.string.user_name_save)) }
        },
        dismissButton = {
            TextButton(onClick = onSkip) { Text(stringResource(R.string.user_name_skip)) }
        },
    )
}

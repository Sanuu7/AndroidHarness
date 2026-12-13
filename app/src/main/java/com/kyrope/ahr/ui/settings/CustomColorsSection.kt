package com.kyrope.ahr.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kyrope.ahr.R
import com.kyrope.ahr.data.CustomColorSettings
import com.kyrope.ahr.data.parseThemeHex
import com.kyrope.ahr.data.themeHex
import java.util.Locale

/** Exact color overrides for the selected light, dark, or AMOLED theme. */
@Composable
internal fun CustomColorsSection(
    settings: CustomColorSettings,
    onChange: (CustomColorSettings) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.settings_custom_colors_title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = settings.enabled,
                onCheckedChange = { enabled ->
                    if (!enabled) {
                        onChange(settings.copy(enabled = false))
                    } else {
                        onChange(
                            settings.copy(
                                enabled = true,
                                accent = settings.accent ?: scheme.primary.toStoredColor(),
                                background = settings.background ?: scheme.background.toStoredColor(),
                                surface = settings.surface ?: scheme.surface.toStoredColor(),
                                text = settings.text ?: scheme.onSurface.toStoredColor(),
                            )
                        )
                    }
                },
            )
        }
        Text(
            stringResource(R.string.settings_custom_colors_description),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (settings.enabled) {
            CustomColorField(
                label = R.string.settings_custom_colors_accent,
                value = settings.accent,
                onChange = { onChange(settings.copy(accent = it)) },
            )
            CustomColorField(
                label = R.string.settings_custom_colors_background,
                value = settings.background,
                onChange = { color ->
                    val surface = if (settings.surface == settings.background) color else settings.surface
                    onChange(settings.copy(background = color, surface = surface))
                },
            )
            CustomColorField(
                label = R.string.settings_custom_colors_surface,
                value = settings.surface,
                onChange = { onChange(settings.copy(surface = it)) },
            )
            CustomColorField(
                label = R.string.settings_custom_colors_text,
                value = settings.text,
                onChange = { onChange(settings.copy(text = it)) },
            )
            TextButton(
                onClick = { onChange(CustomColorSettings()) },
                modifier = Modifier.align(Alignment.End),
            ) {
                Text(stringResource(R.string.settings_custom_colors_reset))
            }
        }
    }
}

@Composable
private fun CustomColorField(label: Int, value: Long?, onChange: (Long) -> Unit) {
    var text: String by remember(value) {
        mutableStateOf<String>(value?.let { themeHex(it).removePrefix("#") } ?: "")
    }
    val parsed = parseThemeHex(text)
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            val next = raw.uppercase(Locale.ROOT)
                .filter { it in "0123456789ABCDEF" }
                .take(6)
            text = next
            if (next.length == 6) parseThemeHex(next)?.let(onChange)
        },
        label = { Text(stringResource(label)) },
        prefix = { Text("#") },
        leadingIcon = {
            Box(
                Modifier
                    .size(28.dp)
                    .background(parsed?.let { Color(it) } ?: Color.Transparent, CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
            )
        },
        isError = text.length != 6,
        supportingText = if (text.length != 6) {
            { Text(stringResource(R.string.settings_custom_colors_hex_hint)) }
        } else null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun Color.toStoredColor(): Long = toArgb().toLong() and 0xFFFFFFFFL

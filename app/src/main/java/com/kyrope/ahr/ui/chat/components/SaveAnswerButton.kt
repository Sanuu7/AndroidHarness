package com.kyrope.ahr.ui.chat.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.kyrope.ahr.R
import com.kyrope.ahr.ui.theme.expressiveEffectsSpec
import com.kyrope.ahr.ui.common.IconToggleButton

/**
 * Bookmark control in an answer's action row. Saving fades the tint to the tertiary accent;
 * un-saving settles back quietly.
 *
 * Only a tap animates. The saved set loads a moment after the chat opens, and answers that were
 * already saved must appear in their final state.
 */
@Composable
internal fun SaveAnswerIconButton(saved: Boolean, onToggle: () -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scheme = MaterialTheme.colorScheme
    val fillSpec = expressiveEffectsSpec<Float>()
    var tapped by remember { mutableStateOf(false) }
    val fill = remember { Animatable(if (saved) 1f else 0f) }
    LaunchedEffect(saved) {
        val animate = tapped
        tapped = false
        val target = if (saved) 1f else 0f
        if (!animate) fill.snapTo(target) else fill.animateTo(target, fillSpec)
    }
    IconToggleButton(
        checked = saved,
        onCheckedChange = {
            tapped = true
            haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
            onToggle()
        },
    ) {
        Icon(
            if (saved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
            contentDescription = context.getString(R.string.chat_save_answer),
            tint = lerp(scheme.onSurfaceVariant, scheme.tertiary, fill.value),
            modifier = Modifier.size(19.dp),
        )
    }
}

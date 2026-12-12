@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package com.kyrope.ahr.ui.chat.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyrope.ahr.ui.theme.HarnessMono
import com.kyrope.ahr.ui.theme.LocalStatusColors
import com.kyrope.ahr.ui.theme.HarnessRoundedShape

/**
 * Shared visual language for the coding feed: every tool row, receipt, question
 * and approval is built from these pieces so the whole transcript reads as one
 * designed system instead of a stack of unrelated boxes.
 *
 * - Cards are tonal, compact and stable; expansion changes tone without a
 *   playful shape deformation.
 * - State lives in one quiet rounded badge, with a small outcome pip for
 *   success or failure.
 */
internal enum class WorkState { Idle, Running, Waiting, Done, Failed }

/** Calm spatial motion shared by coding cards; no overshoot or playful morphing. */
internal fun <T> bouncySpec() = spring<T>(dampingRatio = 1f, stiffness = 700f)

private fun <T> settleSpec() = spring<T>(dampingRatio = 1f, stiffness = 700f)

/** An endless animation while [active]; a still value otherwise, so idle screens stop drawing. */
@Composable
private fun rememberLoop(active: Boolean, from: Float, to: Float, periodMs: Int, reverse: Boolean): androidx.compose.runtime.State<Float> =
    if (active) {
        rememberInfiniteTransition(label = "loop").animateFloat(
            from, to,
            infiniteRepeatable(tween(periodMs, easing = LinearEasing), if (reverse) RepeatMode.Reverse else RepeatMode.Restart),
            label = "loop value",
        )
    } else {
        remember(from) { androidx.compose.runtime.mutableFloatStateOf(if (reverse) to else from) }
    }

@Composable
internal fun workContainer(state: WorkState): Color {
    val scheme = MaterialTheme.colorScheme
    return when (state) {
        WorkState.Running -> scheme.primaryContainer
        WorkState.Waiting -> scheme.tertiaryContainer
        WorkState.Done -> scheme.secondaryContainer
        WorkState.Failed -> scheme.errorContainer
        WorkState.Idle -> scheme.surfaceContainerHighest
    }
}

@Composable
internal fun onWorkContainer(state: WorkState): Color {
    val scheme = MaterialTheme.colorScheme
    return when (state) {
        WorkState.Running -> scheme.onPrimaryContainer
        WorkState.Waiting -> scheme.onTertiaryContainer
        WorkState.Done -> scheme.onSecondaryContainer
        WorkState.Failed -> scheme.onErrorContainer
        WorkState.Idle -> scheme.onSurfaceVariant
    }
}

@Composable
internal fun MorphingStatusBadge(
    state: WorkState,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    showOutcome: Boolean = true,
) = MorphingStatusBadge(state, rememberVectorPainter(icon), modifier, size, showOutcome)

/**
 * Icon on one quiet rounded status badge. A small pip at the corner confirms
 * success or failure without stealing the icon's spot.
 */
@Composable
internal fun MorphingStatusBadge(
    state: WorkState,
    painter: Painter,
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    showOutcome: Boolean = true,
) {
    val container by animateColorAsState(workContainer(state), settleSpec(), label = "badge container")
    val content by animateColorAsState(onWorkContainer(state), settleSpec(), label = "badge content")
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .matchParentSize()
                .background(container, RoundedCornerShape(10.dp)),
        )
        Icon(painter, contentDescription = null, tint = content, modifier = Modifier.size(size * 0.45f))
        if (showOutcome && (state == WorkState.Done || state == WorkState.Failed)) {
            val pip = remember(state) { Animatable(0f) }
            LaunchedEffect(state) { pip.animateTo(1f, bouncySpec()) }
            val pipColor = if (state == WorkState.Done) LocalStatusColors.current.success else MaterialTheme.colorScheme.error
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .size(size * 0.38f)
                    .graphicsLayer { scaleX = pip.value; scaleY = pip.value }
                    .background(MaterialTheme.colorScheme.surfaceContainerLow, HarnessRoundedShape)
                    .padding(2.dp)
                    .background(pipColor, HarnessRoundedShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (state == WorkState.Done) Icons.Filled.Check else Icons.Filled.Close,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.size(size * 0.22f),
                )
            }
        }
    }
}

/** Tonal card for the coding feed with one stable rounded silhouette. */
@Composable
internal fun CodeCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    expanded: Boolean = false,
    accent: WorkState? = null,
    collapsedRadius: Dp = 16.dp,
    expandedRadius: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val color by animateColorAsState(
        when {
            accent == WorkState.Failed -> scheme.errorContainer.copy(alpha = 0.32f)
            accent == WorkState.Waiting -> scheme.surfaceContainerHigh
            expanded -> scheme.surfaceContainer
            else -> scheme.surfaceContainerLow
        },
        settleSpec(), label = "code card color",
    )
    val shape = RoundedCornerShape(if (expanded) expandedRadius else collapsedRadius)
    val layered = modifier.fillMaxWidth()
    if (onClick != null) {
        Surface(onClick = onClick, shape = shape, color = color, interactionSource = interaction, modifier = layered) {
            Column(content = content)
        }
    } else {
        Surface(shape = shape, color = color, modifier = layered) { Column(content = content) }
    }
}

/** Chevron button face that turns half a turn when expanded. */
@Composable
internal fun ExpandChevron(expanded: Boolean, contentDescription: String?, modifier: Modifier = Modifier) {
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, bouncySpec(), label = "chevron")
    val tone by animateColorAsState(
        if (expanded) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
        settleSpec(), label = "chevron tone",
    )
    Box(
        modifier.size(28.dp).background(tone, HarnessRoundedShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.KeyboardArrowDown, contentDescription,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = rotation },
        )
    }
}

/** Small tonal pill for counts and states. */
@Composable
internal fun StatusPill(text: String, state: WorkState, modifier: Modifier = Modifier) {
    val container by animateColorAsState(workContainer(state), settleSpec(), label = "pill container")
    val content by animateColorAsState(onWorkContainer(state), settleSpec(), label = "pill content")
    Box(modifier.background(container, HarnessRoundedShape).padding(horizontal = 9.dp, vertical = 3.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, color = content, maxLines = 1)
    }
}

/**
 * One rounded segment per step, colored by outcome. Running segments glow.
 * Long histories collapse into proportional runs so the strip never overflows.
 */
@Composable
internal fun OutcomeStrip(outcomes: List<WorkState>, modifier: Modifier = Modifier) {
    if (outcomes.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    val success = LocalStatusColors.current.success
    val runs = remember(outcomes) {
        if (outcomes.size <= 28) outcomes.map { it to 1 }
        else buildList {
            outcomes.forEach { state ->
                val last = lastOrNull()
                if (last != null && last.first == state) set(size - 1, state to last.second + 1) else add(state to 1)
            }
        }
    }
    val glowState = rememberLoop(outcomes.any { it == WorkState.Running }, 0.45f, 1f, 700, reverse = true)
    val glow by glowState
    Row(modifier.fillMaxWidth().height(6.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        runs.forEach { (state, weight) ->
            val color = when (state) {
                WorkState.Done -> success.copy(alpha = 0.75f)
                WorkState.Failed -> scheme.error
                WorkState.Running -> scheme.primary
                WorkState.Waiting -> scheme.tertiary
                WorkState.Idle -> scheme.surfaceContainerHighest
            }
            Box(
                Modifier
                    .weight(weight.toFloat())
                    .height(6.dp)
                    .graphicsLayer { alpha = if (state == WorkState.Running) glow else 1f }
                    .clip(HarnessRoundedShape)
                    .background(color),
            )
        }
    }
}

/**
 * Terminal-style panel for arguments and output. A slim caption row names what
 * it holds; [prompt] prefixes the first line (for shell commands, "$").
 */
@Composable
internal fun CodePanel(
    text: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    prompt: String? = null,
    maxHeight: Dp = 260.dp,
    tone: WorkState? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = if (tone == WorkState.Failed) scheme.errorContainer.copy(alpha = 0.45f) else scheme.surfaceContainerLowest,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            if (label != null) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
                    Box(
                        Modifier.size(6.dp).background(
                            if (tone == WorkState.Failed) scheme.error else scheme.primary, HarnessRoundedShape,
                        ),
                    )
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = HarnessMono,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
            Text(
                if (prompt != null) "$prompt $text" else text,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = HarnessMono,
                color = if (tone == WorkState.Failed) scheme.onErrorContainer else scheme.onSurface,
                modifier = Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState()),
            )
        }
    }
}

/** Row scaffold shared by every collapsible coding card header. */
@Composable
internal fun CodeCardHeader(
    badge: @Composable () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleMono: Boolean = false,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxWidth().padding(start = 10.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
    ) {
        badge()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = if (subtitleMono) HarnessMono else null,
                    color = subtitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing()
    }
}

package com.androidharness.app.ui.chat.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.androidharness.app.R
import com.androidharness.app.ui.chat.PromptImprovementUi
import com.androidharness.app.ui.common.TextButton

/**
 * Review sheet for a rewritten draft. The composer keeps the typed text until
 * "Use improved" runs, so a rewrite that changes the intent is one tap to drop.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PromptImprovementSheet(
    preview: PromptImprovementUi,
    onAccept: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        modifier = Modifier.testTag("prompt-improve-sheet"),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TwinklingSparkle(twinkling = preview.busy)
                Text(
                    stringResource(R.string.prompt_improve_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).padding(start = 10.dp),
                )
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("prompt-improve-close")) {
                    Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.prompt_improve_reject))
                }
            }
            Text(
                stringResource(R.string.prompt_improve_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // The draft sits where the rewrite will land, with a light running around it,
            // then the rewrite fades and settles into the same spot.
            val stage = when {
                preview.busy -> ImproveStage.WORKING
                preview.error != null -> ImproveStage.FAILED
                else -> ImproveStage.DONE
            }
            AnimatedContent(
                targetState = stage,
                transitionSpec = {
                    (fadeIn(tween(240, delayMillis = 60)) +
                        scaleIn(spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.96f))
                        .togetherWith(fadeOut(tween(120)))
                        .using(SizeTransform(clip = false))
                },
                label = "improveStage",
            ) { shown -> when (shown) {
                ImproveStage.WORKING -> ImprovingDraft(preview.original)

                ImproveStage.FAILED -> Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(preview.error.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = onRetry) { Text(stringResource(R.string.prompt_improve_retry)) }
                    }
                }

                ImproveStage.DONE -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        stringResource(R.string.prompt_improve_result),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            preview.improved,
                            style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Default),
                            modifier = Modifier
                                .heightIn(max = 260.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(14.dp)
                                .testTag("prompt-improve-result"),
                        )
                    }
                }
            } }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onDismiss, modifier = Modifier.testTag("prompt-improve-reject")) {
                    Text(stringResource(R.string.prompt_improve_reject), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Button(
                    onClick = onAccept,
                    enabled = preview.ready,
                    modifier = Modifier.testTag("prompt-improve-accept"),
                ) {
                    Text(stringResource(R.string.prompt_improve_accept), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private enum class ImproveStage { WORKING, FAILED, DONE }

/** The draft being rewritten, dimmed, with the chat's travelling light around it. */
@Composable
private fun ImprovingDraft(original: String) {
    val scheme = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    val transition = rememberInfiniteTransition(label = "improving")
    val phase by transition.animateFloat(0f, 1f,
        infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "improvingLight")
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.testTag("prompt-improve-busy")) {
        ChatShimmerText(stringResource(R.string.prompt_improve_busy), running = true)
        Surface(
            color = scheme.surfaceContainerHigh,
            shape = shape,
            modifier = Modifier.fillMaxWidth().shimmerOutline(
                shape = shape,
                base = scheme.outlineVariant.copy(alpha = .35f),
                glow = scheme.primary,
                width = 2.dp,
                intensity = { 1f },
                phase = { phase },
            ),
        ) {
            Text(
                original.trim(),
                style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Default),
                color = scheme.onSurfaceVariant.copy(alpha = .7f),
                maxLines = 10,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(14.dp),
            )
        }
    }
}

/** The sheet's sparkle; it gently twinkles while the rewrite is on its way. */
@Composable
private fun TwinklingSparkle(twinkling: Boolean) {
    val tint = MaterialTheme.colorScheme.primary
    val pulse = if (twinkling) {
        val transition = rememberInfiniteTransition(label = "sparkle")
        transition.animateFloat(0f, 1f,
            infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "sparklePulse").value
    } else 1f
    Icon(
        Icons.Outlined.AutoAwesome, contentDescription = null, tint = tint,
        modifier = Modifier.size(20.dp).graphicsLayer {
            if (twinkling) {
                scaleX = .85f + .25f * pulse
                scaleY = .85f + .25f * pulse
                rotationZ = -15f + 30f * pulse
                alpha = .65f + .35f * pulse
            }
        },
    )
}

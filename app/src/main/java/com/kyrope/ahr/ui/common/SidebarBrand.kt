package com.kyrope.ahr.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyrope.ahr.R
import kotlin.math.PI

/** The sidebar brand mark: the supplied psychology SVG, with no tile behind it. */
@Composable
fun SidebarBrandLogo(opened: Boolean, size: Dp, modifier: Modifier = Modifier, description: String? = null, replay: Int = 0) {
    val clock = rememberBrandClock(opened, replay)
    Image(
        painter = painterResource(R.drawable.ic_psychology_logo),
        contentDescription = description,
        colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurface),
        modifier = modifier
            .size(size)
            .graphicsLayer {
                val t = phase(clock.value, 0f, 0.5f)
                val e = easeOut(t)
                scaleX = 0.25f + 0.75f * e
                scaleY = scaleX
                alpha = (t * 3f).coerceAtMost(1f)
            },
    )
}

/** The product name, rising in letter by letter whenever [opened] turns true. */
@Composable
fun SidebarBrandName(text: String, opened: Boolean, style: TextStyle, modifier: Modifier = Modifier, replay: Int = 0) {
    val clock = rememberBrandClock(opened, replay)
    val measurer = rememberTextMeasurer()
    val scheme = MaterialTheme.colorScheme
    val ink = scheme.onSurface
    val accent = scheme.primary
    val resolved = style.copy(fontWeight = FontWeight.SemiBold, color = ink)
    val density = LocalDensity.current
    val height = with(density) { measurer.measure(text, resolved, maxLines = 1).size.height.toDp() }
    Box(modifier.fillMaxWidth().height(height).semantics { contentDescription = text }
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            val layout = measurer.measure(text, resolved, overflow = TextOverflow.Ellipsis, maxLines = 1,
                constraints = Constraints(maxWidth = this.size.width.toInt().coerceAtLeast(0)))
            val t = clock.value
            if (t >= 1f) { drawText(layout); return@drawWithContent }
            val n = text.length.coerceAtLeast(1)
            val rise = 14.dp.toPx()
            for (i in text.indices) {
                if (i >= layout.layoutInput.text.length) break
                val box = layout.getBoundingBox(i)
                if (box.width <= 0f) continue
                // Letters start one after another across the first 60% of the clock.
                val start = 0.18f + 0.42f * i / n
                val local = phase(t, start, start + 0.32f)
                if (local <= 0f) continue
                val e = easeOut(local)
                val color = lerp(accent, ink, phase(t, start + 0.2f, start + 0.55f))
                clipRect(box.left - 1f, -rise, box.right + 1f, this.size.height + rise) {
                    translate(0f, rise * (1f - e)) {
                        scale(0.6f + 0.4f * e, box.center) {
                            drawText(layout, color = color, alpha = local.coerceIn(0f, 1f))
                        }
                    }
                }
            }
            // A soft shine passes over the finished word.
            val shine = phase(t, 0.7f, 1f)
            if (shine > 0f) {
                val w = this.size.width.coerceAtLeast(1f)
                val x = -w * 0.4f + w * 1.4f * easeInOut(shine)
                drawRect(Brush.horizontalGradient(listOf(Color.Transparent, accent.copy(alpha = 0.6f), Color.Transparent),
                    startX = x, endX = x + w * 0.4f), blendMode = BlendMode.SrcAtop)
            }
        }) {}
}

private const val BRAND_INTRO_MS = 1300

/** A 0..1 intro clock that restarts from zero each time [opened] turns true or [replay] changes. */
@Composable
private fun rememberBrandClock(opened: Boolean, replay: Int): Animatable<Float, *> {
    val context = LocalContext.current
    val motion = remember {
        runCatching { android.provider.Settings.Global.getFloat(context.contentResolver,
            android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f }.getOrDefault(true)
    }
    val clock = remember { Animatable(if (opened && motion) 0f else 1f) }
    LaunchedEffect(opened, replay, motion) {
        if (!motion) { clock.snapTo(1f); return@LaunchedEffect }
        // Closing leaves the mark as it is, so it never blinks out while the drawer slides away.
        if (opened) {
            clock.snapTo(0f)
            clock.animateTo(1f, tween(BRAND_INTRO_MS, easing = LinearEasing))
        }
    }
    return clock
}

private fun phase(t: Float, start: Float, end: Float) = ((t - start) / (end - start)).coerceIn(0f, 1f)
private fun easeOut(t: Float) = 1f - (1f - t) * (1f - t) * (1f - t)
private fun easeInOut(t: Float) = (0.5f - 0.5f * kotlin.math.cos(PI.toFloat() * t))

package com.kyrope.ahr.ui.common

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import com.kyrope.ahr.R

/**
 * The app's psychology-head mark for the empty conversation screen.
 * The SVG's visible artwork occupies 75% of its 40-unit viewport, so the requested
 * fraction is corrected before sizing the image.
 */
@Composable
fun HarnessWordmark(
    modifier: Modifier = Modifier,
    /** Fraction of the available width the visible artwork spans. */
    fillFraction: Float = 0.88f,
    animate: Boolean = true,
) {
    val alpha = if (animate) {
        val transition = rememberInfiniteTransition(label = "wordmarkFade")
        transition.animateFloat(
            initialValue = 0.72f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1800), RepeatMode.Reverse),
            label = "wordmarkFadeAlpha",
        ).value
    } else {
        remember { mutableFloatStateOf(1f) }.value
    }

    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val imageWidth = maxWidth * (fillFraction / 0.75f)
        Image(
            painter = painterResource(R.drawable.ic_psychology_logo),
            contentDescription = null,
            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurface),
            modifier = Modifier
                .size(imageWidth)
                .graphicsLayer { this.alpha = alpha },
        )
    }
}

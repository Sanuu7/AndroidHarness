package com.kyrope.ahr.ui.common

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import com.kyrope.ahr.R

/**
 * The app's mark for the empty conversation screen: the psychology head with a
 * cog turning slowly inside it.
 *
 * The cog is the idea of the app in one glance, and the slow turn says the
 * assistant is awake without asking for attention.
 */
@Composable
fun CogHeadMark(
    modifier: Modifier = Modifier,
    /** Fraction of the available width the visible artwork spans. */
    fillFraction: Float = 0.62f,
    animate: Boolean = true,
) {
    val tint = MaterialTheme.colorScheme.onSurface
    val transition = rememberInfiniteTransition(label = "cogSpin")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(9_000, easing = LinearEasing), RepeatMode.Restart),
        label = "cogSpinAngle",
    )

    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // The head's artwork fills 75% of its 40-unit viewport; the cog opening
        // sits at the centre of that artwork.
        val artwork = maxWidth * (fillFraction / 0.75f)
        val head = painterResource(R.drawable.ic_psychology_cog_head)
        Box(Modifier.size(artwork), contentAlignment = Alignment.Center) {
            Image(
                painter = head,
                contentDescription = null,
                colorFilter = ColorFilter.tint(tint),
                modifier = Modifier.size(artwork),
            )
            // The cog fills the opening and turns slowly.
            Icon(
                Icons.Outlined.Settings,
                contentDescription = null,
                tint = tint,
                modifier = Modifier
                    .size(artwork * 0.32f)
                    .graphicsLayer { rotationZ = if (animate) angle else 0f },
            )
        }
    }
}

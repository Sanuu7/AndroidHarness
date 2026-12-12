package com.kyrope.ahr.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Conduit's restrained radius scale. */
val HarnessShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

/** Conduit's component radii, kept in one place so every surface agrees. */
val HarnessCardCorner: Dp = 16.dp
val HarnessInputCorner: Dp = 12.dp
val HarnessModalCorner: Dp = 20.dp
val HarnessBottomSheetCorner: Dp = 24.dp
val HarnessChatBubbleCorner: Dp = 20.dp

/** Bottom sheets use Conduit's rounded top edge while the bottom stays flush. */
val HarnessBottomSheetShape: Shape = RoundedCornerShape(
    topStart = HarnessBottomSheetCorner,
    topEnd = HarnessBottomSheetCorner,
)

/** The standard radius for compact controls and chips. */
val HarnessCorner: Dp = HarnessInputCorner
val HarnessRoundedShape: Shape = RoundedCornerShape(HarnessCorner)

/** Compact rows use a slightly tighter radius than standalone surfaces. */
val HarnessControlCorner: Dp = 8.dp
val HarnessControlShape: Shape = RoundedCornerShape(HarnessControlCorner)

/** A true circle remains available for badges and status pips. */
fun harnessCircle(size: Dp): Shape = RoundedCornerShape(size / 2)

package com.kyrope.ahr.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.composed
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyrope.ahr.ui.theme.HarnessGlassSurface
import com.kyrope.ahr.ui.theme.HarnessGlassSwitch
import com.kyrope.ahr.ui.theme.LocalStatusColors
import com.kyrope.ahr.ui.theme.HarnessRoundedShape

/*
 * Shared settings vocabulary.
 *
 * Pages use calm motion, compact grouped surfaces, hairline separators and
 * restrained tonal badges so they follow the same monochrome visual language
 * as the rest of the app.
 */

/** Conduit group surfaces use one restrained radius and hairline separators. */
internal val SettingsOuterCorner = 16.dp
internal val SettingsInnerCorner = 0.dp
internal val SettingsSegmentGap = 0.dp

/** Stock cards, dialogs, sheets, menus and fields follow the same compact radius. */
private val SettingsShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsExpressiveTheme(content: @Composable () -> Unit) {
    MaterialTheme(motionScheme = MotionScheme.standard(), shapes = SettingsShapes, content = content)
}

/** Conduit's grouped surfaces use a quiet hairline against the page. */
@Composable
internal fun settingsPanelBorder(): androidx.compose.foundation.BorderStroke =
    androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)

/** Shape of row [index] of [count] in a segmented group: big corners outside, small ones between rows. */
internal fun settingsSegmentShape(index: Int, count: Int): Shape {
    val top = if (index == 0) SettingsOuterCorner else SettingsInnerCorner
    val bottom = if (index == count - 1) SettingsOuterCorner else SettingsInnerCorner
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** One row of a segmented group with a stable, quiet silhouette. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsSegment(
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    selected: Boolean = false,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    contentColor: Color = Color.Unspecified,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable () -> Unit,
) {
    val interaction = interactionSource ?: remember { MutableInteractionSource() }
    val shape = settingsSegmentShape(index, count)
    val fill by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.secondaryContainer else color,
        MaterialTheme.motionScheme.defaultEffectsSpec(), label = "segmentFill",
    )
    val onTarget = when {
        selected -> MaterialTheme.colorScheme.onSecondaryContainer
        contentColor != Color.Unspecified -> contentColor
        else -> MaterialTheme.colorScheme.onSurface
    }
    val onFill by animateColorAsState(onTarget, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "segmentContent")
    val border = settingsPanelBorder()
    if (onClick != null) HarnessGlassSurface(
        onClick = onClick, modifier = modifier.fillMaxWidth(), shape = shape, color = fill, contentColor = onFill,
        border = border, interactionSource = interaction, content = content,
    ) else HarnessGlassSurface(
        modifier = modifier.fillMaxWidth(), shape = shape, color = fill, contentColor = onFill, border = border, content = content,
    )
}

internal class SettingsGroupScope {
    internal class Item(
        val onClick: (() -> Unit)?, val selected: Boolean, val modifier: Modifier,
        val color: Color, val contentColor: Color, val content: @Composable () -> Unit,
        val pressedContent: (@Composable (pressed: Boolean) -> Unit)? = null,
    )
    internal val items = mutableListOf<Item>()

    /**
     * [color] and [contentColor] tint a row that should stand out from its neighbours,
     * such as a call to action; leave them off for the ordinary tonal row.
     */
    fun item(
        onClick: (() -> Unit)? = null,
        selected: Boolean = false,
        modifier: Modifier = Modifier,
        color: Color = Color.Unspecified,
        contentColor: Color = Color.Unspecified,
        content: @Composable () -> Unit,
    ) {
        items += Item(onClick, selected, modifier, color, contentColor, content)
    }

    /** A row whose content follows the finger, for shapes that react while the row is held. */
    fun pressItem(onClick: () -> Unit, selected: Boolean = false, content: @Composable (pressed: Boolean) -> Unit) {
        items += Item(onClick, selected, Modifier, Color.Unspecified, Color.Unspecified, {}, content)
    }
}

/** One Conduit-style grouped surface with quiet inset separators between its rows. */
@Composable
internal fun SettingsGroup(modifier: Modifier = Modifier, content: SettingsGroupScope.() -> Unit) {
    val items = SettingsGroupScope().apply(content).items
    val scheme = MaterialTheme.colorScheme
    HarnessGlassSurface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(SettingsOuterCorner),
        color = scheme.surfaceContainer,
        contentColor = scheme.onSurface,
        border = settingsPanelBorder(),
    ) {
        Column(Modifier.fillMaxWidth()) {
            items.forEachIndexed { index, item ->
                if (index > 0) HorizontalDivider(
                    color = scheme.outlineVariant.copy(alpha = .75f),
                    modifier = Modifier.padding(start = 16.dp),
                )
                val interaction = remember { MutableInteractionSource() }
                val pressedContent = item.pressedContent
                val fill = when {
                    item.color != Color.Unspecified -> item.color
                    item.selected -> scheme.surfaceContainerHigh
                    else -> Color.Transparent
                }
                val onFill = when {
                    item.selected && item.contentColor == Color.Unspecified -> scheme.onSurface
                    item.contentColor != Color.Unspecified -> item.contentColor
                    else -> scheme.onSurface
                }
                val rowContent: @Composable () -> Unit = if (pressedContent == null) item.content else ({
                    val pressed by interaction.collectIsPressedAsState()
                    pressedContent(pressed)
                })
                if (item.onClick != null) {
                    HarnessGlassSurface(
                        onClick = item.onClick,
                        modifier = item.modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(0.dp),
                        color = fill,
                        contentColor = onFill,
                        interactionSource = interaction,
                        content = rowContent,
                    )
                } else {
                    Box(item.modifier.fillMaxWidth().background(fill), contentAlignment = Alignment.CenterStart) {
                        rowContent()
                    }
                }
            }
        }
    }
}

/** Separates two rows inside a grouped settings surface. */
@Composable
internal fun SettingsGap(modifier: Modifier = Modifier) {
    HorizontalDivider(modifier, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}

internal enum class SettingsTone { PRIMARY, SECONDARY, TERTIARY, NEUTRAL }

/** Tonal container behind a leading icon. */
@Composable
internal fun SettingsIconBadge(
    tone: SettingsTone = SettingsTone.PRIMARY,
    size: Dp = 40.dp,
    shape: Shape = HarnessRoundedShape,
    modifier: Modifier = Modifier,
    content: @Composable (tint: Color) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val (fill, tint) = when (tone) {
        SettingsTone.PRIMARY -> scheme.primaryContainer to scheme.onPrimaryContainer
        SettingsTone.SECONDARY -> scheme.secondaryContainer to scheme.onSecondaryContainer
        SettingsTone.TERTIARY -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        SettingsTone.NEUTRAL -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
    }
    Box(modifier.size(size).background(fill, shape), contentAlignment = Alignment.Center) { content(tint) }
}

@Composable
internal fun SettingsIconBadge(
    icon: ImageVector,
    tone: SettingsTone = SettingsTone.PRIMARY,
    size: Dp = 40.dp,
    shape: Shape = HarnessRoundedShape,
    modifier: Modifier = Modifier,
) = SettingsIconBadge(tone, size, shape, modifier) { tint -> Icon(icon, null, Modifier.size(size * 0.5f), tint = tint) }

/** Icon badge, title, supporting line and a trailing slot: the standard content of a segment. */
@Composable
internal fun SettingsItemRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing()
    }
}

/** Short state next to a title, as a tonal pill. */
@Composable
internal fun SettingsStatusPill(text: String, ok: Boolean, modifier: Modifier = Modifier) {
    val success = LocalStatusColors.current.success
    val scheme = MaterialTheme.colorScheme
    Box(modifier.background(if (ok) success.copy(alpha = 0.16f) else scheme.surfaceContainerHighest, HarnessRoundedShape)) {
        Text(
            text, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), maxLines = 1,
            style = MaterialTheme.typography.labelMediumEmphasized, color = if (ok) success else scheme.onSurfaceVariant,
        )
    }
}

/**
 * A short single choice as a connected toggle group: the chosen option turns
 * into a filled pill and the neighbours keep the tight inner corners.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun <T> SettingsChoiceGroup(
    options: List<Pair<T, String>>,
    selected: (T) -> Boolean,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { index, (value, label) ->
            val checked = selected(value)
            ToggleButton(
                checked = checked,
                onCheckedChange = { if (!checked) onSelect(value) },
                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                enabled = enabled,
                shapes = when {
                    options.size == 1 -> ToggleButtonDefaults.shapesFor(ToggleButtonDefaults.MinHeight)
                    index == 0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    index == options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                colors = ToggleButtonDefaults.toggleButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
            ) {
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The settings switch: a theme-aware switch with a check mark in the thumb while it is on. */
@Composable
internal fun Switch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    thumbContent: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    colors: SwitchColors = SwitchDefaults.colors(),
    interactionSource: MutableInteractionSource? = null,
) = HarnessGlassSwitch(
    checked, onCheckedChange, modifier,
    thumbContent ?: if (checked) ({ Icon(Icons.Rounded.Check, null, Modifier.size(SwitchDefaults.IconSize)) }) else null,
    enabled, colors, interactionSource,
)

/** Hero badges use the same quiet rounded silhouette throughout the remaster. */
@Composable
internal fun settingsHeroShape(@Suppress("UNUSED_PARAMETER") seed: Int): Shape = RoundedCornerShape(SettingsOuterCorner)

/** Settings pages share the hero silhouette; the seed remains for stable call sites. */
@Composable
internal fun settingsPageShape(@Suppress("UNUSED_PARAMETER") seed: Int): Shape = RoundedCornerShape(SettingsOuterCorner)

/** Hero badge of a page, using the shared quiet settings silhouette. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsHeroBadge(
    seed: Int,
    modifier: Modifier = Modifier,
    size: Dp = 64.dp,
    settingsScreen: Boolean = false,
    content: @Composable (tint: Color) -> Unit,
) {
    val shape = if (settingsScreen) settingsPageShape(seed) else settingsHeroShape(seed)
    Box(
        modifier.size(size).background(MaterialTheme.colorScheme.primaryContainer, shape),
        contentAlignment = Alignment.Center,
    ) {
        content(MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

/** A tonal badge with a stable rounded silhouette. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsMorphBadge(
    @Suppress("UNUSED_PARAMETER") seed: Int,
    @Suppress("UNUSED_PARAMETER") pressed: Boolean,
    modifier: Modifier = Modifier,
    tone: SettingsTone = SettingsTone.PRIMARY,
    size: Dp = 44.dp,
    content: @Composable (tint: Color) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val (fill, tint) = when (tone) {
        SettingsTone.PRIMARY -> scheme.primaryContainer to scheme.onPrimaryContainer
        SettingsTone.SECONDARY -> scheme.secondaryContainer to scheme.onSecondaryContainer
        SettingsTone.TERTIARY -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        SettingsTone.NEUTRAL -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
    }
    Box(
        modifier.size(size).background(fill, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) { content(tint) }
}

/**
 * Fades and lifts content in when it first appears, [order] steps after the first item,
 * so a list of groups arrives as a short cascade. Runs once per composition and only
 * touches the layer, never layout.
 */
internal fun Modifier.settingsEntrance(order: Int): Modifier = composed {
    val progress = remember { Animatable(0f) }
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(Unit) {
        delay(35L * order.coerceAtMost(8))
        progress.animateTo(1f, spec)
    }
    graphicsLayer {
        val p = progress.value
        alpha = p.coerceIn(0f, 1f)
        translationY = (1f - p) * 28.dp.toPx()
    }
}

/** The label over a group of rows, marked as a heading so screen readers can jump between groups. */
@Composable
internal fun SettingsSectionLabel(text: String, modifier: Modifier = Modifier, top: Dp = 10.dp) {
    Text(
        text,
        modifier.padding(start = 16.dp, top = top, bottom = 2.dp).semantics { heading() },
        style = MaterialTheme.typography.labelLargeEmphasized,
        color = MaterialTheme.colorScheme.primary,
    )
}

/** One entry of the desktop settings rail with a quiet selected state. */
@Composable
internal fun SettingsRailItem(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val fill by animateColorAsState(
        if (selected) scheme.secondaryContainer else scheme.surfaceContainerLow,
        MaterialTheme.motionScheme.defaultEffectsSpec(), label = "railFill",
    )
    val onFill by animateColorAsState(
        if (selected) scheme.onSecondaryContainer else scheme.onSurface,
        MaterialTheme.motionScheme.defaultEffectsSpec(), label = "railContent",
    )
    HarnessGlassSurface(
        onClick = onClick, color = fill, contentColor = onFill, interactionSource = interaction,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth().padding(vertical = 1.dp).semantics { this.selected = selected },
    ) {
        Row(
            Modifier.heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            icon()
            Column(Modifier.weight(1f), content = content)
        }
    }
}

/** One row that opens a page, with a quiet badge, title, supporting lines and chevron. */
internal fun SettingsGroupScope.navItem(
    seed: Int,
    tone: SettingsTone,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
    selected: Boolean = false,
    path: String? = null,
    extra: @Composable () -> Unit = {},
    icon: @Composable (tint: Color) -> Unit,
) = pressItem(onClick, selected) { pressed ->
        Row(
            Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SettingsMorphBadge(seed, pressed, tone = tone, content = icon)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (path != null) Text(path, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                extra()
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight, null,
                Modifier.size(22.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

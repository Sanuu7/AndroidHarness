package com.kyrope.ahr.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.kyrope.ahr.R
import com.kyrope.ahr.data.themeHex

/**
 * The colour picker shared by the custom colour overrides and the custom
 * palettes.
 *
 * Three ways to pick, in the order most people use them: a tap on the wheel,
 * the three sliders, and the preset swatches. The hex code is shown so the
 * colour can be copied, but never has to be typed.
 */
@Composable
internal fun ColorPickerBody(color: Long, onColor: (Long) -> Unit) {
    HsvColorPicker(color, onColor)
    Text(stringResource(R.string.theme_custom_presets), style = MaterialTheme.typography.labelMedium)
    PalettePresetRow(color, onColor)
}

/**
 * A row of hand-picked colours. Most people pick a colour from a picture of
 * their theme rather than by eye, so the common choices are one tap away.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PalettePresetRow(active: Long, onPick: (Long) -> Unit) {
    val presets = remember {
        listOf(
            0xFF435CCD.toLong(), 0xFF7C4DFF.toLong(), 0xFFE93D82.toLong(), 0xFFD64545.toLong(),
            0xFFF76B15.toLong(), 0xFFC47F00.toLong(), 0xFF2E8A4F.toLong(), 0xFF12A594.toLong(),
            0xFF0E7C86.toLong(), 0xFF3B82F6.toLong(), 0xFF00658A.toLong(), 0xFF5C6BC0.toLong(),
            0xFF8D6E63.toLong(), 0xFF546E7A.toLong(), 0xFF37474F.toLong(), 0xFF2B2B2E.toLong(),
        )
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        presets.forEach { preset ->
            val selected = preset == active
            Surface(shape = RoundedCornerShape(10.dp), color = Color(preset.toInt()),
                border = BorderStroke(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.size(38.dp).clickable { onPick(preset) }.semantics {
                    contentDescription = themeHex(preset)
                }) {}
        }
    }
}

@Composable
private fun HsvColorPicker(color: Long, onColor: (Long) -> Unit) {
    var hsv by remember { mutableStateOf(FloatArray(3).also { android.graphics.Color.colorToHSV(color.toInt(), it) }) }
    var lastEmitted by remember { mutableLongStateOf(color) }
    LaunchedEffect(color) {
        if (color != lastEmitted) hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(color.toInt(), it) }
    }
    val latestHsv by rememberUpdatedState(hsv)
    val change by rememberUpdatedState<(Float, Float, Float) -> Unit>({ hue, saturation, value ->
        hsv = floatArrayOf(hue, saturation, value)
        lastEmitted = hsvArgb(hue, saturation, value)
        onColor(lastEmitted)
    })
    val areaLabel = stringResource(R.string.theme_canvas_color_area)
    Canvas(Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(16.dp)).semantics { contentDescription = areaLabel }
        .pointerInput(Unit) { detectTapGestures { point -> change(latestHsv[0], (point.x / size.width).coerceIn(0f, 1f), 1f - (point.y / size.height).coerceIn(0f, 1f)) } }
        .pointerInput(Unit) { detectDragGestures { event, _ ->
            event.consume(); change(latestHsv[0], (event.position.x / size.width).coerceIn(0f, 1f), 1f - (event.position.y / size.height).coerceIn(0f, 1f))
        } }) {
        drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(hsv[0], 1f, 1f))))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
        val point = Offset(hsv[1] * size.width, (1f - hsv[2]) * size.height)
        drawCircle(Color.Black, 8.dp.toPx(), point, style = Stroke(3.dp.toPx()))
        drawCircle(Color.White, 8.dp.toPx(), point, style = Stroke(1.5.dp.toPx()))
    }
    val rainbow = remember { (0..6).map { Color.hsv(minOf(it * 60f, 359.99f), 1f, 1f) } }
    val hueLabel = stringResource(R.string.theme_custom_hue)
    Text(hueLabel, style = MaterialTheme.typography.labelMedium)
    Slider(value = hsv[0], valueRange = 0f..359.99f, onValueChange = { change(it, hsv[1], hsv[2]) },
        modifier = Modifier.fillMaxWidth().background(Brush.horizontalGradient(rainbow), RoundedCornerShape(16.dp)).semantics(mergeDescendants = true) { contentDescription = hueLabel },
        colors = SliderDefaults.colors(activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent, thumbColor = Color(color)))
    listOf(R.string.theme_custom_saturation, R.string.theme_custom_brightness).forEachIndexed { index, res ->
        val label = stringResource(res)
        Text("$label ${(hsv[index + 1] * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
        Slider(hsv[index + 1], { value -> if (index == 0) change(hsv[0], value, hsv[2]) else change(hsv[0], hsv[1], value) },
            modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = label })
    }
}

private fun hsvArgb(hue: Float, saturation: Float, value: Float): Long =
    android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, value)).toLong() and 0xFFFFFFFF

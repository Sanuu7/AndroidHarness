package com.kyrope.ahr.ui.chat.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyrope.ahr.R
import com.kyrope.ahr.core.ChatActivityPresentation.Source
import com.kyrope.ahr.ui.chat.FaviconLoader
import com.kyrope.ahr.ui.theme.HarnessRoundedShape

/** How many sites a search row shows beside its count. */
private const val FAVICON_PREVIEW = 4

/** "Found N web pages", with the first few sites' icons overlapping after it. */
@Composable
internal fun WebSearchRow(
    found: List<Source>,
    running: Boolean,
    failed: Boolean,
    interrupted: Boolean,
    modifier: Modifier = Modifier,
    spacing: Dp = 0.dp,
) {
    val style = thoughtBodyStyle()
    val color = thoughtTextColor()
    val label = when {
        running -> stringResource(R.string.chat_searching)
        failed -> stringResource(R.string.chat_search_failed)
        interrupted -> stringResource(R.string.chat_activity_interrupted)
        // A search whose results could not be read is still a search that ran.
        found.isEmpty() -> stringResource(R.string.chat_searched)
        else -> pluralStringResource(R.plurals.chat_found_pages, found.size, found.size)
    }
    ThoughtRow({ Icon(Icons.Outlined.Search, null, Modifier.size(18.dp), tint = color) }, modifier, spacing) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = style.copy(fontWeight = FontWeight.Bold), color = color)
            if (found.isNotEmpty()) {
                Spacer(Modifier.width(7.dp))
                Row(horizontalArrangement = Arrangement.spacedBy((-4).dp)) {
                    found.map { it.host }.distinct().take(FAVICON_PREVIEW).forEach { Favicon(it, 16.dp) }
                }
            }
        }
    }
}

/**
 * "Read N pages", followed by the pages themselves: underlined title and an outbound arrow.
 * [count] is the reads that succeeded, which can exceed [pages] when a page had no readable
 * text or no address to link to.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PagesReadRow(
    pages: List<Source>,
    running: Boolean,
    failed: Boolean,
    interrupted: Boolean,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
    spacing: Dp = 0.dp,
    count: Int = pages.size,
) {
    val style = thoughtBodyStyle()
    val color = thoughtTextColor()
    val label = when {
        running -> stringResource(R.string.chat_reading_page)
        failed -> stringResource(R.string.chat_page_failed)
        interrupted -> stringResource(R.string.chat_activity_interrupted)
        count <= 0 -> stringResource(R.string.chat_read_page)
        else -> pluralStringResource(R.plurals.chat_read_pages, count, count)
    }
    ThoughtRow({ Icon(Icons.Outlined.Description, null, Modifier.size(20.dp), tint = color) }, modifier, spacing) {
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, style = style, color = color)
            pages.forEach { page -> PageLink(page, style, color, onOpenUrl) }
        }
    }
}

@Composable
private fun PageLink(page: Source, style: TextStyle, color: Color, onOpenUrl: (String) -> Unit) {
    val lineHeight = thoughtLineHeight()
    val underline = MaterialTheme.colorScheme.outline
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Row(Modifier.clickable { onOpenUrl(page.url) }, verticalAlignment = Alignment.Top) {
        Text(
            page.title,
            Modifier.drawBehind {
                val text = layout ?: return@drawBehind
                val dots = PathEffect.dashPathEffect(floatArrayOf(0.01f, 2.dp.toPx()), 0f)
                for (line in 0 until text.lineCount) {
                    val y = text.getLineBaseline(line) + 3.dp.toPx()
                    drawLine(
                        underline, Offset(text.getLineLeft(line), y), Offset(text.getLineRight(line), y),
                        strokeWidth = 1.2.dp.toPx(), cap = StrokeCap.Round, pathEffect = dots,
                    )
                }
            },
            style = style,
            color = color,
            onTextLayout = { layout = it },
        )
        Spacer(Modifier.width(5.dp))
        Box(Modifier.height(lineHeight), contentAlignment = Alignment.Center) { OutboundArrow(color) }
    }
}

/** The "opens elsewhere" arrow at the end of a page link: a diagonal with its head at the top right. */
@Composable
private fun OutboundArrow(tint: Color) {
    Canvas(Modifier.size(8.dp)) {
        val width = size.width
        val stroke = 1.3.dp.toPx()
        val tip = width - stroke / 2
        drawLine(tint, Offset(stroke / 2, tip), Offset(tip, stroke / 2), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(tint, Offset(width * .38f, stroke / 2), Offset(tip, stroke / 2), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(tint, Offset(tip, width * .38f), Offset(tip, stroke / 2), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

/** A site's icon in a circle, on a quiet placeholder until (or unless) it loads. */
@Composable
private fun Favicon(host: String, size: Dp) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, host) { value = FaviconLoader.load(context, host) }
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier.size(size)
            .border(1.dp, scheme.surface, HarnessRoundedShape)
            .padding(1.dp)
            .clip(HarnessRoundedShape)
            .background(scheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

package app.cams.client.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.cams.client.domain.Activity
import app.cams.client.domain.Playback
import app.cams.client.domain.TimelineSpan
import kotlin.math.abs

private val OBJECT = Status.alert
private val MOTION = Status.motion
private val RECORDED = Status.recorded
/** Height of the timeline over the picture; the padding around it is not included. */
internal val TIMELINE_HEIGHT = 84.dp
internal val TIMELINE_PADDING = 4.dp
private const val HOUR_SECONDS = 3600f

/**
 * Timeline with a fixed playhead in the centre; the recordings scroll underneath it.
 * Blue = recorded, amber = motion, red = detected objects.
 * [center] is the time under the playhead.
 * One finger: drag calls [onScrub] continuously and [onSeek] on release; a tap calls [onSeek] with the tapped time.
 */
@Composable
fun Timeline(
    rangeStart: Long,
    rangeEnd: Long,
    spans: List<TimelineSpan>,
    center: Long,
    dpPerHour: Float,
    dayMarkers: List<Long>,
    timeLabel: (time: Long, withSeconds: Boolean) -> String,
    dateLabel: (time: Long) -> String,
    onScrub: (Long) -> Unit,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = TIMELINE_HEIGHT,
) {
    val measurer = rememberTextMeasurer(cacheSize = 128)
    val labelColor = MaterialTheme.colorScheme.onSurface
    val background = MaterialTheme.colorScheme.surfaceContainerHigh
    val playheadColor = MaterialTheme.colorScheme.primary
    val latestCenter by rememberUpdatedState(center)
    val latestDpPerHour by rememberUpdatedState(dpPerHour)
    val latestScrub by rememberUpdatedState(onScrub)
    val latestSeek by rememberUpdatedState(onSeek)
    // Built once, not on every frame drawn (the timeline redraws every second and on every drag movement).
    val dateStyle = remember(playheadColor) { TextStyle(color = playheadColor, fontSize = 12.sp) }
    val timeStyle = remember(labelColor) { TextStyle(color = labelColor, fontSize = 12.sp) }
    val markerSet = remember(dayMarkers) { dayMarkers.toHashSet() }

    Canvas(
        modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(14.dp)).background(background)
            .pointerInput(rangeStart, rangeEnd) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var position = latestCenter.toDouble()
                    var moved = 0f
                    var dragging = false
                    do {
                        val event = awaitPointerEvent()
                        val pxPerSecond = latestDpPerHour.dp.toPx() / HOUR_SECONDS
                        val dx = event.calculatePan().x
                        moved += abs(dx)
                        if (dragging || moved > viewConfiguration.touchSlop) {
                            dragging = true
                            position = (position - dx / pxPerSecond).coerceIn(rangeStart.toDouble(), (rangeEnd - 1).toDouble())
                            latestScrub(position.toLong())
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    if (dragging) {
                        latestSeek(position.toLong())
                    } else {
                        val pxPerSecond = latestDpPerHour.dp.toPx() / HOUR_SECONDS
                        val time = latestCenter + ((down.position.x - size.width / 2f) / pxPerSecond).toLong()
                        latestSeek(time.coerceIn(rangeStart, rangeEnd - 1))
                    }
                }
            },
    ) {
        val pxPerSecond = dpPerHour.dp.toPx() / HOUR_SECONDS
        val middle = size.width / 2f
        fun x(time: Long) = middle + (time - center) * pxPerSecond
        val barTop = 28.dp.toPx()
        val barHeight = size.height - barTop
        val visibleStart = center - (middle / pxPerSecond).toLong() - 1
        val visibleEnd = center + (middle / pxPerSecond).toLong() + 1

        spans.forEach { span ->
            if (span.end < visibleStart || span.start > visibleEnd) return@forEach
            val color = when (span.activity) {
                Activity.RECORDED -> RECORDED
                Activity.MOTION -> MOTION
                Activity.OBJECT -> OBJECT
            }
            drawRect(color, Offset(x(span.start), barTop), Size(((span.end - span.start) * pxPerSecond).coerceAtLeast(1f), barHeight))
        }

        // Labelled ticks at an interval that fits the zoom level, with smaller unlabelled ticks between them.
        val step = Playback.tickStep(pxPerSecond, minSpacingPx = 80.dp.toPx())
        val minor = Playback.minorTickStep(step)
        if (minor * pxPerSecond >= 8.dp.toPx()) {
            var m = rangeStart + maxOf(0L, (visibleStart - rangeStart) / minor) * minor
            while (m <= minOf(visibleEnd, rangeEnd)) {
                val mx = x(m)
                drawLine(labelColor.copy(alpha = 0.6f), Offset(mx, barTop - 4.dp.toPx()), Offset(mx, barTop), strokeWidth = 1f)
                m += minor
            }
        }
        // Midnight markers carry the date, so the bar reads as one continuous line across days.
        dayMarkers.forEach { m ->
            if (m < visibleStart || m > visibleEnd) return@forEach
            val mx = x(m)
            drawLine(labelColor.copy(alpha = 0.55f), Offset(mx, 0f), Offset(mx, size.height), strokeWidth = 1.5.dp.toPx())
            drawText(measurer.measure(dateLabel(m), dateStyle), topLeft = Offset(mx + 4.dp.toPx(), 2.dp.toPx()))
        }
        var t = rangeStart + maxOf(0L, (visibleStart - rangeStart) / step) * step
        while (t <= minOf(visibleEnd, rangeEnd)) {
            val tx = x(t)
            drawLine(labelColor, Offset(tx, barTop - 10.dp.toPx()), Offset(tx, barTop), strokeWidth = 2f)
            if (t < rangeEnd && t !in markerSet) {
                val label = timeLabel(t, step < 60)
                drawText(measurer.measure(label, timeStyle), topLeft = Offset(tx + 3.dp.toPx(), 2.dp.toPx()))
            }
            t += step
        }

        drawLine(playheadColor, Offset(middle, 0f), Offset(middle, size.height), strokeWidth = 3.dp.toPx())
        val marker = Path().apply {
            moveTo(middle - 7.dp.toPx(), 0f); lineTo(middle + 7.dp.toPx(), 0f); lineTo(middle, 9.dp.toPx()); close()
        }
        drawPath(marker, playheadColor)
    }
}

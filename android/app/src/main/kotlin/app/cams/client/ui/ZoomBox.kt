package app.cams.client.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.dp
import kotlin.math.abs

private const val MAX_ZOOM = 6f
private const val SWIPE_DP = 60f

/**
 * Pinch to zoom, drag to pan while zoomed, double tap to reset. At normal zoom a double tap calls [onDoubleTap], if
 * given, with true for the right half and false for the left one.
 * At normal zoom a one-finger drag is not consumed, so a parent pager can still swipe.
 */
@Composable
fun ZoomBox(
    modifier: Modifier = Modifier,
    onTap: () -> Unit = {},
    onSwipe: ((direction: Int) -> Unit)? = null,
    onDoubleTap: ((rightHalf: Boolean) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val latestSwipe by rememberUpdatedState(onSwipe)
    val latestDoubleTap by rememberUpdatedState(onDoubleTap)
    val latestTap by rememberUpdatedState(onTap)
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier.clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = { position ->
                        val handler = latestDoubleTap
                        if (scale > 1f || handler == null) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            handler(position.x > size.width / 2)
                        }
                    },
                    onTap = { latestTap() },
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var travel = Offset.Zero
                    var zoomedOrMulti = false
                    do {
                        val event = awaitPointerEvent()
                        val multiTouch = event.changes.count { it.pressed } >= 2
                        if (multiTouch || scale > 1f) zoomedOrMulti = true else travel += event.calculatePan()
                        if (multiTouch || scale > 1f) {
                            val newScale = if (multiTouch) (scale * event.calculateZoom()).coerceIn(1f, MAX_ZOOM) else scale
                            val maxX = size.width * (newScale - 1f) / 2f
                            val maxY = size.height * (newScale - 1f) / 2f
                            val pan = event.calculatePan()
                            offset = if (newScale == 1f) Offset.Zero
                            else Offset((offset.x + pan.x).coerceIn(-maxX, maxX), (offset.y + pan.y).coerceIn(-maxY, maxY))
                            scale = newScale
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    // A quick horizontal one-finger swipe at normal zoom changes to the next/previous item.
                    if (!zoomedOrMulti && abs(travel.x) > SWIPE_DP.dp.toPx() && abs(travel.x) > 2 * abs(travel.y)) {
                        latestSwipe?.invoke(if (travel.x < 0) 1 else -1)
                    }
                }
            },
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y)) {
            content()
        }
    }
}

package app.cams.client.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.cams.client.domain.Zoom
import kotlin.math.abs

private const val SWIPE_DP = 60f

/**
 * Pinch to zoom, drag to pan while zoomed, double tap to reset. At normal zoom a double tap calls [onDoubleTap], if
 * given, with true for the right half and false for the left one.
 * At normal zoom a one-finger drag is not consumed, so a parent pager can still swipe.
 * With a [pictureHeight] the content takes only that much at the top; the gestures work in the whole box, and the zoomed
 * content stays in its place.
 */
@Composable
fun ZoomBox(
    modifier: Modifier = Modifier,
    pictureHeight: Dp? = null,
    onTap: () -> Unit = {},
    onSwipe: ((direction: Int) -> Unit)? = null,
    onDoubleTap: ((rightHalf: Boolean) -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val latestSwipe by rememberUpdatedState(onSwipe)
    val latestDoubleTap by rememberUpdatedState(onDoubleTap)
    val latestTap by rememberUpdatedState(onTap)
    var zoom by remember(pictureHeight) { mutableStateOf(Zoom()) }
    Box(
        modifier
            .pointerInput(pictureHeight) {
                detectTapGestures(
                    onDoubleTap = { position ->
                        val handler = latestDoubleTap
                        if (zoom.scale > 1f || handler == null) {
                            zoom = Zoom()
                        } else {
                            handler(position.x > size.width / 2)
                        }
                    },
                    onTap = { latestTap() },
                )
            }
            .pointerInput(pictureHeight) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var travel = Offset.Zero
                    var zoomedOrMulti = false
                    do {
                        val event = awaitPointerEvent()
                        val multiTouch = event.changes.count { it.pressed } >= 2
                        if (multiTouch || zoom.scale > 1f) zoomedOrMulti = true else travel += event.calculatePan()
                        if (multiTouch || zoom.scale > 1f) {
                            val pan = event.calculatePan()
                            val at = event.calculateCentroid(useCurrent = false).takeIf { it != Offset.Unspecified } ?: Offset.Zero
                            zoom = zoom.change(
                                if (multiTouch) event.calculateZoom() else 1f, at.x, at.y, pan.x, pan.y,
                                width = size.width.toFloat(), height = pictureHeight?.toPx() ?: size.height.toFloat(),
                            )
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
        Box(
            (if (pictureHeight != null) Modifier.fillMaxWidth().height(pictureHeight) else Modifier.fillMaxSize()).clipToBounds().graphicsLayer {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = zoom.scale
                scaleY = zoom.scale
                translationX = zoom.x
                translationY = zoom.y
            },
        ) {
            content()
        }
    }
}

package app.cams.client.ui

import android.content.SharedPreferences
import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.cams.client.R
import app.cams.client.domain.Hint
import app.cams.client.domain.HintPlace
import app.cams.client.domain.nextHint
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** Where the user is now, as the screens report it. */
data class HintSpot(val place: HintPlace, val cameraCount: Int, val hasAlert: Boolean)

/**
 * What the hints need to know: which were seen (kept in the "ui" preferences), where the user is, and where each
 * hinted element is on screen. The screens fill it in; [HintOverlay] draws the hint that is due.
 */
class HintRegistry(private val prefs: SharedPreferences) {
    var seen by mutableStateOf(load())
        private set
    var spot by mutableStateOf<HintSpot?>(null)
    val targets = mutableStateMapOf<Hint, Rect>()

    /** The hint due now, or null. */
    val current: Hint? get() = spot?.let { nextHint(seen, it.place, it.cameraCount, it.hasAlert) }

    fun markSeen(hint: Hint) {
        if (hint !in seen) store(seen + hint)
    }

    fun markAll() = store(Hint.entries.toSet())

    fun reset() = store(emptySet())

    private fun load(): Set<Hint> = prefs.getString(KEY, null).orEmpty().split(',')
        .mapNotNull { name -> Hint.entries.firstOrNull { it.name == name } }.toSet()

    private fun store(value: Set<Hint>) {
        seen = value
        prefs.edit().putString(KEY, value.joinToString(",") { it.name }).apply()
    }

    private companion object {
        const val KEY = "hints_seen"
    }
}

val LocalHints = staticCompositionLocalOf<HintRegistry?> { null }

/** Marks this element as the one [hint] points at: its place on screen is kept up to date for the overlay. */
@Composable
fun Modifier.hintTarget(hint: Hint): Modifier {
    val hints = LocalHints.current ?: return this
    DisposableEffect(hints, hint) { onDispose { hints.targets.remove(hint) } }
    // onGloballyPositioned, not onPlaced: a tile deep inside a scrolled list is not placed again when the list
    // scrolls, so onPlaced would leave the hole where the tile used to be.
    return this.onGloballyPositioned { coordinates ->
        val bounds = coordinates.boundsInRoot()
        if (hints.targets[hint] != bounds) hints.targets[hint] = bounds
    }
}

/** Tells the hints where the user is while this screen is shown. */
@Composable
fun ReportHintPlace(place: HintPlace, cameraCount: Int = 0, hasAlert: Boolean = false) {
    val hints = LocalHints.current ?: return
    val spot = HintSpot(place, cameraCount, hasAlert)
    DisposableEffect(hints, spot) {
        hints.spot = spot
        // The next screen may already have reported itself; only clear what is still ours.
        onDispose { if (hints.spot == spot) hints.spot = null }
    }
}

/** True while [hint] is the one shown, so a screen can keep the hinted controls on screen. */
@Composable
fun hintShowing(hint: Hint): Boolean = LocalHints.current?.current == hint

private enum class Gesture { TAP, SWIPE_LEFT, DRAG_RIGHT }

private fun gestureOf(hint: Hint) = when (hint) {
    Hint.OPEN_CAMERA, Hint.BACK_TO_LIVE -> Gesture.TAP
    Hint.SWIPE_CAMERAS -> Gesture.SWIPE_LEFT
    Hint.DRAG_TIMELINE, Hint.PREVIEW_ALERT -> Gesture.DRAG_RIGHT
}

@Composable
private fun hintText(hint: Hint): String = stringResource(
    when (hint) {
        Hint.OPEN_CAMERA -> R.string.hint_open_camera
        Hint.SWIPE_CAMERAS -> R.string.hint_swipe_cameras
        Hint.DRAG_TIMELINE -> R.string.hint_drag_timeline
        Hint.BACK_TO_LIVE -> R.string.hint_back_to_live
        Hint.PREVIEW_ALERT -> R.string.hint_preview_alert
    },
)

private val HOLE_PADDING = 8.dp
private val HOLE_RADIUS = 16.dp
private val HAND_SIZE = 48.dp
private val BUBBLE_MAX_WIDTH = 480.dp
private const val SCRIM_ALPHA = 0.6f
private const val GESTURE_MS = 1400

/**
 * The hint due now, drawn over the whole window (it must be placed at the window's top left, so its coordinates
 * are the root's): the screen is dimmed except around the hinted element, which still receives touches, so doing
 * the gesture is what dismisses the hint. A target that covers most of the screen (the video) is not dimmed.
 */
@Composable
fun HintOverlay(hints: HintRegistry) {
    val hint = hints.current ?: return
    val target = hints.targets[hint] ?: return
    val density = LocalDensity.current
    val pad = with(density) { HOLE_PADDING.toPx() }
    val hole = Rect(target.left - pad, target.top - pad, target.right + pad, target.bottom + pad)

    val screenHeight = with(density) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    val full = target.height > screenHeight * 0.6f
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        if (!full) {
            Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
                drawRect(Color.Black.copy(alpha = SCRIM_ALPHA))
                drawRoundRect(Color.Black, hole.topLeft, hole.size, CornerRadius(HOLE_RADIUS.toPx()), blendMode = BlendMode.Clear)
            }
            // Touches outside the hole are stopped; the hole itself has nothing above it.
            Blocker(Rect(0f, 0f, w, hole.top.coerceIn(0f, h)))
            Blocker(Rect(0f, hole.bottom.coerceIn(0f, h), w, h))
            Blocker(Rect(0f, hole.top.coerceIn(0f, h), hole.left.coerceIn(0f, w), hole.bottom.coerceIn(0f, h)))
            Blocker(Rect(hole.right.coerceIn(0f, w), hole.top.coerceIn(0f, h), w, hole.bottom.coerceIn(0f, h)))
        }
        Hand(gestureOf(hint), target)
        HintBubble(hint, hole, full, onSkip = { hints.markSeen(hint) }, onSkipAll = { hints.markAll() })
    }
}

@Composable
private fun Blocker(rect: Rect) {
    if (rect.width <= 0f || rect.height <= 0f) return
    val density = LocalDensity.current
    Box(
        Modifier
            .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
            .size(with(density) { rect.width.toDp() }, with(density) { rect.height.toDp() })
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } },
    )
}

/** A hand doing the gesture over the target; still when the phone has animations turned off. */
@Composable
private fun Hand(gesture: Gesture, target: Rect) {
    val context = LocalContext.current
    val still = remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
    val progress = if (still) {
        remember { mutableStateOf(0.5f) }
    } else {
        rememberInfiniteTransition(label = "hint").animateFloat(
            0f, 1f, infiniteRepeatable(tween(GESTURE_MS, easing = LinearEasing), RepeatMode.Restart), label = "hand",
        )
    }
    val density = LocalDensity.current
    val handPx = with(density) { HAND_SIZE.toPx() }
    Box(
        Modifier.size(HAND_SIZE).graphicsLayer {
            val p = progress.value
            val travel = target.width * 0.5f
            val x = when (gesture) {
                Gesture.TAP -> target.center.x
                Gesture.SWIPE_LEFT -> target.center.x + travel / 2 - p * travel
                Gesture.DRAG_RIGHT -> target.center.x - travel / 2 + p * travel
            }
            // The fingertip of the drawing (about 11.5, 5 of 24) is put on the point.
            translationX = x - handPx * 11.5f / 24f
            translationY = target.center.y - handPx * 5f / 24f
            val press = if (gesture == Gesture.TAP) 1f - 0.15f * sin(PI.toFloat() * p) else 1f
            scaleX = press
            scaleY = press
            alpha = if (gesture == Gesture.TAP) 1f else sin(PI.toFloat() * p).coerceIn(0.2f, 1f)
        },
    ) {
        Box(Modifier.size(20.dp).offset(HAND_SIZE * 11.5f / 24f - 10.dp, HAND_SIZE * 5f / 24f - 10.dp).background(Color.White.copy(alpha = 0.35f), CircleShape))
        Icon(Icons.TouchApp, contentDescription = null, tint = Color.White, modifier = Modifier.fillMaxSize())
    }
}

/** The text and the two ways out, above or below the hole (or low on the screen when the target fills it). */
@Composable
private fun HintBubble(hint: Hint, hole: Rect, full: Boolean, onSkip: () -> Unit, onSkipAll: () -> Unit) {
    val density = LocalDensity.current
    val insets = WindowInsets.systemBars
    Layout(
        content = {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            ) {
                Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 14.dp, bottom = 4.dp)) {
                    Text(
                        hintText(hint), style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(end = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    )
                    Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        val colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.inversePrimary)
                        TextButton(onClick = onSkipAll, colors = colors) { Text(stringResource(R.string.hint_skip_all)) }
                        TextButton(onClick = onSkip, colors = colors) { Text(stringResource(R.string.hint_skip)) }
                    }
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) { measurables, constraints ->
        val margin = 16.dp.roundToPx()
        val gap = 12.dp.roundToPx()
        val left = insets.getLeft(density, layoutDirection) + margin
        val right = constraints.maxWidth - insets.getRight(density, layoutDirection) - margin
        val maxWidth = minOf(right - left, BUBBLE_MAX_WIDTH.roundToPx()).coerceAtLeast(0)
        val bubble = measurables.first().measure(constraints.copy(minWidth = 0, minHeight = 0, maxWidth = maxWidth))
        layout(constraints.maxWidth, constraints.maxHeight) {
            val top = insets.getTop(density) + margin
            val bottom = constraints.maxHeight - insets.getBottom(density) - margin
            val above = hole.top.roundToInt() - gap - bubble.height
            val below = hole.bottom.roundToInt() + gap
            // The side where the bubble fits; when neither does, the one with more room.
            val y = when {
                full -> (constraints.maxHeight * 0.62f).roundToInt()
                below + bubble.height <= bottom && (above < top || hole.center.y < constraints.maxHeight / 2f) -> below
                above >= top -> above
                bottom - hole.bottom > hole.top - top -> below
                else -> above
            }
            val x = (hole.center.x.roundToInt() - bubble.width / 2).coerceIn(left, maxOf(left, right - bubble.width))
            bubble.place(x, y.coerceIn(top, maxOf(top, bottom - bubble.height)))
        }
    }
}

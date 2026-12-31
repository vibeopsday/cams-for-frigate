package app.cams.client.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** A moment asked for in the recordings. Each request is a new object, so asking for the same time again seeks again. */
internal class Moment(val time: Long)

/**
 * What a camera's page shows: the live picture, or the recording at a moment. The page's controls and both pictures
 * share it, so going from one to the other changes only what is different. Times are epoch seconds.
 */
@Stable
internal class CameraPlayback(start: Long?, now: Long) {
    /** What the recordings were asked to show; null while live. */
    var target by mutableStateOf(start?.let(::Moment))
        private set
    val live: Boolean get() = target == null

    var now by mutableLongStateOf(now)

    /** The moment of the recording on screen. */
    var playhead by mutableLongStateOf(start ?: now)

    /** Where the finger is while the timeline is dragged. */
    var scrub by mutableStateOf<Long?>(null)

    /** How far the timeline still has to move to reach [center]; it slides to "now" instead of jumping. */
    var slide by mutableLongStateOf(0L)

    var playing by mutableStateOf(true)
    var speed by mutableFloatStateOf(1f)
    var error by mutableStateOf<String?>(null)

    /** The time the page is at. */
    val center: Long get() = scrub ?: if (live) now else playhead

    /** The time drawn in the middle of the timeline. */
    val timelineCenter: Long get() = scrub ?: (center + slide)

    // Set by the recorded picture, which has the player.
    var onSkip: (Long) -> Unit = {}
    var onTogglePlay: () -> Unit = {}

    fun open(time: Long) {
        scrub = null
        slide = 0
        playhead = time
        playing = true
        target = Moment(time)
    }

    fun goLive(now: Long) {
        if (live) return
        val from = timelineCenter
        this.now = now
        scrub = null
        slide = from - now
        speed = 1f
        target = null
    }
}

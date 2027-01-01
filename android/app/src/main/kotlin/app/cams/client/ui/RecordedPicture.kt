package app.cams.client.ui

import app.cams.client.domain.CameraLayout
import app.cams.client.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.SideEffect
import app.cams.client.data.AppLog
import app.cams.client.domain.RecordedHours
import app.cams.client.domain.TimelineSpan
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import app.cams.client.data.ApiException
import app.cams.client.data.Connection
import app.cams.client.domain.Playback
import app.cams.client.domain.RecordingSegment
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs

private const val WINDOW_SECONDS = 3600L
private const val KEEP_HOURS = 24

/** An hour still being recorded is read again when what is known of it is older than this. */
private const val REFRESH_SECONDS = 30L
private const val AUTO_RETRY_MS = 5_000L
internal const val SKIP_SECONDS = 10L
private const val SKIP_NOTE_MS = 700L
internal val BUTTON_PADDING = PaddingValues(horizontal = 8.dp)
internal val SPEEDS = listOf(1f, 2f, 4f)
internal val CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss")
internal val HOUR = DateTimeFormatter.ofPattern("HH:mm")
internal val SHORT_DATE = DateTimeFormatter.ofPattern("d MMM")

/** What was recorded in the hours around the one being watched, loaded on demand and dropped when far away. */
internal class SegmentStore(private val connection: Connection, private val camera: String, hours: RecordedHours) {
    /** The hours with recordings; read again when the app comes back to the front. */
    var hours by mutableStateOf(hours)
    private val byHour = mutableStateMapOf<Long, List<RecordingSegment>>()
    private val loadedAt = mutableMapOf<Long, Long>()
    private val inFlight = mutableSetOf<Long>()

    val segments: List<RecordingSegment> by derivedStateOf { RecordedHours.joinHours(byHour) }
    val spans: List<TimelineSpan> by derivedStateOf { this.hours.spans(byHour, Instant.now().epochSecond) }

    fun known(): RecordedHours = hours.until(Instant.now().epochSecond)

    /** The recordings of the hour that starts at [hour]. One still being recorded is read again after a while. */
    @Throws(ApiException::class)
    suspend fun load(hour: Long): List<RecordingSegment> {
        while (true) {
            val at = loadedAt[hour]
            val complete = at != null && at > hour + RecordedHours.HOUR_SECONDS + REFRESH_SECONDS
            if (complete || (at != null && Instant.now().epochSecond - at < REFRESH_SECONDS)) return byHour[hour].orEmpty()
            if (inFlight.add(hour)) break
            delay(50)
        }
        try {
            val now = Instant.now().epochSecond
            return connection.api.recordingSegments(camera, hour, hour + RecordedHours.HOUR_SECONDS).also {
                byHour[hour] = it
                loadedAt[hour] = now
            }
        } finally {
            inFlight.remove(hour)
        }
    }

    /** Loads the hours within [reach] hours of [time], one at a time, the nearest first. */
    suspend fun loadNear(time: Long, reach: Int) {
        for (hour in known().near(time, reach)) {
            try { load(hour) } catch (_: ApiException) { return }
        }
        for (hour in byHour.keys.filter { abs(it - time) > KEEP_HOURS * RecordedHours.HOUR_SECONDS }) {
            byHour.remove(hour)
            loadedAt.remove(hour)
        }
    }
}

/** When a recording was asked for and when the list of recordings was there, for the problem log. */
private class StartTiming(private val asked: Long, private val listed: Long) {
    fun total() = (System.nanoTime() - asked) / 1_000_000
    fun list() = (listed - asked) / 1_000_000
}

/** One stretch of recording given to the player. A new object starts the player again, even at the same time. */
private class Window(val start: Long)

/**
 * The recorded picture of a camera, at the moment [playback] asks for. Playback runs in one-hour windows and carries on
 * into the next hour (and day) by itself. Until its first frame it is see-through when [overLive], so the live picture
 * stays in view under it; when not [active] it keeps its last frame, until the live picture is there.
 */
@Composable
internal fun RecordedPicture(
    connection: Connection,
    camera: String,
    data: LiveTimelineData,
    playback: CameraPlayback,
    active: Boolean,
    overLive: Boolean,
    layout: CameraLayout,
    onTap: () -> Unit,
    onSwipe: (Int) -> Unit,
    onReady: (Boolean) -> Unit,
) {
    val store = data.store
    val segments = store?.segments.orEmpty()
    val latestSegments by rememberUpdatedState(segments)
    var window by remember { mutableStateOf<Window?>(null) }
    var videoVisible by remember { mutableStateOf(false) }
    // Set when there is nothing to play: the reason, as shown.
    var nothing by remember { mutableStateOf<String?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var timing by remember { mutableStateOf<StartTiming?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val noRecordings = stringResource(R.string.no_recordings_for, camera)
    val player = rememberPlayer(connection) { playback.error = it }
    val reconnect = LocalReconnect.current
    val firstReconnect = remember { reconnect }

    val target = playback.target
    var reached by remember { mutableStateOf<Moment?>(null) }
    LaunchedEffect(target, data.loaded, store, attempt) {
        if (target == null || !data.loaded) return@LaunchedEffect
        playback.error = null
        window = null
        // Asked again for the same request (after an error, or a changed list of days): go on from where it was.
        val wanted = if (target === reached) playback.playhead else target.time
        val asked = System.nanoTime()
        val start = try {
            loadFailed = false
            store?.known()?.nearestRecording(wanted, store::load)
        } catch (e: ApiException) {
            loadFailed = true
            nothing = Words.error(e)
            return@LaunchedEffect
        }
        if (start == null) {
            nothing = noRecordings
            return@LaunchedEffect
        }
        nothing = null
        reached = target
        playback.playhead = start
        window = Window(start)
        timing = StartTiming(asked, System.nanoTime())
    }
    // Loading failed (e.g. no connection): try again by itself.
    LaunchedEffect(nothing, attempt) {
        if (nothing != null && loadFailed) {
            delay(AUTO_RETRY_MS)
            attempt++
        }
    }
    LaunchedEffect(window) {
        val start = window?.start ?: return@LaunchedEffect
        player.play(connection.urls.vod(camera, start, minOf(start + WINDOW_SECONDS, Instant.now().epochSecond)))
    }
    // The speed stays set when playback moves on to another hour or a new position.
    LaunchedEffect(playback.speed) { player.setPlaybackSpeed(playback.speed) }
    LaunchedEffect(active) { if (!active) player.pause() }
    // Follow the player position, and continue with the next hour when a window ends.
    LaunchedEffect(window, active) {
        val start = window?.start ?: return@LaunchedEffect
        while (active) {
            if (player.playbackState == Player.STATE_ENDED) {
                val next = start + WINDOW_SECONDS
                val found = if (next >= Instant.now().epochSecond) null else try { store?.known()?.nearestRecording(next, store::load) } catch (_: ApiException) { null }
                if (found != null && found >= next) window = Window(found)
                return@LaunchedEffect
            }
            if (player.playbackState == Player.STATE_READY) {
                timing?.let { AppLog.add("Recorded video started in ${it.total()} ms, ${it.list()} ms of them for the list") }
                timing = null
                playback.playhead = Playback.wallTime(latestSegments, start, player.currentPosition / 1000)
            }
            playback.playing = player.playWhenReady
            delay(250)
        }
    }
    // Playback that failed (e.g. the connection dropped) resumes by itself where it stopped.
    LaunchedEffect(reconnect) { if (reconnect != firstReconnect && (playback.error != null || nothing != null)) attempt++ }
    LaunchedEffect(playback.error) {
        if (playback.error != null) {
            delay(AUTO_RETRY_MS)
            attempt++
        }
    }

    // The last skip, shown on the picture for a moment: the seconds (signed) and a counter so repeats show again.
    var skipped by remember { mutableStateOf<Pair<Long, Int>?>(null) }
    LaunchedEffect(skipped) {
        if (skipped != null) {
            delay(SKIP_NOTE_MS)
            skipped = null
        }
    }
    fun skip(seconds: Long) {
        val start = window?.start ?: return
        val position = Playback.skipPosition(player.currentPosition, player.duration, seconds * 1000)
        val open = player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING
        if (open && position != null) {
            // Inside what the player already has open: an instant seek.
            player.seekTo(position)
            playback.playhead = Playback.wallTime(segments, start, position / 1000)
        } else {
            playback.open(Playback.skipTarget(segments, playback.playhead, seconds))
        }
        skipped = seconds to ((skipped?.second ?: 0) + 1)
    }
    SideEffect {
        playback.onSkip = ::skip
        playback.onTogglePlay = {
            player.playWhenReady = !player.playWhenReady
            playback.playing = player.playWhenReady
        }
    }
    val message = nothing ?: playback.error
    LaunchedEffect(videoVisible, message != null) { onReady(videoVisible || message != null) }
    DisposableEffect(Unit) {
        onDispose {
            playback.error = null
            onReady(false)
        }
    }

    ZoomBox(
        Modifier.cameraTouchArea(layout), layout.picture?.dp, onTap, onSwipe = onSwipe,
        onDoubleTap = { forward -> if (active) skip(if (forward) SKIP_SECONDS else -SKIP_SECONDS) },
    ) {
        if (!overLive) Box(Modifier.fillMaxSize().background(Color.Black))
        PlayerSurface(player, Modifier.fillMaxSize(), onVisible = { videoVisible = true })
    }
    Box(Modifier.cameraPicture(layout)) {
        val reason = nothing
        when {
            reason != null -> ErrorBox(reason) { nothing = null; attempt++ }
            !videoVisible && !overLive -> CircularProgressIndicator(color = Color.White, modifier = Modifier.align(Alignment.Center))
        }
        playback.error?.takeIf { reason == null }?.let {
            Text(
                stringResource(R.string.video_unavailable, it), color = MaterialTheme.colorScheme.error,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = if (layout.controlsUnderPicture) 8.dp else 72.dp).padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        skipped?.let { (seconds, _) ->
            Text(
                "${if (seconds > 0) "+" else "−"}${abs(seconds)} s",
                style = MaterialTheme.typography.titleLarge, color = Color.White,
                modifier = Modifier.align(if (seconds > 0) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 32.dp)
                    .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

/** Jumps to a chosen day at the same time of day as [time]; only days with recordings can be chosen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecordingDatePicker(days: List<LocalDate>, zone: ZoneId, time: Long, onPick: (Long) -> Unit, onDismiss: () -> Unit) {
    val moment = remember { Instant.ofEpochSecond(time).atZone(zone) }
    val available = remember(days) { days.toSet() }
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = moment.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) =
                Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate() in available
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                pickerState.selectedDateMillis?.let { millis ->
                    val day = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                    onPick(day.atTime(moment.toLocalTime()).atZone(zone).toEpochSecond())
                }
                onDismiss()
            }) { Text(stringResource(R.string.go_to_date)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) { DatePicker(state = pickerState) }
}

/** Red "Live" pill that returns from the recordings to the live picture. */
@Composable
internal fun GoLiveButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier,
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = Status.live, contentColor = Color.White),
        contentPadding = PaddingValues(horizontal = 14.dp),
    ) { Text(stringResource(R.string.live), fontWeight = FontWeight.SemiBold) }
}

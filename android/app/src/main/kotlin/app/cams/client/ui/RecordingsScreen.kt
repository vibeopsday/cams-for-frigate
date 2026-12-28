package app.cams.client.ui

import app.cams.client.domain.Hint
import app.cams.client.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.size
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import app.cams.client.data.ApiException
import app.cams.client.data.Connection
import app.cams.client.domain.Playback
import app.cams.client.domain.RecordingSegment
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.abs

private const val WINDOW_SECONDS = 3600L
private const val START_BEFORE_END_SECONDS = 300L
private const val OVERLAY_HIDE_MS = 4000L
private const val OVERLAY_FADE_MS = 150
private const val KEEP_DAYS = 3L
private const val DEFAULT_ASPECT = 16f / 9f
private const val AUTO_RETRY_MS = 5_000L
private const val SKIP_SECONDS = 10L
private const val SKIP_NOTE_MS = 700L
private val BUTTON_PADDING = PaddingValues(horizontal = 8.dp)
private val SPEEDS = listOf(1f, 2f, 4f)
internal val CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss")
internal val HOUR = DateTimeFormatter.ofPattern("HH:mm")
internal val SHORT_DATE = DateTimeFormatter.ofPattern("d MMM")
private val LONG_DATE = DateTimeFormatter.ofPattern("d MMM yyyy")

/**
 * The recorded side of a camera page: the camera's continuous timeline, positioned at [initialTime]. Swiping the video
 * moves to the next camera at the same moment ([onSwipeCamera]); [onGoLive] returns to the live view.
 */
@Composable
internal fun RecordedPlayer(
    connection: Connection,
    camera: String,
    data: LiveTimelineData,
    initialTime: Long,
    zoom: Float,
    onZoomChange: (Float) -> Unit,
    newAlert: Boolean,
    onClose: () -> Unit,
    onGoLive: () -> Unit,
    onSwipeCamera: (Int, Long) -> Unit,
) {
    val store = data.store
    when {
        // The days normally come from the live page already; this only shows while another camera's days load.
        !data.loaded -> BlackPageWithSpinner()
        store == null -> Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.no_recordings_for, camera))
            FilledTonalButton(onClick = onGoLive) { Text(stringResource(R.string.go_live)) }
            TextButton(onClick = onClose) { Text(stringResource(R.string.back)) }
        }
        else -> ContinuousPlayer(connection, camera, data.days, data.zone, store, initialTime, zoom, onZoomChange, newAlert, onClose, onGoLive, onSwipeCamera)
    }
}

/** A black page with a small spinner, shown while a video is about to start (instead of replacing the page). */
@Composable
internal fun BlackPageWithSpinner() {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = Color.White)
    }
}

/** Segments of the days around the one being watched, loaded on demand and dropped when far away. */
internal class SegmentStore(
    private val connection: Connection,
    private val camera: String,
    private val zone: ZoneId,
    private val available: Set<LocalDate>,
) {
    val byDay = mutableStateMapOf<LocalDate, List<RecordingSegment>>()
    var error by mutableStateOf<String?>(null)
    private val inFlight = mutableSetOf<LocalDate>()

    /** Returns once [day] is loaded (or known to be unavailable). */
    suspend fun ensure(day: LocalDate) {
        if (day !in available || byDay.containsKey(day)) return
        if (!inFlight.add(day)) {
            while (day in inFlight) delay(50)
            return
        }
        try {
            byDay[day] = connection.api.recordingSegments(camera, day.atStartOfDay(zone).toEpochSecond(), day.plusDays(1).atStartOfDay(zone).toEpochSecond())
            error = null
        } catch (e: ApiException) {
            error = Words.error(e)
        } finally {
            inFlight.remove(day)
        }
    }

    fun dropFarFrom(center: LocalDate) {
        byDay.keys.filter { abs(ChronoUnit.DAYS.between(center, it)) > KEEP_DAYS }.forEach { byDay.remove(it) }
    }
}

/**
 * One continuous timeline over every day the camera has recordings for. Only the days around the playhead are
 * loaded; scrolling towards a neighbouring day loads it. Playback runs in one-hour windows and carries on into the
 * next hour (and day) by itself.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContinuousPlayer(
    connection: Connection,
    camera: String,
    days: List<LocalDate>,
    zone: ZoneId,
    store: SegmentStore,
    initialTime: Long?,
    zoom: Float,
    onZoomChange: (Float) -> Unit,
    newAlert: Boolean,
    onClose: () -> Unit,
    onGoLive: () -> Unit,
    onSwipeCamera: (Int, Long) -> Unit,
) {
    // "Full screen" layout: the phone is turned sideways, or a portrait camera is shown full screen without turning it.
    val portraitFullscreen = LocalPortraitFullscreen.current
    val physicallyLandscape = isLandscape()
    val landscape = physicallyLandscape || portraitFullscreen.value
    FullscreenEffect(landscape)
    val availableDays = remember(days) { days.toSet() }
    val oldest = remember(days) { days.min() }
    val newest = remember(days) { days.max() }
    val rangeStart = remember(days) { oldest.atStartOfDay(zone).toEpochSecond() }
    val rangeEnd = remember(days) { newest.plusDays(1).atStartOfDay(zone).toEpochSecond() }
    val dayMarkers = remember(days) { Playback.dayStarts(oldest, newest, zone) }
    val scope = rememberCoroutineScope()
    val firstDay = remember(store) {
        val wanted = initialTime?.let { Instant.ofEpochSecond(it).atZone(zone).toLocalDate() } ?: newest
        if (wanted in availableDays) wanted else days.minByOrNull { abs(ChronoUnit.DAYS.between(it, wanted)) } ?: newest
    }
    // The first day must be loaded before playback can start at the right place; coming from the live page it
    // normally is already, so the player starts at once.
    var ready by remember(store) { mutableStateOf(store.byDay.containsKey(firstDay)) }
    var loadAttempt by remember(store) { mutableIntStateOf(0) }
    LaunchedEffect(store, loadAttempt) {
        store.ensure(firstDay)
        ready = true
    }
    if (!ready) {
        BlackPageWithSpinner()
        return
    }

    val segments by remember(store) { derivedStateOf { store.byDay.entries.sortedBy { it.key }.flatMap { it.value } } }
    val spans by remember(store) { derivedStateOf { store.byDay.entries.sortedBy { it.key }.flatMap { Playback.buildSpans(it.value) } } }
    if (segments.isEmpty()) {
        // Loading the first day failed (e.g. no connection): try again by itself, or on request.
        val reconnect = LocalReconnect.current
        val firstReconnect = remember { reconnect }
        LaunchedEffect(reconnect) {
            if (reconnect != firstReconnect) {
                ready = false
                loadAttempt++
            }
        }
        LaunchedEffect(store.error) {
            if (store.error != null) {
                delay(AUTO_RETRY_MS)
                ready = false
                loadAttempt++
            }
        }
        ErrorBox(store.error ?: stringResource(R.string.no_recordings)) {
            ready = false
            loadAttempt++
        }
        return
    }
    val latestSegments by rememberUpdatedState(segments)
    val firstPlay = remember(store) {
        initialTime?.let { Playback.snapToRecording(segments, it) } ?: maxOf(segments.first().start, segments.last().end - START_BEFORE_END_SECONDS)
    }
    var playStart by remember(store) { mutableLongStateOf(firstPlay) }
    var playhead by remember(store) { mutableLongStateOf(firstPlay) }
    var scrubTime by remember(store) { mutableStateOf<Long?>(null) }
    var error by remember(store) { mutableStateOf<String?>(null) }
    var playing by remember(store) { mutableStateOf(true) }
    var speed by remember { mutableFloatStateOf(1f) }
    var overlay by remember { mutableStateOf(true) }
    var interaction by remember { mutableLongStateOf(0L) }
    var restartKey by remember(store) { mutableIntStateOf(0) }
    var showDatePicker by remember { mutableStateOf(false) }
    val player = rememberPlayer(connection) { error = it }
    val orientation = rememberOrientationControl()
    BackHandler(enabled = portraitFullscreen.value) { portraitFullscreen.value = false }
    DisposableEffect(Unit) { onDispose { portraitFullscreen.value = false } }
    // Shape of this camera's video (16:9 until known), remembered per camera so the layout does not jump on a revisit.
    var aspect by remember(camera) { mutableFloatStateOf(connection.videoAspects["rec:$camera"] ?: DEFAULT_ASPECT) }
    DisposableEffect(player, camera) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    aspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                    connection.videoAspects["rec:$camera"] = aspect
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    val centerTime = scrubTime ?: playhead
    val centerDate = Instant.ofEpochSecond(centerTime).atZone(zone).toLocalDate()
    // Keep the neighbouring days loaded so scrolling across midnight never runs out of data.
    val reconnect = LocalReconnect.current
    LaunchedEffect(centerDate, reconnect) {
        for (d in listOf(centerDate, centerDate.minusDays(1), centerDate.plusDays(1))) store.ensure(d)
        store.dropFarFrom(centerDate)
    }

    // The speed stays set when playback moves on to another hour or a new position.
    LaunchedEffect(speed) { player.setPlaybackSpeed(speed) }
    LaunchedEffect(playStart, restartKey) {
        error = null
        player.play(connection.urls.vod(camera, playStart, minOf(playStart + WINDOW_SECONDS, Instant.now().epochSecond)))
    }
    // Follow the player position, and continue with the next hour when a window ends.
    LaunchedEffect(playStart, restartKey) {
        while (true) {
            if (player.playbackState == Player.STATE_ENDED) {
                val next = playStart + WINDOW_SECONDS
                val snapped = Playback.snapToRecording(latestSegments, next)
                if (next < Instant.now().epochSecond && snapped >= next) playStart = snapped
                return@LaunchedEffect
            }
            if (player.playbackState == Player.STATE_READY) {
                playhead = Playback.wallTime(latestSegments, playStart, player.currentPosition / 1000)
            }
            playing = player.playWhenReady
            delay(250)
        }
    }
    // The controls appear on a tap and disappear a few seconds after the last touch.
    // While the "back to live" hint is up the controls stay, so the hinted button does not fade away under it.
    val holdControls = hintShowing(Hint.BACK_TO_LIVE)
    LaunchedEffect(interaction, overlay, holdControls) {
        if (holdControls) overlay = true
        if (overlay && !holdControls) {
            delay(OVERLAY_HIDE_MS)
            if (scrubTime == null) overlay = false else interaction++
        }
    }

    // Playback that failed (e.g. the connection dropped) resumes by itself where it stopped.
    val firstReconnect = remember { reconnect }
    fun restartPlayback() {
        playStart = Playback.snapToRecording(latestSegments, playhead)
        restartKey++
    }
    LaunchedEffect(reconnect) { if (reconnect != firstReconnect && error != null) restartPlayback() }
    LaunchedEffect(error) {
        if (error != null) {
            delay(AUTO_RETRY_MS)
            restartPlayback()
        }
    }

    fun seekTo(target: Long) {
        val clamped = target.coerceIn(rangeStart, rangeEnd - 1)
        scope.launch {
            store.ensure(Instant.ofEpochSecond(clamped).atZone(zone).toLocalDate())
            scrubTime = null
            playStart = Playback.snapToRecording(latestSegments, clamped)
            playhead = playStart
            interaction++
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
        val position = Playback.skipPosition(player.currentPosition, player.duration, seconds * 1000)
        val open = player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING
        if (open && position != null) {
            // Inside what the player already has open: an instant seek.
            player.seekTo(position)
            playhead = Playback.wallTime(latestSegments, playStart, position / 1000)
            interaction++
        } else {
            seekTo(Playback.skipTarget(latestSegments, playhead, seconds))
        }
        skipped = seconds to ((skipped?.second ?: 0) + 1)
    }

    val zoomIndex = ZOOM_LEVELS.indexOf(zoom)
    val centerZoned = Instant.ofEpochSecond(centerTime).atZone(zone)
    val video: @Composable (Modifier, () -> Unit) -> Unit = { modifier, onTap ->
        ZoomBox(
            modifier, onTap, onSwipe = { direction: Int -> onSwipeCamera(direction, centerTime) },
            onDoubleTap = { forward -> skip(if (forward) SKIP_SECONDS else -SKIP_SECONDS) },
        ) {
            PlayerSurface(player, Modifier.fillMaxSize())
        }
    }
    val controls: @Composable () -> Unit = {
        scrubTime?.let { ScrubPreview(connection, camera, it, zone) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(Modifier.weight(1f)) {
                Text(centerZoned.format(CLOCK), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, softWrap = false)
                Text(centerZoned.format(SHORT_DATE), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilledTonalButton(
                onClick = { speed = SPEEDS[(SPEEDS.indexOf(speed) + 1) % SPEEDS.size]; interaction++ },
                modifier = Modifier.defaultMinSize(minWidth = 52.dp), contentPadding = BUTTON_PADDING,
            ) { Text("${speed.toInt()}x", fontWeight = FontWeight.SemiBold) }
            IconButton(enabled = zoomIndex > 0, onClick = { onZoomChange(ZOOM_LEVELS[zoomIndex - 1]); interaction++ }) { Icon(Icons.Remove, contentDescription = stringResource(R.string.zoom_out)) }
            IconButton(enabled = zoomIndex < ZOOM_LEVELS.lastIndex, onClick = { onZoomChange(ZOOM_LEVELS[zoomIndex + 1]); interaction++ }) { Icon(Icons.Add, contentDescription = stringResource(R.string.zoom_in)) }
        }
        Timeline(
            rangeStart, rangeEnd, spans, centerTime, zoom, dayMarkers,
            timeLabel = { time, withSeconds -> Instant.ofEpochSecond(time).atZone(zone).format(if (withSeconds) CLOCK else HOUR) },
            dateLabel = { time -> Instant.ofEpochSecond(time).atZone(zone).format(SHORT_DATE) },
            onScrub = { scrubTime = it; interaction++ },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            onSeek = { seekTo(it) },
        )
    }
    val errorText: @Composable () -> Unit = {
        (error ?: store.error)?.let { Text(stringResource(R.string.video_unavailable, it), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) }
    }

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = centerDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) =
                    Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate() in availableDays
            },
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { millis ->
                        // Jump to the chosen day at the same time of day as now.
                        val day = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        seekTo(day.atTime(centerZoned.toLocalTime()).atZone(zone).toEpochSecond())
                    }
                    showDatePicker = false
                }) { Text(stringResource(R.string.go_to_date)) }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(state = pickerState) }
    }

    // One layout for every orientation, the same as the live page: the video fills the screen and the controls float
    // over it, shown by a tap and hidden again after a few seconds.
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        video(Modifier.fillMaxSize()) { overlay = !overlay; interaction++ }
        Column(Modifier.align(Alignment.TopCenter).padding(top = 72.dp)) { errorText() }
        skipped?.let { (seconds, _) ->
            Text(
                "${if (seconds > 0) "+" else "−"}${abs(seconds)} s",
                style = MaterialTheme.typography.titleLarge, color = Color.White,
                modifier = Modifier.align(if (seconds > 0) Alignment.CenterEnd else Alignment.CenterStart).padding(horizontal = 32.dp)
                    .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        AnimatedVisibility(visible = overlay, enter = fadeIn(tween(OVERLAY_FADE_MS)), exit = fadeOut(tween(OVERLAY_FADE_MS))) {
          Box(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconButton(onClick = onClose) { Icon(Icons.ArrowBack, contentDescription = stringResource(R.string.back), tint = Color.White) }
                // The name gives way first: the buttons must stay on the screen.
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(camera, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (newAlert) NewPill()
                }
                GoLiveButton(onGoLive, Modifier.hintTarget(Hint.BACK_TO_LIVE))
                FilledTonalButton(onClick = { showDatePicker = true; interaction++ }, contentPadding = PaddingValues(horizontal = 12.dp)) {
                    Text(centerDate.format(SHORT_DATE))
                }
                FullscreenButton(exit = landscape, onClick = {
                    when {
                        landscape -> {
                            portraitFullscreen.value = false
                            if (physicallyLandscape) orientation.exitFullscreen()
                        }
                        // A portrait camera goes full screen as it is; turning the phone would only make its picture smaller.
                        aspect < 1f -> portraitFullscreen.value = true
                        else -> orientation.enterFullscreen()
                    }
                    interaction++
                })
            }
            // Back, play/pause and forward sit in the middle of the picture.
            Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                FilledTonalButton(onClick = { skip(-SKIP_SECONDS) }) { Text("−${SKIP_SECONDS}s", fontWeight = FontWeight.SemiBold) }
                FilledTonalIconButton(onClick = { player.playWhenReady = !player.playWhenReady; playing = player.playWhenReady; interaction++ }, modifier = Modifier.size(56.dp)) {
                    Icon(if (playing) Icons.Pause else Icons.PlayArrow, contentDescription = stringResource(if (playing) R.string.pause else R.string.play))
                }
                FilledTonalButton(onClick = { skip(SKIP_SECONDS) }) { Text("+${SKIP_SECONDS}s", fontWeight = FontWeight.SemiBold) }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(MaterialTheme.colorScheme.background.copy(alpha = 0.85f))) { controls() }
          }
        }
    }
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

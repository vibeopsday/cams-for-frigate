package app.cams.client.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cams.client.R
import app.cams.client.data.Connection
import app.cams.client.domain.CameraLayout
import app.cams.client.domain.CameraLoop
import app.cams.client.domain.Hint
import app.cams.client.domain.HintPlace
import app.cams.client.domain.RecordedHours
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onStart
import java.time.Instant
import kotlin.math.ceil

internal val ZOOM_LEVELS = listOf(24f, 48f, 96f, 192f, 384f, 768f, 1536f, 3072f, 6144f, 12288f)
private const val DEFAULT_ZOOM = 192f
private const val RECORDINGS_DEFER_MS = 1500L
private const val OVERLAY_HIDE_MS = 4000L
private const val OVERLAY_FADE_MS = 150
private const val PICTURE_FADE_MS = 200
private const val DETAILS_DELAY_MS = 300L

/** Zoomed far out, the hours further away than this stay plain. */
private const val MAX_DETAILED_HOURS = 12
private const val SLIDE_MS = 450

/** The old picture waits this long for the new one; an old moment must not pass for the present for longer. */
private const val HOLD_MS = 3000L

/**
 * One page per camera that joins the live view and its recordings. It opens live (or on a recording, when given a
 * time); the timeline under the video ends at "now", so dragging it back leaves the live picture for the recordings
 * of the same camera, and the Live button comes back. Swiping the video changes the camera and keeps the mode and
 * the moment being watched.
 *
 * The header, the buttons and the timeline are drawn once for both. Between live and recorded only the picture is
 * replaced, and the old one stays until the new one has its first frame.
 *
 * On an upright phone a landscape camera has its picture on top and the controls under it, always shown. Otherwise the
 * picture fills the screen and a tap shows the controls over it for a few seconds.
 */
@Composable
fun CameraScreen(connection: Connection, cameras: List<String>, startIndex: Int, startTime: Long?, newAlert: Boolean, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val fullscreen = rememberFullscreen()
    val hints = LocalHints.current
    var index by remember { mutableIntStateOf(startIndex.coerceIn(0, cameras.lastIndex)) }
    // During a swipe between live pictures: the camera nearest to the middle. The header follows it.
    var shownIndex by remember { mutableIntStateOf(index) }
    var zoom by remember { mutableFloatStateOf(DEFAULT_ZOOM) }
    val playback = remember { CameraPlayback(startTime, Instant.now().epochSecond) }
    val live = playback.live
    ReportHintPlace(if (live) HintPlace.CAMERA_LIVE else HintPlace.CAMERA_RECORDING, cameras.size)
    // In the live view the recordings are loaded a moment later, in the background, so the live picture starts first.
    val timelineData = rememberLiveTimelineData(connection, cameras[index], deferMs = if (live) RECORDINGS_DEFER_MS else 0L)
    val streams = rememberLiveStreams(connection, cameras)
    // Preloading uses three streams at once, so it is automatic: on over Wi-Fi/Ethernet, off on mobile data.
    val onWifi by rememberOnWifi()

    // Which pictures exist. Both do for a moment after a change, the recorded one above the live one.
    var liveOn by remember { mutableStateOf(live) }
    var recordedOn by remember { mutableStateOf(!live) }
    var liveReady by remember { mutableStateOf(false) }
    var recordedReady by remember { mutableStateOf(false) }
    LaunchedEffect(live, liveReady, recordedReady) {
        if (live) {
            liveOn = true
            if (liveReady) recordedOn = false
        } else {
            recordedOn = true
            if (recordedReady) liveOn = false
        }
    }
    LaunchedEffect(live) {
        delay(HOLD_MS)
        if (live) recordedOn = false else liveOn = false
    }

    val resumed by rememberResumed()
    LaunchedEffect(resumed, live) {
        while (resumed && live) {
            playback.now = Instant.now().epochSecond
            delay(1000)
        }
    }
    LaunchedEffect(live) {
        if (live && playback.slide != 0L) animate(playback.slide.toFloat(), 0f, animationSpec = tween(SLIDE_MS)) { value, _ -> playback.slide = value.toLong() }
    }

    // What was recorded in the hours on screen is loaded as they come, the nearest first.
    val centerDate by remember(timelineData.zone) { derivedStateOf { Instant.ofEpochSecond(playback.center).atZone(timelineData.zone).toLocalDate() } }
    val reconnect = LocalReconnect.current
    val centerHour by remember { derivedStateOf { playback.center / RecordedHours.HOUR_SECONDS } }
    val width = LocalConfiguration.current.screenWidthDp
    LaunchedEffect(timelineData.store, centerHour, zoom, reconnect) {
        // Not while the timeline is moving fast through the hours.
        delay(DETAILS_DELAY_MS)
        val visible = ceil(width / zoom / 2).toInt()
        timelineData.store?.loadNear(playback.center, reach = visible.coerceIn(1, MAX_DETAILED_HOURS))
    }

    var overlay by remember { mutableStateOf(true) }
    // Touches are reported through a flow, not through state, so that dragging the timeline does not recompose the page.
    val interactions = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST) }
    val interact = remember { { interactions.tryEmit(Unit); Unit } }
    // The controls appear on a tap and disappear a few seconds after the last touch, but not under a finger that holds
    // the timeline, nor while a hint points at one of them.
    val holdControls by rememberUpdatedState(hintShowing(Hint.DRAG_TIMELINE) || hintShowing(Hint.BACK_TO_LIVE))
    LaunchedEffect(Unit) {
        interactions.onStart { emit(Unit) }.collectLatest {
            overlay = true
            delay(OVERLAY_HIDE_MS)
            if (!holdControls && playback.scrub == null) overlay = false
        }
    }
    LaunchedEffect(holdControls, live, shownIndex) { interact() }
    val onTap = { if (overlay) overlay = false else interact() }

    val open = { time: Long ->
        if (playback.live) hints?.markSeen(Hint.DRAG_TIMELINE)
        shownIndex = index
        playback.open(time)
    }
    var showDatePicker by remember { mutableStateOf(false) }
    if (showDatePicker) {
        RecordingDatePicker(timelineData.days, timelineData.zone, playback.center, onPick = { open(it); interact() }, onDismiss = { showDatePicker = false })
    }

    val camera = cameras[shownIndex]
    var resolution by remember { mutableStateOf<String?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val layoutOf = { name: String -> CameraLayout.of(maxWidth.value, maxHeight.value, connection.cameraShape(name), fullscreen.active) }
        val layout = layoutOf(camera)
        if (layout.controlsUnderPicture) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        Box(Modifier.fillMaxSize().hintTarget(Hint.SWIPE_CAMERAS)) {
            if (liveOn) {
                LivePicture(
                    connection, cameras, index, streams,
                    // Not while the recorded picture has a decoder too: phones have only a few.
                    preload = onWifi && live && !recordedOn,
                    layoutOf = layoutOf,
                    onCurrent = { if (playback.live) shownIndex = it },
                    onSettled = {
                        if (playback.live && it != index) {
                            hints?.markSeen(Hint.SWIPE_CAMERAS)
                            index = it
                        }
                    },
                    onTap = onTap, onResolution = { resolution = it }, onReady = { liveReady = it },
                )
            }
            AnimatedVisibility(visible = recordedOn, enter = EnterTransition.None, exit = fadeOut(tween(PICTURE_FADE_MS))) {
                key(index) {
                    RecordedPicture(
                        connection, cameras[index], timelineData, playback, active = live.not(), overLive = liveOn && !live, layout = layoutOf(cameras[index]),
                        onTap = onTap,
                        onSwipe = { direction ->
                            if (playback.live) {
                                // Only its last frame is still here: let the live picture take over.
                                recordedOn = false
                            } else if (cameras.size > 1) {
                                hints?.markSeen(Hint.SWIPE_CAMERAS)
                                liveOn = false
                                index = CameraLoop.camera(index + direction, cameras.size)
                                shownIndex = index
                                playback.open(playback.center)
                            }
                        },
                        onReady = { recordedReady = it },
                    )
                }
            }
        }
        AnimatedVisibility(visible = overlay || layout.controlsUnderPicture, enter = fadeIn(tween(OVERLAY_FADE_MS)), exit = fadeOut(tween(OVERLAY_FADE_MS))) {
            Box(Modifier.fillMaxSize()) {
                Row(Modifier.cameraHeader(layout), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(onClick = onClose) { Icon(Icons.ArrowBack, contentDescription = stringResource(R.string.back), tint = Color.White) }
                    // The name gives way first: the buttons must stay on the screen.
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(camera, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        // Said of the alert that was opened, so not after moving to another camera.
                        if (newAlert && !live && index == startIndex) NewPill()
                    }
                    Swap(live) { isLive ->
                        if (!isLive) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                GoLiveButton({ hints?.markSeen(Hint.BACK_TO_LIVE); playback.goLive(Instant.now().epochSecond) }, Modifier.hintTarget(Hint.BACK_TO_LIVE))
                                FilledTonalButton(onClick = { showDatePicker = true; interact() }, enabled = timelineData.days.isNotEmpty(), contentPadding = PaddingValues(horizontal = 12.dp)) {
                                    Text(centerDate.format(SHORT_DATE))
                                }
                            }
                        } else if (cameras.size > 1) {
                            Box(Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 10.dp, vertical = 4.dp)) {
                                Text("${shownIndex + 1} / ${cameras.size}", style = MaterialTheme.typography.labelMedium, color = Color.White)
                            }
                        }
                    }
                    FullscreenButton(exit = fullscreen.active, onClick = {
                        fullscreen.toggle(portraitCamera = connection.cameraShape(camera) < 1f)
                        interact()
                    })
                }
                // Back, play/pause and forward: above the time row, or in the middle of the picture.
                val buttonsPlace = if (layout.buttonsAboveTimeline) Modifier.align(Alignment.BottomCenter).padding(bottom = layout.controlsTop.dp).fillMaxWidth().height(CameraLayout.BUTTONS.dp)
                else Modifier.align(Alignment.Center)
                AnimatedVisibility(visible = !live, modifier = buttonsPlace, enter = fadeIn(tween(PICTURE_FADE_MS)), exit = fadeOut(tween(PICTURE_FADE_MS))) {
                    PlayButtons(playback, interact)
                }
                TimelinePanel(
                    connection, camera, timelineData, playback, zoom, onZoomChange = { zoom = it },
                    onOpen = open, onInteract = interact,
                    resolution = resolution, stream = streams.choice(camera), onNextStream = { streams.next(camera); interact() },
                    timelineHeight = layout.timelineHeight,
                    modifier = Modifier.align(Alignment.BottomCenter).cameraControls(layout).hintTarget(Hint.DRAG_TIMELINE),
                )
            }
        }
    }
}

@Composable
private fun PlayButtons(playback: CameraPlayback, onInteract: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally)) {
        FilledTonalButton(onClick = { playback.onSkip(-SKIP_SECONDS); onInteract() }) { Text("−${SKIP_SECONDS}s", fontWeight = FontWeight.SemiBold) }
        FilledTonalIconButton(onClick = { playback.onTogglePlay(); onInteract() }, modifier = Modifier.size(56.dp)) {
            Icon(if (playback.playing) Icons.Pause else Icons.PlayArrow, contentDescription = stringResource(if (playback.playing) R.string.pause else R.string.play))
        }
        FilledTonalButton(onClick = { playback.onSkip(SKIP_SECONDS); onInteract() }) { Text("+${SKIP_SECONDS}s", fontWeight = FontWeight.SemiBold) }
    }
}

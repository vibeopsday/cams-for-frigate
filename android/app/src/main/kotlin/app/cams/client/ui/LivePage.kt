package app.cams.client.ui

import androidx.compose.runtime.rememberUpdatedState
import app.cams.client.domain.Hint
import app.cams.client.R
import androidx.compose.ui.res.stringResource
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import app.cams.client.data.ApiException
import app.cams.client.data.Connection
import app.cams.client.domain.LiveStream
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.delay
import kotlin.math.abs

private const val OVERLAY_HIDE_MS = 3000L
private const val OVERLAY_FADE_MS = 150
private const val SNAPSHOT_HEIGHT = 720
private const val DEFAULT_ASPECT = 16f / 9f
private const val AUTO_RETRY_MS = 5_000L
private const val ACTIVE_START_DELAY_MS = 100L
private const val PRELOAD_START_DELAY_MS = 500L
private val TIMELINE_PANEL_HEIGHT = 170.dp

/**
 * Full-screen live view. Swipe left/right to change camera, pinch to zoom.
 * In landscape the system bars and the top bar are hidden; tap the video to show them for a moment.
 */
@Composable
internal fun LivePage(
    connection: Connection,
    cameras: List<String>,
    startIndex: Int,
    timelineData: LiveTimelineData,
    zoom: Float,
    onZoomChange: (Float) -> Unit,
    onIndexChange: (Int) -> Unit,
    onPlayRecorded: (Long) -> Unit,
    onClose: () -> Unit,
) {
    // Full screen: phone turned sideways, or (for a portrait camera) the bars hidden without turning the phone.
    val physicallyLandscape = isLandscape()
    var immersive by remember { mutableStateOf(false) }
    val landscape = physicallyLandscape || immersive
    BackHandler(enabled = immersive) { immersive = false }
    FullscreenEffect(landscape)
    val orientation = rememberOrientationControl()
    val pager = rememberPagerState(initialPage = startIndex) { cameras.size }
    // Preloading uses three streams at once, so it is automatic: on over Wi-Fi/Ethernet, off on mobile data.
    val preloadNeighbours by rememberOnWifi()
    val streams by loadAsState(Unit) {
        val configured = connection.api.liveStreams()
        val all = try { connection.api.go2rtcStreams() } catch (_: ApiException) { emptyList() }
        // Besides the configured live streams, offer other go2rtc streams named after the camera (e.g. Cam02_main).
        cameras.associateWith { camera ->
            val own = configured[camera].orEmpty()
            own + all.filter { name -> name.startsWith(camera, ignoreCase = true) && own.none { it.src == name } }
                .map { LiveStream(it, it) }
        }
    }
    val streamsByCamera = (streams as? Loaded.Ok)?.value.orEmpty()
    var overlay by remember { mutableStateOf(true) }
    // Touches are reported through a flow, not through state, so that dragging the timeline does not recompose the page.
    val interactions = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST) }
    val interact = remember { { interactions.tryEmit(Unit); Unit } }
    // The controls (top bar, timeline, stream chips) appear on a tap and disappear a few seconds after the last touch.
    // While the timeline hint is up the controls stay, so the hinted timeline does not fade away under it.
    val holdControls by rememberUpdatedState(hintShowing(Hint.DRAG_TIMELINE))
    LaunchedEffect(Unit) {
        interactions.onStart { emit(Unit) }.collectLatest {
            overlay = true
            delay(OVERLAY_HIDE_MS)
            if (!holdControls) overlay = false
        }
    }
    LaunchedEffect(holdControls) { if (holdControls) overlay = true }
    LaunchedEffect(pager.currentPage) { interact() }


    // The camera page keeps track of which camera is shown, so recordings open on the same one.
    LaunchedEffect(pager.settledPage) { onIndexChange(pager.settledPage) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // Neighbouring cameras' snapshots are loaded ahead so a swipe never shows an empty page.
        LaunchedEffect(pager.settledPage) {
            for (i in (pager.settledPage - 1)..(pager.settledPage + 1)) {
                cameras.getOrNull(i)?.let { connection.loadBitmap(connection.urls.latestJpg(it, SNAPSHOT_HEIGHT)) }
            }
        }
        HorizontalPager(pager, Modifier.fillMaxSize().hintTarget(Hint.SWIPE_CAMERAS), beyondViewportPageCount = 1) { page ->
            LiveVideo(
                connection, cameras[page], streamsByCamera[cameras[page]].orEmpty(),
                active = page == pager.settledPage, preload = preloadNeighbours && abs(page - pager.settledPage) <= 1, showInfo = overlay,
                bottomInset = if (overlay) TIMELINE_PANEL_HEIGHT else 0.dp,
                onTap = { if (overlay) overlay = false else interact() },
                onInteract = interact,
            )
        }
        AnimatedVisibility(visible = overlay, enter = fadeIn(tween(OVERLAY_FADE_MS)), exit = fadeOut(tween(OVERLAY_FADE_MS))) {
          Box(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                IconButton(onClick = onClose) { Icon(Icons.ArrowBack, contentDescription = stringResource(R.string.back), tint = Color.White) }
                Text(cameras[pager.currentPage], style = MaterialTheme.typography.titleMedium, color = Color.White)
                Spacer(Modifier.weight(1f))
                if (cameras.size > 1) {
                    Box(Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 10.dp, vertical = 4.dp)) {
                        Text("${pager.currentPage + 1} / ${cameras.size}", style = MaterialTheme.typography.labelMedium, color = Color.White)
                    }
                }
                FullscreenButton(exit = landscape, onClick = {
                    val portraitCamera = connection.cameraShape(cameras[pager.currentPage]) < 1f
                    when {
                        landscape -> {
                            immersive = false
                            if (physicallyLandscape) orientation.exitFullscreen()
                        }
                        portraitCamera -> immersive = true
                        else -> orientation.enterFullscreen()
                    }
                    interact()
                })
            }
            // The timeline ends at "now": dragging it back opens the recordings of this camera at that moment.
            LiveTimelinePanel(
                connection, cameras[pager.currentPage], timelineData, zoom, onZoomChange,
                onSeek = onPlayRecorded, onInteract = interact,
                modifier = Modifier.align(Alignment.BottomCenter).hintTarget(Hint.DRAG_TIMELINE),
            )
          }
        }
    }
}

@Composable
private fun LiveVideo(
    connection: Connection,
    camera: String,
    streams: List<LiveStream>,
    active: Boolean,
    preload: Boolean,
    showInfo: Boolean,
    bottomInset: Dp,
    onTap: () -> Unit,
    onInteract: () -> Unit,
) {
    // Frigate lets a camera offer several go2rtc streams (e.g. main and sub); without any, the stream is named like the camera.
    val options = streams.ifEmpty { listOf(LiveStream(camera, camera)) }
    var selected by remember(camera) { mutableIntStateOf(0) }
    val stream = options[selected.coerceIn(options.indices)]
    // Keyed by the stream's name, not by the object: when the stream list arrives the label changes ("Main"), and
    // that must not restart a player that is already starting.
    var error by remember(camera, stream.src) { mutableStateOf<String?>(null) }
    var attempt by remember(camera, stream.src) { mutableIntStateOf(0) }
    // These reset whenever the page stops being the active one, so coming back to a camera shows its snapshot
    // right away instead of an empty page while the video restarts.
    // The camera being watched and its direct neighbours play; the neighbours are muted and hidden off-screen, so that
    // swiping to them shows live video at full quality immediately instead of waiting for a stream to open.
    // Nothing plays while the app is in the background: the stream would only use data and battery and go stale; it
    // starts afresh when the app comes back.
    val resumed by rememberResumed()
    val play = (active || preload) && resumed
    var videoVisible by remember(camera, stream.src, attempt, play) { mutableStateOf(false) }
    var resolution by remember(camera, stream.src, attempt, play) { mutableStateOf<String?>(null) }
    var started by remember(camera, stream.src, attempt, play) { mutableStateOf(false) }
    // Players start a moment after the screen settles so creating them does not stutter animations; neighbours
    // start after the visible camera.
    LaunchedEffect(camera, stream.src, attempt, play) {
        if (play) {
            delay(if (active) ACTIVE_START_DELAY_MS else PRELOAD_START_DELAY_MS)
            started = true
        }
    }
    // When the app comes back to the foreground or a network returns, restart streams that stopped meanwhile; a failed
    // stream is also retried by itself after a few seconds (not when the phone simply cannot decode it).
    val reconnect = LocalReconnect.current
    val firstReconnect = remember { reconnect }
    LaunchedEffect(reconnect) {
        if (reconnect != firstReconnect) {
            error = null
            attempt++
        }
    }
    LaunchedEffect(error) {
        val message = error
        if (message != null && !message.contains("DECODER_INIT_FAILED")) {
            delay(AUTO_RETRY_MS)
            error = null
            attempt++
        }
    }
    // A neighbour may have failed while hidden (e.g. too many decoders); try again once it becomes the visible one.
    LaunchedEffect(active) {
        if (active && error != null) {
            error = null
            attempt++
        }
    }
    // The placeholder uses the video's own aspect ratio (16:9 until known) so nothing resizes when the video starts.
    var aspect by remember(camera, stream.src) { mutableFloatStateOf(connection.videoAspects[stream.src] ?: DEFAULT_ASPECT) }
    // Until the real shape is known the snapshot keeps its own proportions instead of being forced to 16:9.
    var aspectKnown by remember(camera, stream.src) { mutableStateOf(connection.videoAspects[stream.src] != null) }
    val snapshot = connection.urls.latestJpg(camera, SNAPSHOT_HEIGHT)

    Box(Modifier.fillMaxSize()) {
        ZoomBox(Modifier.fillMaxSize(), onTap = onTap) {
            // The snapshot is only a placeholder: it is removed at the first video frame, otherwise it would show beside the video.
            // The snapshot stays fully visible until the video has finished fading in over it, then it is removed.
            if (!(videoVisible && play)) {
                // If the video fails, the snapshot keeps refreshing so the camera can still be watched.
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (aspectKnown) {
                        AuthImage(
                            connection, snapshot, Modifier.aspectRatio(aspect),
                            refreshMs = if (error != null) 1000L else null, contentScale = ContentScale.FillBounds, background = Color.Black,
                        )
                    } else {
                        AuthImage(
                            connection, snapshot, Modifier.fillMaxSize(),
                            refreshMs = if (error != null) 1000L else null, contentScale = ContentScale.Fit, background = Color.Black,
                        )
                    }
                }
            }
            if (play && started && error == null) {
                key(attempt, stream.src) {
                    val listener = remember {
                        object : Player.Listener {
                            override fun onPlaybackStateChanged(playbackState: Int) {
                                // The server closed the stream (e.g. the connection dropped): treated like an error, so it restarts.
                                if (playbackState == Player.STATE_ENDED) error = "STREAM_ENDED"
                            }

                            override fun onVideoSizeChanged(videoSize: VideoSize) {
                                if (videoSize.width > 0 && videoSize.height > 0) {
                                    resolution = "${videoSize.width}x${videoSize.height}"
                                    aspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                                    connection.videoAspects[stream.src] = aspect
                                    aspectKnown = true
                                }
                            }
                        }
                    }
                    val player = rememberPlayer(connection, listener, live = true) { error = it }
                    LaunchedEffect(player, active) { player.volume = if (active) 1f else 0f }
                    LaunchedEffect(stream.src, attempt) { player.playLive(connection, connection.urls.liveMse(stream.src)) }
                    PlayerSurface(player, Modifier.fillMaxSize(), onVisible = { videoVisible = true })
                }
            }
        }
        if (active && showInfo) {
            Column(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp + bottomInset).clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(10.dp)) {
                if (options.size > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        options.forEachIndexed { i, option ->
                            FilterChip(i == selected, { selected = i; onInteract() }, { Text(option.label) })
                        }
                    }
                }
                Text(
                    listOfNotNull(stream.src, resolution).joinToString("  "),
                    style = MaterialTheme.typography.bodySmall, color = Color.White,
                )
            }
        }
        error?.let {
            Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Bottom) {
                Text(stringResource(R.string.live_unavailable, it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                if (it.contains("DECODER_INIT_FAILED")) {
                    Text(
                        stringResource(R.string.decoder_failed),
                        style = MaterialTheme.typography.bodySmall, color = Color.White, modifier = Modifier.padding(top = 4.dp),
                    )
                }
                Button(onClick = { error = null; attempt++ }, modifier = Modifier.padding(top = 8.dp)) { Text(stringResource(R.string.retry)) }
            }
        }
    }
}

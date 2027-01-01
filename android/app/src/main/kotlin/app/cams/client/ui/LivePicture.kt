package app.cams.client.ui

import app.cams.client.domain.CameraLayout
import app.cams.client.domain.CameraLoop
import app.cams.client.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import app.cams.client.data.ApiException
import app.cams.client.data.Connection
import app.cams.client.domain.LiveStream
import kotlinx.coroutines.delay
import kotlin.math.abs

private const val SNAPSHOT_HEIGHT = 720
private const val DEFAULT_ASPECT = 16f / 9f
private const val AUTO_RETRY_MS = 5_000L
private const val ACTIVE_START_DELAY_MS = 100L
private const val PRELOAD_START_DELAY_MS = 500L

/** The live streams each camera offers and the one chosen; kept by the camera's page, so the choice stays after a look at the recordings. */
@Stable
internal class LiveStreams(private val byCamera: State<Loaded<Map<String, List<LiveStream>>>>) {
    private val chosen = mutableStateMapOf<String, Int>()

    /** Frigate lets a camera offer several go2rtc streams (e.g. main and sub); without any, the stream is named like the camera. */
    private fun of(camera: String): List<LiveStream> =
        (byCamera.value as? Loaded.Ok)?.value?.get(camera).orEmpty().ifEmpty { listOf(LiveStream(camera, camera)) }

    fun current(camera: String): LiveStream = of(camera).let { it[(chosen[camera] ?: 0).coerceIn(it.indices)] }

    /** The name for the stream button, or null when there is nothing to choose. */
    fun choice(camera: String): String? = current(camera).label.takeIf { of(camera).size > 1 }

    fun next(camera: String) {
        val streams = of(camera)
        chosen[camera] = (streams.indexOf(current(camera)) + 1) % streams.size
    }
}

@Composable
internal fun rememberLiveStreams(connection: Connection, cameras: List<String>): LiveStreams {
    val streams = loadAsState(Unit) {
        val configured = connection.api.liveStreams()
        val all = try { connection.api.go2rtcStreams() } catch (_: ApiException) { emptyList() }
        // Besides the configured live streams, offer other go2rtc streams named after the camera (e.g. Cam02_main).
        cameras.associateWith { camera ->
            val own = configured[camera].orEmpty()
            own + all.filter { name -> name.startsWith(camera, ignoreCase = true) && own.none { it.src == name } }
                .map { LiveStream(it, it) }
        }
    }
    return remember { LiveStreams(streams) }
}

/**
 * The live pictures, one per camera. Swipe left/right to change camera (after the last comes the first), pinch to zoom.
 * [onCurrent] is the camera nearest to the middle during a swipe, [onSettled] the one it stopped at. [onReady] tells
 * whether there is something to look at: moving video, or the reason why there is none.
 */
@Composable
internal fun LivePicture(
    connection: Connection,
    cameras: List<String>,
    startIndex: Int,
    streams: LiveStreams,
    preload: Boolean,
    layoutOf: (String) -> CameraLayout,
    onCurrent: (Int) -> Unit,
    onSettled: (Int) -> Unit,
    onTap: () -> Unit,
    onResolution: (String?) -> Unit,
    onReady: (Boolean) -> Unit,
) {
    val pager = rememberPagerState(initialPage = CameraLoop.startPage(startIndex, cameras.size)) { CameraLoop.pages(cameras.size) }
    val cameraAt = { page: Int -> cameras[CameraLoop.camera(page, cameras.size)] }
    LaunchedEffect(pager.currentPage) { onCurrent(CameraLoop.camera(pager.currentPage, cameras.size)) }
    LaunchedEffect(pager.settledPage) { onSettled(CameraLoop.camera(pager.settledPage, cameras.size)) }
    DisposableEffect(Unit) { onDispose { onReady(false) } }
    // Neighbouring cameras' snapshots are loaded ahead so a swipe never shows an empty page.
    LaunchedEffect(pager.settledPage) {
        for (i in (pager.settledPage - 1)..(pager.settledPage + 1)) {
            connection.loadBitmap(connection.urls.latestJpg(cameraAt(i), SNAPSHOT_HEIGHT))
        }
    }
    HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
        LiveVideo(
            connection, cameraAt(page), streams.current(cameraAt(page)),
            active = page == pager.settledPage, preload = preload && abs(page - pager.settledPage) <= 1,
            layout = layoutOf(cameraAt(page)), onTap = onTap, onResolution = onResolution, onReady = onReady,
        )
    }
}

@Composable
private fun LiveVideo(
    connection: Connection,
    camera: String,
    stream: LiveStream,
    active: Boolean,
    preload: Boolean,
    layout: CameraLayout,
    onTap: () -> Unit,
    onResolution: (String?) -> Unit,
    onReady: (Boolean) -> Unit,
) {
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
    LaunchedEffect(active, resolution) { if (active) onResolution(resolution) }
    LaunchedEffect(active, videoVisible, error) { if (active) onReady(videoVisible || error != null) }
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

    Box(if (layout.controlsUnderPicture) Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background) else Modifier.fillMaxSize()) {
        ZoomBox(Modifier.cameraTouchArea(layout), layout.picture?.dp, onTap = onTap) {
            Box(Modifier.fillMaxSize().background(Color.Black))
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
        error?.let {
          Box(Modifier.cameraPicture(layout)) {
            Column(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (layout.controlsUnderPicture) 0.55f else 0f)).padding(if (layout.controlsUnderPicture) 12.dp else 24.dp), verticalArrangement = Arrangement.Bottom) {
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
}

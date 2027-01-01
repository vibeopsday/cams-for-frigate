package app.cams.client.ui

import android.view.LayoutInflater
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.remember
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.ui.PlayerView
import app.cams.client.R
import app.cams.client.data.AppLog
import app.cams.client.data.Connection
import app.cams.client.data.WebSocketDataSource

private const val LIVE_MIN_BUFFER_MS = 1000
private const val LIVE_MAX_BUFFER_MS = 3000
private const val LIVE_START_BUFFER_MS = 400
private const val LIVE_REBUFFER_MS = 1000

/** Watched video kept in memory, so that going back a little needs no download. */
private const val RECORDED_BACK_BUFFER_MS = 30_000

/** An ExoPlayer that uses the authenticated HTTP client and is released when it leaves the screen. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun rememberPlayer(connection: Connection, listener: Player.Listener? = null, live: Boolean = false, onError: (String) -> Unit): ExoPlayer {
    val context = LocalContext.current
    val player = remember {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(connection.http)))
            .apply {
                // The default waits for 2.5 s of video before the first frame. A live picture should start as soon as a
                // little is there, and stay close to real time.
                if (live) {
                    setLoadControl(
                        DefaultLoadControl.Builder()
                            .setBufferDurationsMs(LIVE_MIN_BUFFER_MS, LIVE_MAX_BUFFER_MS, LIVE_START_BUFFER_MS, LIVE_REBUFFER_MS)
                            .build(),
                    )
                } else {
                    setLoadControl(DefaultLoadControl.Builder().setBackBuffer(RECORDED_BACK_BUFFER_MS, true).build())
                }
            }
            .build().apply {
                listener?.let { addListener(it) }
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        AppLog.add("${if (live) "Live" else "Recorded"} video, ${error.errorCodeName}", error)
                        onError(error.errorCodeName + (error.cause?.message?.let { ": $it" } ?: ""))
                    }
                })
            }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    // In the background the video is paused (it would only use data and battery), and it goes on where it was when
    // the app is in front again, if it was playing.
    val view = LocalView.current
    val owner = remember(view) { view.context.findActivity() as? LifecycleOwner }
    DisposableEffect(owner, player) {
        if (owner == null) return@DisposableEffect onDispose { }
        var resumeOnStart = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    resumeOnStart = player.playWhenReady
                    player.pause()
                }
                Lifecycle.Event.ON_START -> if (resumeOnStart) player.play()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return player
}

fun ExoPlayer.play(url: String) {
    setMediaItem(MediaItem.fromUri(url))
    prepare()
    playWhenReady = true
}

/** Plays Frigate's live MSE WebSocket as a fragmented MP4 stream. */
@androidx.annotation.OptIn(UnstableApi::class)
fun ExoPlayer.playLive(connection: Connection, url: String) {
    val source = ProgressiveMediaSource.Factory(
        DataSource.Factory { WebSocketDataSource(connection.http) },
        ExtractorsFactory { arrayOf<Extractor>(FragmentedMp4Extractor()) },
    ).createMediaSource(MediaItem.fromUri(url))
    setMediaSource(source)
    prepare()
    playWhenReady = true
}

/**
 * The video surface. It starts invisible: when playback starts, the first frame can be drawn while the surface still
 * has its initial full-size layout and only a frame later is resized to the video's aspect ratio, which shows as a
 * one-frame stretched flash. The surface is revealed a few frames after both the size and the first frame are known.
 */
@Composable
fun PlayerSurface(player: ExoPlayer, modifier: Modifier = Modifier, onVisible: () -> Unit = {}) {
    val latestOnVisible by rememberUpdatedState(onVisible)
    var sizeKnown by remember(player) { mutableStateOf(player.videoSize.width > 0) }
    var frameRendered by remember(player) { mutableStateOf(false) }
    var revealed by remember(player) { mutableStateOf(false) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0) sizeKnown = true
            }

            override fun onRenderedFirstFrame() {
                frameRendered = true
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(sizeKnown, frameRendered) {
        if (sizeKnown && frameRendered) {
            repeat(REVEAL_FRAMES) { withFrameNanos { } }
            revealed = true
        }
    }
    // Safety net: never leave the video hidden if an event was missed.
    LaunchedEffect(player) {
        delay(REVEAL_TIMEOUT_MS)
        revealed = true
    }
    // The video fades in over whatever is behind it (e.g. a placeholder snapshot) instead of popping in.
    val videoAlpha by animateFloatAsState(if (revealed) 1f else 0f, animationSpec = tween(VIDEO_FADE_MS), label = "video")
    LaunchedEffect(revealed) {
        if (revealed) {
            delay(VIDEO_FADE_MS.toLong())
            latestOnVisible()
        }
    }
    AndroidView(
        modifier = modifier.graphicsLayer { alpha = videoAlpha },
        factory = { ctx -> (LayoutInflater.from(ctx).inflate(R.layout.player_view, null) as PlayerView).also { it.player = player } },
        update = { it.player = player },
    )
}

private const val REVEAL_TIMEOUT_MS = 2500L
private const val REVEAL_FRAMES = 4
private const val VIDEO_FADE_MS = 250

package app.cams.client.ui

import app.cams.client.domain.HintPlace
import app.cams.client.domain.Hint
import app.cams.client.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import app.cams.client.data.ApiException
import app.cams.client.data.Connection
import app.cams.client.domain.Playback
import app.cams.client.domain.ReviewItem
import app.cams.client.domain.mergeLatest
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private const val PAGE_SIZE = 30
private const val REFRESH_MS = 20_000L
private const val RETRY_MS = 10_000L
private const val SWIPE_THRESHOLD_DP = 60f
private val TIME_FORMAT = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

/** Kept outside the screen so the list and scroll position survive opening an event and coming back. */
class EventsState {
    var items by mutableStateOf<List<ReviewItem>>(emptyList())
    var endReached by mutableStateOf(false)
    var refreshKey by mutableIntStateOf(0)
    /** Cameras to show; empty means all. */
    var cameras by mutableStateOf<Set<String>>(emptySet())
    var loadedFor by mutableStateOf<Pair<Int, Set<String>>?>(null)
    /** The alert whose preview clip is playing (at most one). */
    var previewId by mutableStateOf<String?>(null)
    val listState = LazyListState()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventsScreen(connection: Connection, state: EventsState, onOpen: (camera: String, time: Long) -> Unit, onBack: () -> Unit) {
    var loading by remember { mutableStateOf(state.loadedFor == null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val hints = LocalHints.current
    ReportHintPlace(HintPlace.EVENTS, hasAlert = state.items.isNotEmpty())

    // Only the latest load counts: an older one that answers later (e.g. for the previous camera filter) is ignored.
    val loads = remember { intArrayOf(0) }
    fun loadPage(append: Boolean) {
        val mine = ++loads[0]
        val cameras = state.cameras
        loading = true
        error = null
        scope.launch {
            try {
                val before = if (append) state.items.lastOrNull()?.start else null
                val page = connection.api.alerts(before, PAGE_SIZE, cameras)
                if (mine != loads[0]) return@launch
                state.items = if (append) state.items + page else page
                state.endReached = page.size < PAGE_SIZE
            } catch (e: ApiException) {
                if (mine == loads[0]) error = Words.error(e)
            } finally {
                if (mine == loads[0]) loading = false
            }
        }
    }
    // Newly finished (or updated) events are pulled in by themselves while the app is open, without moving the list.
    /** Returns null on success, or the reason it failed. */
    suspend fun refreshLatest(): String? {
        val cameras = state.cameras
        try {
            val fresh = connection.api.alerts(null, PAGE_SIZE, cameras)
            if (cameras != state.cameras) return null
            val list = state.listState
            val atTop = list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0
            val merged = mergeLatest(state.items, fresh, PAGE_SIZE)
            if (merged != state.items) {
                state.items = merged
                if (fresh.size < PAGE_SIZE) state.endReached = true
                if (atTop) list.scrollToItem(0)
            }
            return null
        } catch (e: ApiException) {
            // Keep showing what is there; the next refresh tries again.
            return Words.error(e)
        }
    }
    var pulling by remember { mutableStateOf(false) }
    val resumed by rememberResumed()
    LaunchedEffect(resumed, state.cameras) {
        if (resumed) {
            while (true) {
                delay(REFRESH_MS)
                if (!loading && error == null) refreshLatest()
            }
        }
    }
    val reconnect = LocalReconnect.current
    val firstReconnect = remember { reconnect }
    LaunchedEffect(reconnect) {
        if (reconnect != firstReconnect) {
            if (error != null) loadPage(append = false) else if (!loading) refreshLatest()
        }
    }
    LaunchedEffect(error) {
        if (error != null) {
            delay(RETRY_MS)
            if (error != null && !loading) loadPage(append = false)
        }
    }

    LaunchedEffect(state.refreshKey, state.cameras) {
        val key = state.refreshKey to state.cameras
        if (state.loadedFor != key) {
            state.loadedFor = key
            state.items = emptyList()
            loadPage(append = false)
        }
    }

    Column(Modifier.fillMaxSize()) {
        BackHeader(stringResource(R.string.events_title), onBack, stringResource(R.string.events_hint)) {
            IconButton(onClick = { state.refreshKey++ }) { Icon(Icons.Refresh, contentDescription = stringResource(R.string.refresh)) }
        }
        CameraFilter(connection, state)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) }
        // Pulling down while at the top refreshes the list (new events are merged in, the rest stays).
        PullToRefreshBox(
            isRefreshing = pulling,
            onRefresh = {
                scope.launch {
                    pulling = true
                    error = refreshLatest()
                    pulling = false
                }
            },
            modifier = Modifier.weight(1f),
        ) {
        LazyColumn(state = state.listState, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
            if (!loading && state.items.isEmpty() && error == null) {
                item { Text(stringResource(R.string.no_alerts_found), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(state.items, key = { it.id }) { item ->
                EventCard(
                    connection, item, previewing = state.previewId == item.id,
                    onSwipeRight = {
                        hints?.markSeen(Hint.PREVIEW_ALERT)
                        state.previewId = if (state.previewId == item.id) null else item.id
                    },
                    onPreviewStopped = { if (state.previewId == item.id) state.previewId = null },
                    onOpen = onOpen,
                    modifier = if (item.id == state.items.first().id) Modifier.hintTarget(Hint.PREVIEW_ALERT) else Modifier,
                )
            }
            if (loading) item { LoadingBox() }
            else if (state.items.isNotEmpty() && !state.endReached) item {
                FilledTonalButton(onClick = { loadPage(append = true) }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.load_more)) }
            }
        }
        }
    }
}

/** "All" plus one chip per camera; tapping cameras toggles them, and no camera selected means all. */
@Composable
private fun CameraFilter(connection: Connection, state: EventsState) {
    val cameras by loadAsState(Unit) { connection.api.cameras() }
    val names = (cameras as? Loaded.Ok)?.value ?: return
    if (names.size < 2) return
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { FilterChip(state.cameras.isEmpty(), { state.cameras = emptySet() }, { Text(stringResource(R.string.filter_all)) }) }
        items(names) { name ->
            FilterChip(
                name in state.cameras,
                { state.cameras = if (name in state.cameras) state.cameras - name else state.cameras + name },
                { Text(name) },
            )
        }
    }
}

@Composable
private fun EventCard(
    connection: Connection,
    item: ReviewItem,
    previewing: Boolean,
    onSwipeRight: () -> Unit,
    onPreviewStopped: () -> Unit,
    onOpen: (String, Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val zone = remember { ZoneId.systemDefault() }
    Card(
        onClick = { onOpen(item.camera, item.start - Playback.PAD_SECONDS) },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = modifier.fillMaxWidth().onSwipeRight(item.id, onSwipeRight),
    ) {
        if (previewing) {
            EventPreview(connection, item, onSwipeRight = onSwipeRight, onFinished = onPreviewStopped, onClick = { onOpen(item.camera, item.start - Playback.PAD_SECONDS) })
            DisposableEffect(item.id) { onDispose { onPreviewStopped() } }
        }
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(Status.alert))
            val thumb = Modifier.padding(10.dp).width(128.dp).height(72.dp).clip(RoundedCornerShape(12.dp))
            AlertThumbnail(connection, item, thumb)
            Column(Modifier.weight(1f).padding(top = 10.dp, end = 12.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(item.camera, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (item.labels.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { item.labels.take(3).forEach { Pill(labelText(it.removeSuffix("-verified"))) } }
                }
                Text(Instant.ofEpochSecond(item.start).atZone(zone).format(TIME_FORMAT), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(alertDetails(item), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A swipe to the right calls [action]; vertical scrolling and taps are left alone. */
private fun Modifier.onSwipeRight(key: Any, action: () -> Unit): Modifier = pointerInput(key) {
    var travelled = 0f
    detectHorizontalDragGestures(
        onDragStart = { travelled = 0f },
        onDragCancel = { travelled = 0f },
        onDragEnd = { if (travelled > SWIPE_THRESHOLD_DP.dp.toPx()) action() },
    ) { _, dx -> travelled += dx }
}

/**
 * Plays Frigate's preview clip of the event once, muted. It is streamed from the server and never written to
 * storage, so there is nothing to clean up afterwards.
 */
@Composable
private fun EventPreview(connection: Connection, item: ReviewItem, onSwipeRight: () -> Unit, onFinished: () -> Unit, onClick: () -> Unit) {
    var error by remember(item.id) { mutableStateOf<String?>(null) }
    val latestOnFinished by rememberUpdatedState(onFinished)
    // The clip plays once; when it ends the video disappears, so another swipe plays it again.
    val listener = remember {
        object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) latestOnFinished()
            }
        }
    }
    val player = rememberPlayer(connection, listener) { error = it }
    LaunchedEffect(player, item.id) {
        player.volume = 0f
        player.play(connection.urls.reviewPreview(item.id))
    }
    Column {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black), contentAlignment = Alignment.Center) {
            PlayerSurface(player, Modifier.fillMaxSize())
            // The video view does not pass touches on, so a transparent layer on top handles the swipe and the tap.
            Box(Modifier.matchParentSize().onSwipeRight(item.id, onSwipeRight).clickable(onClick = onClick))
            error?.let { Text(stringResource(R.string.preview_unavailable, it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(12.dp)) }
        }
        PreviewStatus(player)
    }
}

/** Progress of the preview: a moving bar and the time left, or "Loading..." while the clip is not playing yet. */
@Composable
private fun PreviewStatus(player: ExoPlayer) {
    var progress by remember(player) { mutableFloatStateOf(0f) }
    var secondsLeft by remember(player) { mutableLongStateOf(0L) }
    var loading by remember(player) { mutableStateOf(true) }
    LaunchedEffect(player) {
        while (true) {
            val duration = player.duration
            loading = player.playbackState != Player.STATE_READY || duration == C.TIME_UNSET || duration <= 0
            if (!loading) {
                progress = (player.currentPosition.toFloat() / duration).coerceIn(0f, 1f)
                secondsLeft = ((duration - player.currentPosition) / 1000).coerceAtLeast(0)
            }
            delay(100)
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (loading) LinearProgressIndicator(Modifier.weight(1f)) else LinearProgressIndicator(progress = { progress }, Modifier.weight(1f))
        Text(
            if (loading) stringResource(R.string.loading) else "%d:%02d".format(secondsLeft / 60, secondsLeft % 60),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp),
        )
    }
}

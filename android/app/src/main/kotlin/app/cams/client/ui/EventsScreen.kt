package app.cams.client.ui

import app.cams.client.domain.HintPlace
import app.cams.client.domain.Hint
import app.cams.client.R
import android.text.format.DateFormat
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import app.cams.client.domain.AlertDay
import app.cams.client.domain.appendOlder
import app.cams.client.domain.endOfDay
import app.cams.client.domain.groupByDay
import app.cams.client.domain.ReviewItem
import app.cams.client.domain.mergeLatest
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private const val PAGE_SIZE = 30
private const val REFRESH_MS = 20_000L
private const val RETRY_MS = 10_000L
private const val SWIPE_THRESHOLD_DP = 60f
/** The next page is asked for when this many rows are left below the screen. */
private const val LOAD_AHEAD = 8

/** Kept outside the screen so the list and scroll position survive opening an event and coming back. */
class EventsState {
    var items by mutableStateOf<List<ReviewItem>>(emptyList())
    var endReached by mutableStateOf(false)
    var refreshKey by mutableIntStateOf(0)
    /** Cameras to show; empty means all. */
    var cameras by mutableStateOf<Set<String>>(emptySet())
    /** The list starts at this day and goes back in time; null means the latest alerts. */
    var fromDay by mutableStateOf<LocalDate?>(null)
    /** The days with alerts of the chosen cameras; empty until known. */
    var days by mutableStateOf<Map<LocalDate, AlertDay>>(emptyMap())
    var loadedFor by mutableStateOf<Triple<Int, Set<String>, LocalDate?>?>(null)
    /** The alert whose preview clip is playing (at most one). */
    var previewId by mutableStateOf<String?>(null)
    val listState = LazyListState()
    /** The list was left loaded and must catch up at once with what happened since. */
    var catchUp = false

    /** Coming from the cameras: the newest alerts of all cameras, from the top, as listed there. */
    fun showLatest() {
        cameras = emptySet()
        fromDay = null
        previewId = null
        listState.requestScrollToItem(0)
        catchUp = true
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventsScreen(connection: Connection, state: EventsState, viewed: ViewedAlerts, onMarkAll: (cameras: Set<String>) -> Unit, onOpen: (ReviewItem) -> Unit, onBack: () -> Unit) {
    val zone = remember { ZoneId.systemDefault() }
    fun start(): Long? = state.fromDay?.let { endOfDay(it, zone) }
    var loading by remember { mutableStateOf(state.loadedFor == null) }
    var error by remember { mutableStateOf<String?>(null) }
    // The page that failed was an older one: the retry asks for it again and keeps the list.
    var olderFailed by remember { mutableStateOf(false) }
    var daysKey by remember { mutableIntStateOf(0) }
    var pickDay by remember { mutableStateOf(false) }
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
                // One second more: "before" leaves out the alerts of that same second.
                val before = if (append) state.items.lastOrNull()?.start?.plus(1) else start()
                val page = connection.api.alerts(before, PAGE_SIZE, cameras)
                if (mine != loads[0]) return@launch
                state.items = if (append) appendOlder(state.items, page) else page
                state.endReached = page.size < PAGE_SIZE
            } catch (e: ApiException) {
                if (mine == loads[0]) {
                    error = Words.error(e)
                    olderFailed = append
                }
            } finally {
                if (mine == loads[0]) loading = false
            }
        }
    }
    // Newly finished (or updated) events are pulled in by themselves while the app is open, without moving the list.
    /** Returns null on success, or the reason it failed. */
    suspend fun refreshLatest(): String? {
        val cameras = state.cameras
        val from = state.fromDay
        try {
            val fresh = connection.api.alerts(start(), PAGE_SIZE, cameras)
            if (cameras != state.cameras || from != state.fromDay) return null
            val list = state.listState
            val atTop = list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0
            val merged = mergeLatest(state.items, fresh, PAGE_SIZE)
            if (merged != state.items) {
                // Still at the end only if the oldest alert shown is the same one.
                state.endReached = fresh.size < PAGE_SIZE || (state.endReached && merged.lastOrNull()?.id == state.items.lastOrNull()?.id)
                state.items = merged
                daysKey++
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
    LaunchedEffect(resumed, state.cameras, state.fromDay) {
        if (resumed) {
            while (true) {
                delay(REFRESH_MS)
                if (!loading && error == null) refreshLatest()
            }
        }
    }
    LaunchedEffect(Unit) {
        val loaded = state.loadedFor == Triple(state.refreshKey, state.cameras, state.fromDay) && state.items.isNotEmpty()
        if (state.catchUp && loaded) refreshLatest()
        state.catchUp = false
    }
    val reconnect = LocalReconnect.current
    val firstReconnect = remember { reconnect }
    LaunchedEffect(reconnect) {
        if (reconnect != firstReconnect) {
            if (error != null) loadPage(append = olderFailed && state.items.isNotEmpty()) else if (!loading) refreshLatest()
        }
    }
    LaunchedEffect(error) {
        if (error != null) {
            delay(RETRY_MS)
            if (error != null && !loading) loadPage(append = olderFailed && state.items.isNotEmpty())
        }
    }

    LaunchedEffect(state.refreshKey, state.cameras, state.fromDay) {
        val key = Triple(state.refreshKey, state.cameras, state.fromDay)
        // The second case: the screen was left before the first page came.
        if (state.loadedFor != key || (state.items.isEmpty() && !state.endReached)) {
            state.loadedFor = key
            state.items = emptyList()
            loadPage(append = false)
        }
    }

    LaunchedEffect(state.refreshKey, state.cameras, daysKey, viewed.changes) {
        // Without them only the counts and the marks in the calendar are missing.
        try {
            state.days = connection.api.alertDays(zone.id, state.cameras)
        } catch (_: ApiException) {
        }
    }
    // Older alerts load by themselves when the end of the list comes near.
    val nearEnd by remember {
        derivedStateOf {
            val info = state.listState.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: -1) >= info.totalItemsCount - LOAD_AHEAD
        }
    }
    LaunchedEffect(nearEnd, state.items, loading, error) {
        if (nearEnd && !loading && error == null && state.items.isNotEmpty() && !state.endReached) loadPage(append = true)
    }

    val today = LocalDate.now(zone)
    if (pickDay) {
        AlertCalendar(
            state.days, selected = state.fromDay ?: today, today = today,
            onPick = { day -> pickDay = false; state.fromDay = day.takeIf { it < today } },
            onDismiss = { pickDay = false },
        )
    }
    Column(Modifier.fillMaxSize()) {
        BackHeader(stringResource(R.string.events_title), onBack) {
            IconButton(onClick = { pickDay = true }) { Icon(Icons.Calendar, contentDescription = stringResource(R.string.go_to_date)) }
            IconButton(onClick = { state.refreshKey++ }) { Icon(Icons.Refresh, contentDescription = stringResource(R.string.refresh)) }
        }
        CameraFilter(connection, state)
        NewAlertsRow(state, viewed, onMarkAll)
        state.fromDay?.let { FromDayBar(it, today) { state.fromDay = null } }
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
        val groups = remember(state.items) { groupByDay(state.items, zone) }
        LazyColumn(state = state.listState, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
            if (!loading && state.items.isEmpty() && error == null) {
                item { Text(stringResource(R.string.no_alerts_found), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            for ((day, alerts) in groups) {
                item(key = "day:$day") { DayHeader(day, today, state.days[day]?.total) }
                items(alerts, key = { it.id }) { item ->
                    EventCard(
                        connection, item, isNew = viewed.isNew(item), previewing = state.previewId == item.id,
                        onSwipeRight = {
                            hints?.markSeen(Hint.PREVIEW_ALERT)
                            state.previewId = if (state.previewId == item.id) null else item.id
                        },
                        onPreviewStopped = { if (state.previewId == item.id) state.previewId = null },
                        onOpen = onOpen,
                        modifier = if (item.id == state.items.first().id) Modifier.hintTarget(Hint.PREVIEW_ALERT) else Modifier,
                    )
                }
            }
            if (loading) item { LoadingBox() }
        }
        }
    }
}

/** How many alerts are new, and the button that marks them all as viewed (for the chosen cameras). */
@Composable
private fun NewAlertsRow(state: EventsState, viewed: ViewedAlerts, onMarkAll: (cameras: Set<String>) -> Unit) {
    val new = state.days.values.sumOf { it.new }
    var asking by remember { mutableStateOf(false) }
    viewed.error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) }
    if (new == 0 && !viewed.markingAll) return
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(newCountText(new), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        TextButton(enabled = !viewed.markingAll, onClick = { asking = true }) { Text(stringResource(if (viewed.markingAll) R.string.marking else R.string.mark_all_viewed)) }
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(stringResource(R.string.mark_all_viewed)) },
        text = { Text(if (state.cameras.isEmpty()) stringResource(R.string.mark_all_text) else stringResource(R.string.mark_all_text_cameras, state.cameras.sorted().joinToString())) },
        confirmButton = {
            TextButton(onClick = {
                asking = false
                onMarkAll(state.cameras)
            }) { Text(stringResource(R.string.mark_all_confirm)) }
        },
        dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Says that the list starts in the past, and leads back. */
@Composable
private fun FromDayBar(day: LocalDate, today: LocalDate, onLatest: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.primaryContainer).clickable(role = Role.Button, onClick = onLatest)
            .heightIn(min = 48.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.from_day, dayText(day, today)), color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.weight(1f))
        Text(stringResource(R.string.back_to_latest), color = MaterialTheme.colorScheme.onPrimaryContainer, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun DayHeader(day: LocalDate, today: LocalDate, total: Int?) {
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.Bottom) {
        val title = when (day) {
            today -> stringResource(R.string.today)
            today.minusDays(1) -> stringResource(R.string.yesterday)
            else -> dayText(day, today)
        }
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).semantics { heading() })
        if (total != null) Text(pluralStringResource(R.plurals.day_events, total, total), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** "Friday, Dec 25", with the year when it is another one. */
@Composable
private fun dayText(day: LocalDate, today: LocalDate): String {
    val locale = currentLocale()
    return day.format(localFormat(if (day.year == today.year) "EEEEdMMM" else "EEEEdMMMyyyy", locale)).replaceFirstChar { it.titlecase(locale) }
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
    isNew: Boolean,
    previewing: Boolean,
    onSwipeRight: () -> Unit,
    onPreviewStopped: () -> Unit,
    onOpen: (ReviewItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val zone = remember { ZoneId.systemDefault() }
    val locale = currentLocale()
    val hours24 = DateFormat.is24HourFormat(LocalContext.current)
    val timeFormat = remember(locale, hours24) { localFormat(if (hours24) "Hm" else "hma", locale) }
    Card(
        onClick = { onOpen(item) },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = modifier.fillMaxWidth().onSwipeRight(item.id, onSwipeRight),
    ) {
        if (previewing) {
            EventPreview(connection, item, onSwipeRight = onSwipeRight, onFinished = onPreviewStopped, onClick = { onOpen(item) })
            DisposableEffect(item.id) { onDispose { onPreviewStopped() } }
        }
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(Status.alert))
            val thumb = Modifier.padding(10.dp).width(128.dp).height(72.dp).clip(RoundedCornerShape(12.dp))
            AlertThumbnail(connection, item, thumb)
            Column(Modifier.weight(1f).padding(top = 10.dp, end = 12.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(item.camera, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (isNew) NewPill()
                }
                if (item.labels.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { item.labels.take(3).forEach { Pill(labelText(it.removeSuffix("-verified"))) } }
                }
                Text(Instant.ofEpochSecond(item.start).atZone(zone).format(timeFormat), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

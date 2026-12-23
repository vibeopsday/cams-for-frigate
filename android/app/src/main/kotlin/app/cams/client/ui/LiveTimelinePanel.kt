package app.cams.client.ui

import app.cams.client.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.cams.client.data.Connection
import app.cams.client.domain.Playback
import app.cams.client.domain.TimelineSpan
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private const val STAY_LIVE_SECONDS = 10L

/**
 * What the live timeline shows (which days exist, what was recorded). It is loaded by the page itself, not by the
 * panel, so it is already there whenever the panel is shown again and the timeline never appears empty.
 */
@Stable
internal class LiveTimelineData(
    val zone: ZoneId,
    val loaded: Boolean,
    val days: List<LocalDate>,
    val store: SegmentStore?,
    private val spansState: State<List<TimelineSpan>>,
) {
    val spans: List<TimelineSpan> get() = spansState.value
}

@Composable
internal fun rememberLiveTimelineData(connection: Connection, camera: String, deferMs: Long = 0L): LiveTimelineData {
    val zone = remember { ZoneId.systemDefault() }
    // With deferMs the recordings are only requested after that delay, so the live picture gets the connection first.
    var go by remember(camera) { mutableStateOf(deferMs <= 0L) }
    LaunchedEffect(camera, deferMs > 0L) {
        if (deferMs > 0L) delay(deferMs)
        go = true
    }
    val result by loadAsState(camera to go) {
        if (!go) awaitCancellation()
        connection.api.recordingDays(camera, zone.id)
    }
    val days = (result as? Loaded.Ok)?.value?.map { it.day }.orEmpty()
    val store = remember(camera, days) { if (days.isEmpty()) null else SegmentStore(connection, camera, zone, days.toSet()) }
    // The most recent days are loaded in advance, ready for the first drag back.
    LaunchedEffect(store) {
        val newest = days.maxOrNull() ?: return@LaunchedEffect
        store?.ensure(newest)
        store?.ensure(newest.minusDays(1))
    }
    val spans = remember(store) {
        derivedStateOf { store?.byDay?.entries?.sortedBy { it.key }?.flatMap { Playback.buildSpans(it.value) }.orEmpty() }
    }
    return remember(camera, days, store, spans, result is Loaded.Ok) { LiveTimelineData(zone, result is Loaded.Ok, days, store, spans) }
}

/**
 * The bottom panel of the live picture. Its centre is "now" and moves with time; the coloured parts are what is
 * recorded. Dragging it back (or tapping a moment in the past) opens the recordings at that moment through [onSeek].
 */
@Composable
internal fun LiveTimelinePanel(
    connection: Connection,
    camera: String,
    data: LiveTimelineData,
    zoom: Float,
    onZoomChange: (Float) -> Unit,
    onSeek: (Long) -> Unit,
    onInteract: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val zone = data.zone
    var now by remember { mutableLongStateOf(Instant.now().epochSecond) }
    val resumed by rememberResumed()
    LaunchedEffect(resumed) {
        while (resumed) {
            now = Instant.now().epochSecond
            delay(1000)
        }
    }
    var scrub by remember(data.store) { mutableStateOf<Long?>(null) }
    val center = scrub ?: now
    val zoomIndex = ZOOM_LEVELS.indexOf(zoom)

    Column(modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background.copy(alpha = 0.85f))) {
        scrub?.let { if (it < now - STAY_LIVE_SECONDS) ScrubPreview(connection, camera, it, zone) }
        // Same row as the recorded controls (time on the left, zoom on the right), so switching modes changes nothing here.
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(Modifier.weight(1f)) {
                Text(Instant.ofEpochSecond(center).atZone(zone).format(CLOCK), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, softWrap = false)
                if (scrub == null) {
                    Text(stringResource(R.string.live), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = Status.live)
                } else {
                    Text(Instant.ofEpochSecond(center).atZone(zone).format(SHORT_DATE), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            IconButton(enabled = zoomIndex > 0, onClick = { onZoomChange(ZOOM_LEVELS[zoomIndex - 1]); onInteract() }) { Icon(Icons.Remove, contentDescription = stringResource(R.string.zoom_out)) }
            IconButton(enabled = zoomIndex < ZOOM_LEVELS.lastIndex, onClick = { onZoomChange(ZOOM_LEVELS[zoomIndex + 1]); onInteract() }) { Icon(Icons.Add, contentDescription = stringResource(R.string.zoom_in)) }
        }
        val days = data.days
        val store = data.store
        if (store == null) {
            // Keeps the panel the same height while the days load (or when nothing is recorded).
            Spacer(Modifier.height(TIMELINE_AREA_HEIGHT))
            return@Column
        }
        val oldest = remember(days) { days.min() }
        val newest = remember(days) { days.max() }
        val rangeStart = remember(days) { oldest.atStartOfDay(zone).toEpochSecond() }
        val rangeEnd = remember(days) { newest.plusDays(1).atStartOfDay(zone).toEpochSecond() }
        val dayMarkers = remember(days) { Playback.dayStarts(oldest, newest, zone) }
        val centerDate = Instant.ofEpochSecond(center).atZone(zone).toLocalDate()
        // Days around the dragged position are loaded as it moves.
        LaunchedEffect(store, centerDate) {
            for (d in listOf(centerDate, centerDate.minusDays(1), centerDate.plusDays(1))) store.ensure(d)
            store.dropFarFrom(centerDate)
        }
        Timeline(
            rangeStart, rangeEnd, data.spans, center, zoom, dayMarkers,
            timeLabel = { time, withSeconds -> Instant.ofEpochSecond(time).atZone(zone).format(if (withSeconds) CLOCK else HOUR) },
            dateLabel = { time -> Instant.ofEpochSecond(time).atZone(zone).format(SHORT_DATE) },
            onScrub = { scrub = it; onInteract() },
            onSeek = {
                scrub = null
                // Releasing close to now keeps the live picture; anything earlier opens the recording there.
                if (it < now - STAY_LIVE_SECONDS) onSeek(it)
            },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

private val TIMELINE_AREA_HEIGHT = 92.dp

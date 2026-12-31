package app.cams.client.ui

import app.cams.client.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
private const val SWAP_MS = 200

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
 * The time row and the timeline of a camera's page, the same for the live picture and the recordings. Live, the centre
 * is "now" and moves with time; dragging it back (or tapping a moment in the past) opens the recording there. The
 * button beside the zoom is the stream ([stream], null when there is only one) while live, and the speed otherwise.
 */
@Composable
internal fun TimelinePanel(
    connection: Connection,
    camera: String,
    data: LiveTimelineData,
    playback: CameraPlayback,
    zoom: Float,
    onZoomChange: (Float) -> Unit,
    onOpen: (Long) -> Unit,
    onInteract: () -> Unit,
    resolution: String?,
    stream: String?,
    onNextStream: () -> Unit,
    timelineHeight: Dp,
    modifier: Modifier = Modifier,
) {
    val zone = data.zone
    val live = playback.live
    val center = playback.center
    val scrub = playback.scrub
    val zoomIndex = ZOOM_LEVELS.indexOf(zoom)

    Column(modifier.fillMaxWidth()) {
        scrub?.let { if (!live || it < playback.now - STAY_LIVE_SECONDS) ScrubPreview(connection, camera, it, zone) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Column(Modifier.weight(1f)) {
                Text(Instant.ofEpochSecond(center).atZone(zone).format(CLOCK), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, softWrap = false)
                if (live && scrub == null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.live), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = Status.live)
                        resolution?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
                    }
                } else {
                    Text(Instant.ofEpochSecond(center).atZone(zone).format(SHORT_DATE), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Swap(live) { isLive ->
                if (!isLive) {
                    PanelButton("${playback.speed.toInt()}x") {
                        playback.speed = SPEEDS[(SPEEDS.indexOf(playback.speed) + 1) % SPEEDS.size]
                        onInteract()
                    }
                } else if (stream != null) {
                    PanelButton(stream, stringResource(R.string.stream_button, stream), onNextStream)
                }
            }
            IconButton(enabled = zoomIndex > 0, onClick = { onZoomChange(ZOOM_LEVELS[zoomIndex - 1]); onInteract() }) { Icon(Icons.Remove, contentDescription = stringResource(R.string.zoom_out)) }
            IconButton(enabled = zoomIndex < ZOOM_LEVELS.lastIndex, onClick = { onZoomChange(ZOOM_LEVELS[zoomIndex + 1]); onInteract() }) { Icon(Icons.Add, contentDescription = stringResource(R.string.zoom_in)) }
        }
        val days = data.days
        if (days.isEmpty()) {
            // Keeps the panel the same height while the days load (or when nothing is recorded).
            Spacer(Modifier.height(timelineHeight + TIMELINE_PADDING * 2))
            return@Column
        }
        val rangeStart = remember(days) { days.min().atStartOfDay(zone).toEpochSecond() }
        val rangeEnd = remember(days) { days.max().plusDays(1).atStartOfDay(zone).toEpochSecond() }
        val dayMarkers = remember(days) { Playback.dayStarts(days.min(), days.max(), zone) }
        Timeline(
            rangeStart, rangeEnd, data.spans, playback.timelineCenter, zoom, dayMarkers,
            timeLabel = { time, withSeconds -> Instant.ofEpochSecond(time).atZone(zone).format(if (withSeconds) CLOCK else HOUR) },
            dateLabel = { time -> Instant.ofEpochSecond(time).atZone(zone).format(SHORT_DATE) },
            onScrub = { playback.scrub = it; onInteract() },
            onSeek = {
                // Releasing close to now keeps the live picture; anything earlier opens the recording there.
                if (playback.live && it >= playback.now - STAY_LIVE_SECONDS) playback.scrub = null else onOpen(it)
                onInteract()
            },
            modifier = Modifier.padding(horizontal = 12.dp, vertical = TIMELINE_PADDING),
            height = timelineHeight,
        )
    }
}

@Composable
private fun PanelButton(label: String, description: String? = null, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick, contentPadding = BUTTON_PADDING,
        modifier = Modifier.widthIn(min = 52.dp, max = 140.dp).semantics { if (description != null) contentDescription = description },
    ) { Text(label, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** Fades between what the live picture and the recordings have in the same place. */
@Composable
internal fun Swap(live: Boolean, modifier: Modifier = Modifier, content: @Composable (Boolean) -> Unit) {
    AnimatedContent(
        live, modifier, transitionSpec = { fadeIn(tween(SWAP_MS)) togetherWith fadeOut(tween(SWAP_MS)) using null },
        contentAlignment = Alignment.CenterEnd, label = "swap",
    ) { content(it) }
}

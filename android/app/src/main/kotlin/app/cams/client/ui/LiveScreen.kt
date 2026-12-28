package app.cams.client.ui

import app.cams.client.domain.HintPlace
import app.cams.client.domain.Hint
import app.cams.client.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.LaunchedEffect
import app.cams.client.data.ApiException
import app.cams.client.domain.ReviewItem
import app.cams.client.domain.activeAlerts
import app.cams.client.domain.alertLabel
import app.cams.client.domain.offlineCameras
import app.cams.client.domain.relativeAge
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.cams.client.data.Connection
import app.cams.client.data.LayoutData
import app.cams.client.data.LayoutOverride
import app.cams.client.domain.LiveBlock
import app.cams.client.domain.LiveLayout

private const val SNAPSHOT_REFRESH_MS = 3000L
private const val SNAPSHOT_HEIGHT = 240
private const val TALL_SNAPSHOT_HEIGHT = 480
private val GRID_GAP = 12.dp
private val SIDE_PADDING = 16.dp
private const val STATUS_REFRESH_MS = 5000L
private const val RECENT_ALERTS = 10
/** The count of new alerts is asked again at least this often (in polls); it is heavier for the server than the list. */
private const val COUNT_EVERY_POLLS = 12
private const val SHOWN_ALERTS = 3

/** What the server says is going on right now; empty until it has answered. */
private data class LiveStatus(
    val cameraFps: Map<String, Float> = emptyMap(),
    val alerts: List<ReviewItem> = emptyList(),
    /** All alerts not viewed yet, not only the ones listed. */
    val newAlerts: Int = 0,
    /** When this was asked (epoch seconds); the ages shown are measured from it, so they move on with every poll. */
    val asOf: Long = 0,
)

/**
 * Grid of camera snapshots (refreshed every few seconds). Tap a camera for the full-screen live view.
 * A portrait camera keeps its own proportions: it stands tall beside a stack of landscape cameras.
 * A camera with an alert going on is outlined, and the latest alerts are listed under the grid.
 */
@Composable
fun LiveScreen(
    connection: Connection,
    viewed: ViewedAlerts,
    onOpen: (cameras: List<String>, index: Int) -> Unit,
    onOpenAlert: (ReviewItem) -> Unit,
    onSeeAll: () -> Unit,
    onSettings: () -> Unit,
) {
    var reload by remember { mutableIntStateOf(0) }
    val state by loadAsState(reload) { connection.api.cameras() }
    val status = rememberLiveStatus(connection, viewed)
    ReportHintPlace(HintPlace.LIVE, (state as? Loaded.Ok)?.value?.size ?: 0)
    Column(Modifier.fillMaxSize()) {
        val cameras = (state as? Loaded.Ok)?.value
        val offline = offlineCameras(cameras.orEmpty(), status.cameraFps)
        // Settings stays reachable even when the cameras cannot be loaded, so a wrong server can always be changed.
        Row(verticalAlignment = Alignment.CenterVertically) {
            ScreenHeader(stringResource(R.string.live), cameras?.let { subtitle(it.size, offline.size, status.cameraFps.isNotEmpty()) }, Modifier.weight(1f))
            IconButton(onClick = onSettings, modifier = Modifier.padding(end = 8.dp)) { Icon(Icons.Settings, contentDescription = stringResource(R.string.settings)) }
        }
        val override = LayoutOverride.layout.value
        when (val s = state) {
            Loaded.Loading -> LoadingBox()
            is Loaded.Error -> ErrorBox(s.message) { reload++ }
            is Loaded.Ok -> CameraGrid(connection, LayoutOverride.applyOrder(s.value), offline, status, override, viewed, onOpen, onOpenAlert, onSeeAll)
        }
    }
}

/** The blocks of the Live grid: the user's column layout when there is one, else the automatic one. */
internal fun liveBlocks(cameras: List<String>, aspects: List<Float>, override: LayoutData?): List<LiveBlock> {
    if (override == null) return LiveLayout.blocks(aspects)
    val idx = cameras.withIndex().associate { (i, n) -> n to i }
    val leftIdx = override.left.mapNotNull { idx[it] }
    val rightIdx = override.right.mapNotNull { idx[it] }
    val overrideNames = override.left.toSet() + override.right.toSet()
    val newIdx = cameras.indices.filter { cameras[it] !in overrideNames }
    return LiveLayout.blocksFromOverride(leftIdx + newIdx, rightIdx, aspects)
}

/** The order one swipes through the cameras in full screen: the user's own, else the Live grid read row by row. */
internal fun swipeOrder(connection: Connection, cameras: List<String>): List<String> {
    val ordered = LayoutOverride.applyOrder(cameras)
    val blocks = liveBlocks(ordered, ordered.map(connection::cameraShape), LayoutOverride.layout.value)
    val grid = LiveLayout.readingOrder(blocks).map { ordered[it] }
    val custom = LayoutOverride.swipe.value ?: return grid
    val present = cameras.toSet()
    return custom.filter { it in present } + grid.filter { it !in custom }
}

@Composable
private fun subtitle(total: Int, offline: Int, statusKnown: Boolean): String =
    if (statusKnown) pluralStringResource(R.plurals.live_online, total, total - offline, total)
    else pluralStringResource(R.plurals.live_count, total, total)

/**
 * Asks the server every few seconds while the screen is in front. A request that fails keeps what was known; this is
 * shown on screen only, nothing is notified.
 */
@Composable
private fun rememberLiveStatus(connection: Connection, viewed: ViewedAlerts): LiveStatus {
    var status by remember(connection) { mutableStateOf(LiveStatus()) }
    val resumed by rememberResumed()
    val reconnect = LocalReconnect.current
    LaunchedEffect(connection, resumed, reconnect, viewed.changes) {
        var polls = 0
        while (resumed) {
            // The two are independent: one failing must not hide what the other says.
            try {
                status = status.copy(cameraFps = connection.api.cameraFps())
            } catch (_: ApiException) {
            }
            try {
                val alerts = connection.api.alerts(null, RECENT_ALERTS)
                val changed = alerts.map { it.id to it.viewed } != status.alerts.map { it.id to it.viewed }
                status = status.copy(alerts = alerts)
                if (changed || polls % COUNT_EVERY_POLLS == 0) {
                    status = status.copy(newAlerts = connection.api.alertDays(ZoneId.systemDefault().id).values.sumOf { it.new })
                }
            } catch (_: ApiException) {
            }
            polls++
            status = status.copy(asOf = Instant.now().epochSecond)
            delay(STATUS_REFRESH_MS)
        }
    }
    return status
}

@Composable
private fun CameraGrid(
    connection: Connection,
    cameras: List<String>,
    offline: Set<String>,
    status: LiveStatus,
    override: LayoutData?,
    viewed: ViewedAlerts,
    onOpen: (cameras: List<String>, index: Int) -> Unit,
    onOpenAlert: (ReviewItem) -> Unit,
    onSeeAll: () -> Unit,
) {
    if (cameras.isEmpty()) {
        Text(stringResource(R.string.no_cameras), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        return
    }
    // Shapes are remembered from earlier runs; on the first run the grid rearranges once the snapshots have arrived.
    var aspects by remember(connection, cameras) { mutableStateOf(cameras.map(connection::cameraShape)) }
    val onShapeLoaded = { aspects = cameras.map(connection::cameraShape) }
    val blocks = liveBlocks(cameras, aspects, override)
    val alerts = status.alerts
    val active = activeAlerts(alerts)
    // The first tile one reads is the one the "tap a camera" hint points at.
    val firstTile = LiveLayout.readingOrder(blocks).firstOrNull()
    val card: @Composable (Int, Int, Modifier) -> Unit = { i, snapshotHeight, modifier ->
        val camera = cameras[i]
        val tile = if (i == firstTile) modifier.hintTarget(Hint.OPEN_CAMERA) else modifier
        CameraCard(connection, camera, snapshotHeight, camera in offline, if (camera in active) labelText(active[camera]) else null, tile, onShapeLoaded) {
            val order = swipeOrder(connection, cameras)
            onOpen(order, order.indexOf(camera).coerceAtLeast(0))
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val tileWidth = (maxWidth - SIDE_PADDING * 2 - GRID_GAP) / 2
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = SIDE_PADDING, end = SIDE_PADDING, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(GRID_GAP),
        ) {
            // Each camera is in one block only, so its cameras' names identify it; the key keeps a block's cards (and
            // their loaded snapshots) when the layout changes, and the type lets rows of the same kind be reused.
            items(
                blocks,
                key = { block ->
                    when (block) {
                        is LiveBlock.WithTall -> "tall:" + (block.stack + block.tall).joinToString(",") { cameras[it] }
                        is LiveBlock.Row -> (if (block.rightOnly) "row:," else "row:") + block.cameras.joinToString(",") { cameras[it] }
                    }
                },
                contentType = { block -> if (block is LiveBlock.WithTall) "tall" else "row" },
            ) { block ->
                when (block) {
                    is LiveBlock.WithTall -> {
                        // The tall tile is exactly as high as the stack beside it.
                        val stackHeight = tileWidth / LiveLayout.LANDSCAPE * block.stack.size + GRID_GAP * (block.stack.size - 1)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GRID_GAP)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(GRID_GAP)) {
                                block.stack.forEach { i ->
                                    card(i, SNAPSHOT_HEIGHT, Modifier.fillMaxWidth().aspectRatio(LiveLayout.LANDSCAPE))
                                }
                            }
                            card(block.tall, TALL_SNAPSHOT_HEIGHT, Modifier.weight(1f).height(stackHeight))
                        }
                    }
                    is LiveBlock.Row -> {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GRID_GAP)) {
                            if (block.rightOnly) Spacer(Modifier.weight(1f))
                            block.cameras.forEach { i ->
                                val aspect = aspects[i].takeIf { it < 1f } ?: LiveLayout.LANDSCAPE
                                val height = if (aspect < 1f) TALL_SNAPSHOT_HEIGHT else SNAPSHOT_HEIGHT
                                card(i, height, Modifier.weight(1f).aspectRatio(aspect))
                            }
                            if (block.cameras.size == 1 && !block.rightOnly) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            latestActivity(connection, alerts.take(SHOWN_ALERTS), status.newAlerts, status.asOf, viewed::isNew, onOpenAlert, onSeeAll)
        }
    }
}

private fun LazyListScope.latestActivity(
    connection: Connection,
    alerts: List<ReviewItem>,
    newAlerts: Int,
    now: Long,
    isNew: (ReviewItem) -> Boolean,
    onOpenAlert: (ReviewItem) -> Unit,
    onSeeAll: () -> Unit,
) {
    item(key = "activity") {
        // The whole bar opens Events, not only the "See all" words.
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onSeeAll).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.latest_activity), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (newAlerts > 0) Box(Modifier.padding(start = 8.dp)) { NewPill(newCountText(newAlerts)) }
            Spacer(Modifier.weight(1f))
            Text(stringResource(R.string.see_all), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 12.dp))
        }
    }
    // [now] is 0 until the server has answered; only then is an empty list really empty.
    if (alerts.isEmpty() && now > 0) {
        item(key = "no-activity") {
            Text(stringResource(R.string.no_alerts_found), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    items(alerts, key = { "alert:${it.id}" }) { alert ->
        Card(
            onClick = { onOpenAlert(alert) },
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AlertThumbnail(connection, alert, Modifier.width(96.dp).height(64.dp))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(alert.camera, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Pill(labelText(alertLabel(alert.labels)))
                        if (isNew(alert)) {
                            Spacer(Modifier.weight(1f))
                            NewPill()
                        }
                    }
                    val age = ageText(relativeAge(now, alert.start))
                    Text("$age · ${alertDetails(alert)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun CameraCard(
    connection: Connection,
    camera: String,
    snapshotHeight: Int,
    offline: Boolean,
    alert: String?,
    modifier: Modifier,
    onShapeLoaded: () -> Unit,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val outline = if (alert != null) Modifier.border(2.dp, Status.activeAlert, shape) else Modifier
    Box(modifier.clip(shape).then(outline).clickable(onClick = onClick)) {
        // Drawn inside the outline, so the picture never covers it.
        AuthImage(connection, connection.urls.latestJpg(camera, snapshotHeight), Modifier.fillMaxSize().padding(if (alert != null) 2.dp else 0.dp).clip(shape), SNAPSHOT_REFRESH_MS) {
            connection.rememberSnapshotShape(camera, it)
            onShapeLoaded()
        }
        if (offline) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.reconnecting), style = MaterialTheme.typography.labelMedium, color = Color.White)
            }
        }
        // The name sits on a small dark pill, so it stays readable on bright pictures.
        Row(
            Modifier.align(Alignment.BottomStart).padding(8.dp)
                .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.6f))
                .padding(start = 8.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val dot = when {
                offline -> Color.Gray
                alert != null -> Status.activeAlert
                else -> Status.live
            }
            Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(6.dp))
            Text(camera, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = Color.White)
            if (alert != null) {
                Text(" · $alert", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = Status.activeAlert, maxLines = 1)
            }
        }
    }
}

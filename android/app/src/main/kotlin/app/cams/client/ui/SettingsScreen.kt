package app.cams.client.ui

import kotlinx.coroutines.launch
import app.cams.client.domain.awayInput
import app.cams.client.domain.AwayInput
import app.cams.client.domain.ServerConfig
import app.cams.client.data.FrigateProber
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.AlertDialog
import app.cams.client.R

import androidx.compose.ui.res.stringResource

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.cams.client.BuildConfig
import app.cams.client.data.Connection
import app.cams.client.data.LayoutData
import app.cams.client.data.LayoutOverride
import app.cams.client.domain.LiveBlock
import app.cams.client.domain.LiveLayout
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(connection: Connection, onChangeServer: () -> Unit, onConfigChanged: (ServerConfig) -> String?, onShowHints: () -> Unit, onShowLog: () -> Unit, onBack: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            BackHeader(stringResource(R.string.settings), onBack)
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val cameras by loadAsState(Unit) { connection.api.cameras() }
                when (val c = cameras) {
                    Loaded.Loading -> LoadingBox()
                    is Loaded.Error -> Text(c.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    is Loaded.Ok -> {
                        SwipeOrderCard(c.value, connection)
                        CameraArranger(c.value, connection)
                    }
                }
                ServerCard(connection, cameras, onChangeServer, onConfigChanged)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.language), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    LanguageButton()
                }
                OutlinedButton(onClick = onShowHints, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.settings_show_hints)) }
                OutlinedButton(onClick = onShowLog, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.log_title)) }
            }
            Text(
                "${stringResource(R.string.app_name)} ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(20.dp),
            )
        }
    }
}

@Composable
private fun ServerCard(connection: Connection, status: Loaded<*>, onChangeServer: () -> Unit, onConfigChanged: (ServerConfig) -> String?) {
    var editAway by remember { mutableStateOf(false) }
    if (editAway) AwayDialog(connection.config, onSave = { changed -> onConfigChanged(changed).also { if (it == null) editAway = false } }, onDismiss = { editAway = false })
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.settings_server), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // What the server really answered just now, not a fixed "Connected".
                    val (dot, label) = when (status) {
                        is Loaded.Ok -> Color(0xFF3DDC97) to stringResource(R.string.status_connected)
                        is Loaded.Error -> MaterialTheme.colorScheme.error to stringResource(R.string.status_unreachable)
                        Loaded.Loading -> MaterialTheme.colorScheme.outline to stringResource(R.string.status_checking)
                    }
                    Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
                    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    connection.config.baseUrl,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 2.dp),
                )
                if (connection.config.username.isNotEmpty()) {
                    Text(stringResource(R.string.signed_in_as, connection.config.username), style = MaterialTheme.typography.bodyMedium)
                }
                val remote = connection.config.remoteUrl
                Text(
                    if (remote == null) stringResource(R.string.where_summary_everywhere) else stringResource(R.string.where_summary_both, connection.config.baseUrl, remote),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (remote != null) {
                    Text(
                        if (connection.atHome) stringResource(R.string.settings_using_home)
                        else stringResource(R.string.settings_using_away, connection.active),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                connection.config.certSha256?.let { pin ->
                    Text(stringResource(R.string.trusted_certificate, pin.take(23)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = onChangeServer) { Text(stringResource(R.string.change)) }
                TextButton(onClick = { editAway = true }) { Text(stringResource(R.string.away_edit)) }
            }
        }
    }
}

@Composable
private fun SwipeOrderCard(cameras: List<String>, connection: Connection) {
    val order = swipeOrder(connection, cameras)
    val custom = LayoutOverride.swipe.value != null
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val rowBounds = remember { HashMap<String, Rect>() }
    val currentOrder by rememberUpdatedState(order)

    fun drop(camera: String, centerY: Float) {
        val others = currentOrder - camera
        val index = others.count { (rowBounds[it]?.center?.y ?: Float.MAX_VALUE) < centerY }
        LayoutOverride.saveSwipe(others.toMutableList().apply { add(index, camera) })
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.swipe_order), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    if (custom) stringResource(R.string.swipe_order_custom)
                    else stringResource(R.string.swipe_order_follows),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(TILE_GAP)) {
                order.forEachIndexed { i, camera ->
                    key(camera) {
                        val isDragging = dragging == camera
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(SWIPE_ROW_H)
                                .zIndex(if (isDragging) 1f else 0f)
                                .graphicsLayer { translationY = if (isDragging) dragOffset else 0f }
                                .shadow(if (isDragging) 8.dp else 0.dp, RoundedCornerShape(12.dp))
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                .onGloballyPositioned { if (!isDragging) rowBounds[camera] = it.boundsInWindow() }
                                .padding(start = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${i + 1}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(28.dp),
                            )
                            Text(camera, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            Box(
                                Modifier
                                    .size(SWIPE_ROW_H)
                                    .pointerInput(camera) {
                                        awaitEachGesture {
                                            val down = awaitFirstDown(requireUnconsumed = false)
                                            down.consume()
                                            val start = rowBounds[camera]?.center?.y ?: return@awaitEachGesture
                                            dragOffset = 0f
                                            dragging = camera
                                            var finished = false
                                            try {
                                                drag(down.id) { change ->
                                                    dragOffset += change.positionChange().y
                                                    change.consume()
                                                }
                                                finished = true
                                            } finally {
                                                if (finished) drop(camera, start + dragOffset)
                                                dragging = null
                                                dragOffset = 0f
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.DragHandle, contentDescription = stringResource(R.string.move_camera, camera), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            if (custom) {
                OutlinedButton(onClick = { LayoutOverride.clearSwipe() }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.follow_layout))
                }
            }
        }
    }
}

/** Adds, changes or removes the away address with the same checks as the setup; the home address, login and pin stay. */
@Composable
/** [onSave] returns null when saved, or why it could not be. */
private fun AwayDialog(config: ServerConfig, onSave: (ServerConfig) -> String?, onDismiss: () -> Unit) {
    var ticked by remember { mutableStateOf(config.remoteUrl != null) }
    var text by remember { mutableStateOf(config.remoteUrl.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    var silent by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prober = remember { FrigateProber() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.away_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AwayField(
                    ticked, onTicked = { ticked = it; error = null; silent = null },
                    text, onText = { text = it; error = null; silent = null }, enabled = !busy, error = error,
                )
                // With the box unticked the field (and its error line) is hidden; a failed save is still shown.
                if (!ticked) error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                // The home server's name, so its other usual addresses count as "the same address" too.
                val homeHost = runCatching { java.net.URI(config.baseUrl).host }.getOrNull().orEmpty()
                when (val away = awayInput(ticked, text, config.baseUrl, typedHome = homeHost)) {
                    AwayInput.None, AwayInput.SameAsHome -> onSave(config.copy(remoteUrl = null))?.let { error = it }
                    AwayInput.Invalid -> error = context.getString(R.string.error_remote_invalid)
                    AwayInput.NotHttps -> error = context.getString(R.string.error_remote_https)
                    is AwayInput.Check -> if (silent == away.url) onSave(config.copy(remoteUrl = away.url))?.let { error = it } else scope.launch {
                        busy = true
                        val result = checkAway(context, prober, away.url, config)
                        busy = false
                        when (result) {
                            AwayCheck.Ok -> onSave(config.copy(remoteUrl = away.url))?.let { error = it }
                            is AwayCheck.Silent -> { error = result.message; silent = away.url }
                            is AwayCheck.Refused -> error = result.message
                        }
                    }
                }
            }) { Text(stringResource(if (silent != null) R.string.save_anyway else R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

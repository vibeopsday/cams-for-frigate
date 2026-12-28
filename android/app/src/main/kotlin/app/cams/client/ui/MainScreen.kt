package app.cams.client.ui

import app.cams.client.domain.Hint
import app.cams.client.domain.ServerConfig
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import app.cams.client.data.ApiException
import app.cams.client.data.AppLog
import app.cams.client.data.Connection
import app.cams.client.domain.Playback
import app.cams.client.domain.ReviewItem
import kotlinx.coroutines.launch
import java.time.Instant

/** Live is the home screen; the others are opened from it and go back to it. */
private enum class Screen { LIVE, EVENTS, SETTINGS, LOG }

/** The camera page opened over the screens: live (time null) or on a recording; [cameras] are the cameras one can swipe between. */
private data class Page(val cameras: List<String>, val index: Int, val time: Long?, val newAlert: Boolean = false)

private const val MAX_VERSION = 40

@Composable
fun MainScreen(connection: Connection, onChangeServer: () -> Unit, onConfigChanged: (ServerConfig) -> String?, onShowHints: () -> Unit) {
    var screen by remember { mutableStateOf(Screen.LIVE) }
    var page by remember { mutableStateOf<Page?>(null) }
    val eventsState = remember { EventsState() }
    val viewed = remember { ViewedAlerts() }
    // Marking goes on when its screen is left.
    val scope = rememberCoroutineScope()
    DropStaleConnections(connection)
    // Home or away: checked at start, when the app comes back to the front and when the network changes.
    val reconnect = LocalReconnect.current
    LaunchedEffect(connection, reconnect) { connection.refreshActive() }
    // Keyed on the address in use, so a switch between home and away loads the list again.
    val cameraNames by loadAsState(connection.active) { connection.api.cameras() }

    // For the log: which Frigate this is, since its versions differ.
    LaunchedEffect(connection) {
        try {
            AppLog.add("Frigate ${connection.api.version().take(MAX_VERSION).filter { it.isLetterOrDigit() || it in ".-" }}")
        } catch (_: ApiException) {
        }
    }

    val portraitFullscreen = remember { mutableStateOf(false) }
    val hints = LocalHints.current
    // A change between home and away rebuilds the screens, so everything loads again from the address now in use.
    CompositionLocalProvider(LocalPortraitFullscreen provides portraitFullscreen) { key(connection.active) {
        // No early return inside key {}: it unbalances Compose's groups and crashes when a camera is opened.
        // Plain if/else instead.
        val open = page
        if (open != null) {
            CameraScreen(connection, open.cameras, open.index, open.time, open.newAlert, onClose = { page = null })
        } else {
        // An alert opens its camera's page on the recording, with the other cameras one swipe away.
        val openAlert = { alert: ReviewItem ->
            val camera = alert.camera
            val new = viewed.isNew(alert)
            val raw = (cameraNames as? Loaded.Ok)?.value.orEmpty().ifEmpty { listOf(camera) }
            val names = swipeOrder(connection, raw)
            page = Page(names, names.indexOf(camera).coerceAtLeast(0), alert.start - Playback.PAD_SECONDS, new)
            if (new) scope.launch { viewed.mark(connection.api, alert) }
        }
        val goHome = { screen = Screen.LIVE }
        BackHandler(enabled = screen != Screen.LIVE) { screen = if (screen == Screen.LOG) Screen.SETTINGS else Screen.LIVE }
        when (screen) {
            Screen.LIVE -> LiveScreen(
                connection,
                viewed = viewed,
                onOpen = { cameras, index -> hints?.markSeen(Hint.OPEN_CAMERA); page = Page(cameras, index, null) },
                onOpenAlert = openAlert,
                onSeeAll = { screen = Screen.EVENTS },
                onSettings = { screen = Screen.SETTINGS },
            )
            Screen.EVENTS -> EventsScreen(
                connection, eventsState, viewed,
                // What starts from now on stays new.
                onMarkAll = { cameras -> scope.launch { viewed.markAll(connection.api, Instant.now().epochSecond, cameras) } },
                onOpen = openAlert, onBack = goHome,
            )
            Screen.SETTINGS -> SettingsScreen(connection, onChangeServer, onConfigChanged, onShowHints = { onShowHints(); screen = Screen.LIVE }, onShowLog = { screen = Screen.LOG }, onBack = goHome)
            Screen.LOG -> LogScreen(onBack = { screen = Screen.SETTINGS })
        }
        }
    } }
}

package app.cams.client.ui

import app.cams.client.data.ApiException
import androidx.compose.runtime.CompositionLocalProvider
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.cams.client.data.AspectCache
import app.cams.client.data.Connection
import app.cams.client.data.LayoutOverride
import app.cams.client.data.ServerSettings
import app.cams.client.domain.Restored

@Composable
fun Root(settings: ServerSettings) {
    val context = LocalContext.current
    val network = remember { networkId(context) }
    val restored = remember { settings.load() }
    var connection by remember { mutableStateOf((restored as? Restored.Ok)?.config?.let { Connection(it, settings.sessions, network) }) }
    // Shown in the setup form: the stored address when the settings could not be used, or the server being changed.
    var setupAddress by remember { mutableStateOf((restored as? Restored.NeedsSetup)?.address.orEmpty()) }
    // After a setup, the new server's cameras are offered for arranging before the Live screen.
    var arrangePending by rememberSaveable { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }
    val hints = remember { HintRegistry(context.getSharedPreferences("ui", Context.MODE_PRIVATE)) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
      CompositionLocalProvider(LocalHints provides hints) {
        Box(Modifier.fillMaxSize().systemBarsPadding()) {
            val current = connection
            if (current == null) {
                SetupScreen(initialAddress = setupAddress, save = settings::save, onConnected = { connection = Connection(it, settings.sessions, network); arrangePending = true }, onShowLog = { showLog = true })
                // Over the setup, not instead of it: what was typed there stays.
                if (showLog) Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    BackHandler { showLog = false }
                    LogScreen(onBack = { showLog = false })
                }
            } else if (arrangePending) {
                ArrangeScreen(current, onDone = { arrangePending = false })
            } else {
                MainScreen(current, onShowHints = { hints.reset() }, onConfigChanged = { changed ->
                    // Same server, new away address: saved, and a new Connection so both addresses are used from now on.
                    // Saving can fail (the phone's key store); then nothing changes and the dialog says why.
                    try {
                        settings.save(changed)
                        current.close()
                        connection = Connection(changed, settings.sessions, network)
                        null
                    } catch (e: ApiException) {
                        Words.error(e)
                    }
                }, onChangeServer = {
                    setupAddress = current.config.baseUrl
                    current.close()
                    settings.clear()
                    AspectCache.clear()
                    LayoutOverride.clear()
                    connection = null
                })
            }
        }
        // Outside the padded box: hints are placed in window coordinates.
        if (connection != null && !arrangePending) HintOverlay(hints)
      }
    }
}

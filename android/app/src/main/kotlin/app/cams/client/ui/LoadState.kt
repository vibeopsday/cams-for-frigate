package app.cams.client.ui

import app.cams.client.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cams.client.data.ApiException

/** Result of an async load, shared by all screens. */
sealed interface Loaded<out T> {
    data object Loading : Loaded<Nothing>
    data class Error(val message: String) : Loaded<Nothing>
    data class Ok<T>(val value: T) : Loaded<T>
}

suspend fun <T> load(block: suspend () -> T): Loaded<T> =
    try { Loaded.Ok(block()) } catch (e: ApiException) { Loaded.Error(Words.error(e)) }

private const val AUTO_RETRY_MS = 15_000L

/** What a background refresh leaves on screen: fresh data, or the old data when the refresh failed. */
fun <T> afterRefresh(current: Loaded<T>, fresh: Loaded<T>): Loaded<T> =
    if (current is Loaded.Ok && fresh is Loaded.Error) current else fresh

/**
 * Runs block whenever key changes and exposes its progress. When the app returns to the foreground or a network
 * becomes available, a failed load is retried and a successful one is refreshed in place (no Loading in between).
 * A failed load is also retried every few seconds, so a lost connection never leaves a screen stuck on an error.
 */
@Composable
fun <T> loadAsState(key: Any?, block: suspend () -> T): State<Loaded<T>> {
    val state = remember(key) { mutableStateOf<Loaded<T>>(Loaded.Loading) }
    var retry by remember(key) { mutableIntStateOf(0) }
    LaunchedEffect(key, retry) { state.value = load(block) }
    val reconnect = LocalReconnect.current
    val firstReconnect = remember(key) { reconnect }
    LaunchedEffect(reconnect) {
        when (val current = state.value) {
            is Loaded.Error -> retry++
            is Loaded.Ok -> if (reconnect != firstReconnect) {
                val next = afterRefresh(current, load(block))
                if (next != state.value) state.value = next
            }
            Loaded.Loading -> Unit
        }
    }
    LaunchedEffect(state.value is Loaded.Error, retry) {
        if (state.value is Loaded.Error) {
            delay(AUTO_RETRY_MS)
            retry++
        }
    }
    return state
}

@Composable
fun LoadingBox() {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(Modifier.padding(32.dp))
    }
}

@Composable
fun ErrorBox(message: String, onRetry: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        FilledTonalButton(onClick = onRetry, modifier = Modifier.padding(top = 12.dp)) { Text(stringResource(R.string.retry)) }
    }
}

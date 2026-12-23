package app.cams.client.ui

import android.net.ConnectivityManager
import android.net.Network
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import app.cams.client.data.Connection
import kotlinx.coroutines.launch

/**
 * Changes every time the app comes back to the foreground or a network becomes available. Screens that failed to load
 * (or whose video stopped) use it to try again by themselves instead of waiting for a manual retry.
 */
val LocalReconnect = compositionLocalOf { 0 }

@Composable
fun ProvideReconnect(content: @Composable () -> Unit) {
    var tick by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    DisposableEffect(context) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                tick++
            }
        }
        manager.registerDefaultNetworkCallback(callback)
        onDispose { manager.unregisterNetworkCallback(callback) }
    }
    val view = LocalView.current
    val owner = remember(view) { view.context.findActivity() as? LifecycleOwner }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) tick++ }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }
    CompositionLocalProvider(LocalReconnect provides tick, content = content)
}

/**
 * Drops the idle pooled connections of [connection] when the app leaves the foreground and again when it comes back,
 * so requests made after a pause open fresh connections instead of waiting on dead ones.
 */
@Composable
fun DropStaleConnections(connection: Connection) {
    val view = LocalView.current
    val owner = remember(view) { view.context.findActivity() as? LifecycleOwner } ?: return
    val scope = rememberCoroutineScope()
    DisposableEffect(owner, connection) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_START) {
                scope.launch { connection.dropIdleConnections() }
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

/** True while the app is in the foreground (its activity is resumed). */
@Composable
fun rememberResumed(): State<Boolean> {
    val view = LocalView.current
    val owner = remember(view) { view.context.findActivity() as? LifecycleOwner }
    val state = remember(owner) { mutableStateOf(owner?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) ?: true) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> state.value = true
                Lifecycle.Event.ON_PAUSE -> state.value = false
                else -> Unit
            }
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose { owner?.lifecycle?.removeObserver(observer) }
    }
    return state
}

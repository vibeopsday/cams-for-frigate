package app.cams.client.ui

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

private fun NetworkCapabilities.isWifiLike() =
    hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)

private fun ConnectivityManager.isOnWifi() = getNetworkCapabilities(activeNetwork)?.isWifiLike() ?: false

/** True while the device's default network is Wi-Fi or Ethernet; updates when the network changes. */
@Composable
fun rememberOnWifi(): State<Boolean> {
    val context = LocalContext.current
    val manager = remember { context.getSystemService(ConnectivityManager::class.java) }
    val state = remember { mutableStateOf(manager.isOnWifi()) }
    DisposableEffect(manager) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                state.value = capabilities.isWifiLike()
            }

            override fun onLost(network: Network) {
                state.value = manager.isOnWifi()
            }
        }
        manager.registerDefaultNetworkCallback(callback)
        onDispose { manager.unregisterNetworkCallback(callback) }
    }
    return state
}

package app.cams.client.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import app.cams.client.data.Connection
import kotlinx.coroutines.delay

/**
 * Loads an image through the authenticated client. With refreshMs it reloads periodically while on screen and the
 * app is in the foreground, and at once when the app comes back, so a picture is never left stale after a pause.
 */
@Composable
fun AuthImage(connection: Connection, url: String, modifier: Modifier = Modifier, refreshMs: Long? = null, contentScale: ContentScale = ContentScale.Crop, background: Color? = null, onLoaded: (Bitmap) -> Unit = {}) {
    var bitmap by remember(url) { mutableStateOf(connection.cachedBitmap(url)) }
    val latestOnLoaded by rememberUpdatedState(onLoaded)
    val resumed by rememberResumed()
    // A one-off picture loads once; a refreshing one restarts (loading at once) whenever the app comes back.
    val running = refreshMs == null || resumed
    LaunchedEffect(url, refreshMs, running) {
        if (!running) return@LaunchedEffect
        while (true) {
            connection.loadBitmap(url)?.let {
                bitmap = it
                latestOnLoaded(it)
            }
            if (refreshMs == null) break
            delay(refreshMs)
        }
    }
    Box(modifier.background(background ?: MaterialTheme.colorScheme.surfaceContainerHigh)) {
        // Wrapped once per loaded picture, not on every recomposition.
        val image = remember(bitmap) { bitmap?.asImageBitmap() }
        image?.let {
            Image(it, contentDescription = null, contentScale = contentScale, modifier = Modifier.matchParentSize())
        }
    }
}

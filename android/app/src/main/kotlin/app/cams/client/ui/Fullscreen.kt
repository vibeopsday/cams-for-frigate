package app.cams.client.ui

import app.cams.client.R
import androidx.compose.ui.res.stringResource
import android.app.Activity
import androidx.activity.compose.BackHandler
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.ContextWrapper
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

@Composable
fun isLandscape() = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

internal fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Lets a screen force landscape (its "full screen" layout) or return to portrait from a button, even when the phone's
 * auto-rotate is off. It only changes this app's requested orientation, never a system setting.
 */
class OrientationControl(private val activity: Activity?) {
    private var leavingFullscreen = false

    fun enterFullscreen() {
        leavingFullscreen = false
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    fun exitFullscreen() {
        leavingFullscreen = true
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }

    /** After returning to portrait the lock is dropped, so normal auto-rotate behaviour resumes. */
    fun onOrientationChanged(landscape: Boolean) {
        if (leavingFullscreen && !landscape) release()
    }

    fun release() {
        leavingFullscreen = false
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
}

@Composable
fun rememberOrientationControl(): OrientationControl {
    val view = LocalView.current
    val control = remember(view) { OrientationControl(view.context.findActivity()) }
    val landscape = isLandscape()
    LaunchedEffect(landscape) { control.onOrientationChanged(landscape) }
    DisposableEffect(control) { onDispose { control.release() } }
    return control
}

/** Round semi-transparent button for over-video use: enter full screen, or exit it when [exit] is true. */
@Composable
fun FullscreenButton(exit: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onClick, modifier = modifier.padding(4.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape)) {
        Icon(
            if (exit) Icons.FullscreenExit else Icons.Fullscreen,
            contentDescription = stringResource(if (exit) R.string.exit_full_screen else R.string.full_screen), tint = Color.White,
        )
    }
}

/** Full screen of a camera's page. [active]: the phone is turned sideways, or a portrait camera fills the upright screen. */
class Fullscreen(val active: Boolean, private val onToggle: (Boolean) -> Unit) {
    /** A portrait camera goes full screen as it is: turning the phone would only make its picture smaller. */
    fun toggle(portraitCamera: Boolean) = onToggle(portraitCamera)
}

/** Held by the camera's page, above the live picture and the recordings, so that going from one to the other keeps it. */
@Composable
fun rememberFullscreen(): Fullscreen {
    var upright by remember { mutableStateOf(false) }
    val sideways = isLandscape()
    val orientation = rememberOrientationControl()
    BackHandler(enabled = upright) { upright = false }
    FullscreenEffect(sideways || upright)
    return Fullscreen(sideways || upright) { portraitCamera ->
        when {
            sideways || upright -> {
                upright = false
                if (sideways) orientation.exitFullscreen()
            }
            portraitCamera -> upright = true
            else -> orientation.enterFullscreen()
        }
    }
}

/** Hides the status and navigation bars while enabled (swipe from the edge shows them briefly). */
@Composable
fun FullscreenEffect(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(enabled) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (enabled && controller != null) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

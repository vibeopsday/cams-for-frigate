package app.cams.client.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.cams.client.domain.CameraLayout

// The parts of a camera's page, the same for the live picture and the recordings, so nothing moves between them.

/** The controls have their own place under the picture, so they are always shown. */
internal val CameraLayout.controlsUnderPicture: Boolean get() = picture != null

internal val CameraLayout.timelineHeight: Dp get() = timeline.dp - TIMELINE_PADDING * 2

internal fun Modifier.cameraHeader(layout: CameraLayout): Modifier =
    fillMaxWidth().background(if (layout.controlsUnderPicture) Color.Black else Color.Black.copy(alpha = 0.5f))
        .height(CameraLayout.HEADER.dp).padding(horizontal = 8.dp)

internal fun Modifier.cameraPicture(layout: CameraLayout): Modifier =
    layout.picture?.let { padding(top = CameraLayout.HEADER.dp).fillMaxWidth().height(it.dp) } ?: fillMaxSize()

/** Where the picture's gestures work: with the controls under it, all the way down to them. */
internal fun Modifier.cameraTouchArea(layout: CameraLayout): Modifier =
    if (layout.controlsUnderPicture) padding(top = CameraLayout.HEADER.dp, bottom = layout.controlsTop.dp).fillMaxSize() else fillMaxSize()

/** The time row and the timeline; to be aligned to the bottom of the page. */
@Composable
internal fun Modifier.cameraControls(layout: CameraLayout): Modifier {
    val raised = padding(bottom = layout.lift.dp).fillMaxWidth()
    return if (layout.controlsUnderPicture) raised else raised.background(MaterialTheme.colorScheme.background.copy(alpha = 0.85f))
}

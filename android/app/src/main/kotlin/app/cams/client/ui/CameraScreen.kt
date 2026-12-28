package app.cams.client.ui

import app.cams.client.domain.HintPlace
import app.cams.client.domain.Hint
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.cams.client.data.Connection

internal val ZOOM_LEVELS = listOf(24f, 48f, 96f, 192f, 384f, 768f, 1536f, 3072f, 6144f, 12288f)
private const val DEFAULT_ZOOM = 192f
private const val MODE_FADE_MS = 200
private const val RECORDINGS_DEFER_MS = 1500L

/**
 * One page per camera that joins the live view and its recordings. It opens live (or on a recording, when given a
 * time); the timeline under the video ends at "now", so dragging it back leaves the live picture for the recordings
 * of the same camera, and the Live button comes back. Swiping the video changes the camera and keeps the mode and
 * the moment being watched.
 */
@Composable
fun CameraScreen(connection: Connection, cameras: List<String>, startIndex: Int, startTime: Long?, newAlert: Boolean, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    var index by remember { mutableIntStateOf(startIndex.coerceIn(0, cameras.lastIndex)) }
    var recordedAt by remember { mutableStateOf(startTime) }   // null means live
    var lastRecordedAt by remember { mutableLongStateOf(startTime ?: 0L) }
    recordedAt?.let { lastRecordedAt = it }
    var zoom by remember { mutableFloatStateOf(DEFAULT_ZOOM) }
    // What the timeline shows is loaded here and shared by both modes, so switching between them does not reload it.
    // In the live view the recordings are loaded a moment later, in the background, so the live picture starts first.
    ReportHintPlace(if (recordedAt == null) HintPlace.CAMERA_LIVE else HintPlace.CAMERA_RECORDING, cameras.size)
    val hints = LocalHints.current
    val timelineData = rememberLiveTimelineData(connection, cameras[index], deferMs = if (recordedAt == null) RECORDINGS_DEFER_MS else 0L)

    // The modes fade into each other instead of cutting.
    Crossfade(targetState = recordedAt != null, animationSpec = tween(MODE_FADE_MS), label = "mode") { recorded ->
        if (!recorded) {
            LivePage(
                connection, cameras, index, timelineData, zoom,
                onZoomChange = { zoom = it },
                onIndexChange = { if (it != index) hints?.markSeen(Hint.SWIPE_CAMERAS); index = it },
                onPlayRecorded = { hints?.markSeen(Hint.DRAG_TIMELINE); recordedAt = it },
                onClose = onClose,
            )
        } else {
            RecordedPlayer(
                connection, cameras[index], timelineData, recordedAt ?: lastRecordedAt, zoom,
                onZoomChange = { zoom = it },
                // Said of the alert that was opened, so not after moving to another camera.
                newAlert = newAlert && index == startIndex,
                onClose = onClose,
                onGoLive = { hints?.markSeen(Hint.BACK_TO_LIVE); recordedAt = null },
                onSwipeCamera = { direction, time ->
                    val next = (index + direction).coerceIn(0, cameras.lastIndex)
                    if (next != index) {
                        hints?.markSeen(Hint.SWIPE_CAMERAS)
                        index = next
                        recordedAt = time
                    }
                },
            )
        }
    }
}

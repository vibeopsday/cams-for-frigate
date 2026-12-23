package app.cams.client.ui

import app.cams.client.R
import androidx.compose.ui.res.stringResource
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp
import app.cams.client.data.Connection
import kotlinx.coroutines.flow.conflate
import java.time.Instant
import java.time.ZoneId

private const val FRAME_HEIGHT_PX = 180
private val BUBBLE_HEIGHT = 110.dp

private class Frame(val bitmap: Bitmap?)

/**
 * The recorded picture at [time], floating above the timeline's playhead while it is dragged. It takes no room in the
 * layout, so the panel does not move. Frigate cuts each picture out of the recordings, so only one is requested at a
 * time: the next one is for wherever the finger is by then.
 */
@Composable
internal fun ScrubPreview(connection: Connection, camera: String, time: Long, zone: ZoneId) {
    val latestTime by rememberUpdatedState(time)
    var frame by remember(camera) { mutableStateOf<Frame?>(null) }
    LaunchedEffect(camera) {
        snapshotFlow { latestTime }.conflate().collect {
            frame = Frame(connection.loadBitmap(connection.urls.recordingSnapshot(camera, it, FRAME_HEIGHT_PX), cache = false))
        }
    }
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier.fillMaxWidth().layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, 0) { placeable.place(0, -placeable.height) }
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.padding(bottom = 8.dp).height(BUBBLE_HEIGHT).aspectRatio(connection.cameraShape(camera))
                .clip(shape).background(Color.Black).border(2.dp, MaterialTheme.colorScheme.primary, shape),
            contentAlignment = Alignment.Center,
        ) {
            val current = frame
            val bitmap = current?.bitmap
            when {
                bitmap != null -> Image(bitmap.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                current != null -> Text(stringResource(R.string.no_picture), style = MaterialTheme.typography.labelSmall, color = Color.White)
                else -> CircularProgressIndicator(color = Color.White)
            }
            Text(
                Instant.ofEpochSecond(time).atZone(zone).format(CLOCK),
                style = MaterialTheme.typography.labelSmall, color = Color.White,
                modifier = Modifier.align(Alignment.BottomCenter).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 6.dp),
            )
        }
    }
}

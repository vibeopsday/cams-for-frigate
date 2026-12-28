package app.cams.client.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.cams.client.R
import app.cams.client.data.Connection
import app.cams.client.domain.ReviewItem

/** Pieces of an alert shown both in the Events list and under the Live grid. */

/** The alert's picture. A portrait camera's picture is shown whole on black, not cut to the landscape box. */
@Composable
internal fun AlertThumbnail(connection: Connection, item: ReviewItem, modifier: Modifier) {
    val eventId = item.thumbEventId
    if (eventId == null) {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
        return
    }
    val portraitCamera = connection.cameraShape(item.camera) < 1f
    AuthImage(
        connection, connection.urls.eventThumbnail(eventId), modifier,
        contentScale = if (portraitCamera) ContentScale.Fit else ContentScale.Crop,
        background = if (portraitCamera) Color.Black else null,
    )
}

/** Duration and zones, e.g. "12s · front porch". */
internal fun alertDetails(item: ReviewItem): String {
    val duration = item.end?.minus(item.start)?.let { "${it}s" } ?: Words.inProgress()
    val zones = item.zones.joinToString { it.replace('_', ' ') }.ifEmpty { null }
    return listOfNotNull(duration, zones).joinToString(" · ")
}

/** Marks an alert this Frigate user has not opened yet. */
@Composable
internal fun NewPill(text: String = stringResource(R.string.new_badge)) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primary).padding(horizontal = 8.dp, vertical = 2.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimary)
    }
}

/** "3 new"; a first start can find hundreds, so it stops at "99+". */
@Composable
internal fun newCountText(count: Int): String =
    pluralStringResource(R.plurals.new_count, count, if (count > MAX_COUNT) "$MAX_COUNT+" else "$count")

private const val MAX_COUNT = 99

@Composable
internal fun Pill(text: String) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.primaryContainer).padding(horizontal = 8.dp, vertical = 2.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

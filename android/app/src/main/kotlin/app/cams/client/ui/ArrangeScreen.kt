package app.cams.client.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.cams.client.R
import app.cams.client.data.Connection
import app.cams.client.domain.showArrange

/**
 * Shown once after a setup: the cameras of the new server, to place in the two columns of the Live grid. With fewer
 * than two cameras there is nothing to arrange and it closes by itself; a camera list that cannot load closes it too
 * (the editor stays in Settings).
 */
@Composable
fun ArrangeScreen(connection: Connection, onDone: () -> Unit) {
    BackHandler(onBack = onDone)
    val cameras by loadAsState(Unit) { connection.api.cameras() }
    val c = cameras
    LaunchedEffect(c) {
        if (c is Loaded.Error || (c is Loaded.Ok && !showArrange(c.value.size))) onDone()
    }
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.arrange_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.arrange_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            when (c) {
                is Loaded.Ok -> CameraArranger(c.value, connection)
                else -> LoadingBox()
            }
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onDone, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.skip)) }
            Button(onClick = onDone, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.done)) }
        }
    }
}

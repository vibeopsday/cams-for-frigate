package app.cams.client.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.cams.client.R
import app.cams.client.data.FrigateProber
import app.cams.client.domain.AwayLoginProblem
import app.cams.client.domain.ProbeOutcome
import app.cams.client.domain.ServerConfig
import app.cams.client.domain.awayLoginProblem

/** The "Different address when away" box and, when ticked, the field for that address. */
@Composable
internal fun AwayField(ticked: Boolean, onTicked: (Boolean) -> Unit, text: String, onText: (String) -> Unit, enabled: Boolean, error: String?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().toggleable(ticked, enabled = enabled, role = Role.Checkbox, onValueChange = onTicked),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = ticked, onCheckedChange = null, enabled = enabled)
            Text(stringResource(R.string.away_toggle), style = MaterialTheme.typography.bodyLarge)
        }
        if (ticked) {
            OutlinedTextField(
                value = text, onValueChange = onText, label = { Text(stringResource(R.string.remote_label)) },
                supportingText = { Text(error ?: stringResource(R.string.remote_hint), color = if (error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) },
                isError = error != null, singleLine = true, enabled = enabled, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            )
        }
    }
}

/** Result of checking an away address: usable, silent from here (may still be saved), or why it cannot be used. */
internal sealed interface AwayCheck {
    data object Ok : AwayCheck
    data class Silent(val message: String) : AwayCheck
    data class Refused(val message: String) : AwayCheck
}

/** Checks [url] like the home address, with the home login and no certificate pin (it needs a public certificate). */
internal suspend fun checkAway(context: Context, prober: FrigateProber, url: String, home: ServerConfig): AwayCheck {
    val result = prober.probe(url, home.username, home.password, pin = null)
    return when (result.outcome) {
        ProbeOutcome.OK -> AwayCheck.Ok
        ProbeOutcome.UNREACHABLE -> AwayCheck.Silent(context.getString(R.string.error_remote_unreachable))
        ProbeOutcome.UNTRUSTED_CERTIFICATE -> AwayCheck.Refused(context.getString(R.string.error_remote_untrusted))
        ProbeOutcome.LOGIN_REJECTED -> AwayCheck.Refused(context.getString(
            when (awayLoginProblem(homeHasCredentials = home.username.isNotEmpty())) {
                AwayLoginProblem.WRONG_LOGIN -> R.string.error_wrong_login
                AwayLoginProblem.HOME_HAS_NO_LOGIN -> R.string.error_away_needs_login
            },
        ))
        ProbeOutcome.NOT_FRIGATE -> AwayCheck.Refused(context.getString(R.string.error_not_frigate, url))
    }
}

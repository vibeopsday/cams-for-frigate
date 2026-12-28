package app.cams.client.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.cams.client.R
import app.cams.client.data.ApiException
import app.cams.client.data.FrigateProber
import app.cams.client.domain.ServerConfig
import app.cams.client.domain.SetupResult
import app.cams.client.domain.candidateAddresses
import app.cams.client.domain.findServer
import app.cams.client.domain.sendsCredentials
import app.cams.client.domain.AwayInput
import app.cams.client.domain.awayInput
import kotlinx.coroutines.launch
import java.net.URI

/** One line of the check list shown after an attempt: what worked (✓) and what did not (✗, with what to do). */
private data class CheckLine(val ok: Boolean, val text: String)

/** The home server found for what was typed in [typed] (address, user, password), so a retry after an away-address problem does not search again. */
private data class FoundServer(val config: ServerConfig, val typed: List<String>)

/** A certificate the user is asked to trust, for one address. */
private data class PendingTrust(val address: String, val fingerprint: String)

/**
 * Guided setup: the user types the IP or name, the app finds the working address, explains any failure in plain
 * words with what to do, and asks once before trusting a self-signed certificate.
 */
@Composable
fun SetupScreen(initialAddress: String, save: (ServerConfig) -> Unit, onConnected: (ServerConfig) -> Unit, onShowLog: () -> Unit) {
    // Kept across a language change (the activity is recreated); the password is not, so it never goes into saved state.
    var address by rememberSaveable { mutableStateOf(initialAddress) }
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var awayTicked by rememberSaveable { mutableStateOf(false) }
    var awayText by rememberSaveable { mutableStateOf("") }
    var awayError by remember { mutableStateOf<String?>(null) }
    // An away address that did not answer from here: the next tap saves it anyway.
    var silentAway by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf<String?>(null) }
    var lines by remember { mutableStateOf<List<CheckLine>>(emptyList()) }
    var trust by remember { mutableStateOf<PendingTrust?>(null) }
    var found by remember { mutableStateOf<FoundServer?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val prober = remember { FrigateProber() }

    fun text(@StringRes id: Int, vararg args: Any) = context.getString(id, *args)
    fun typed() = listOf(address, username, password)
    // Not state: read and set in the same tap, so a fast second tap is ignored and the setup finishes once.
    val finishing = remember { booleanArrayOf(false) }

    fun finish(config: ServerConfig) {
        if (finishing[0]) return
        finishing[0] = true
        try {
            save(config)
            onConnected(config)
        } catch (e: ApiException) {
            finishing[0] = false
            lines = listOf(CheckLine(false, Words.error(e)))
        }
    }

    /** The home server is known; adds the away address when the box asks for one. */
    fun withAway(server: FoundServer) {
        val config = server.config
        when (val away = awayInput(awayTicked, awayText, config.baseUrl, typedHome = address)) {
            AwayInput.None -> finish(config)
            // The home address typed again: one address, used everywhere. Not an error.
            AwayInput.SameAsHome -> { awayTicked = false; awayText = ""; finish(config) }
            AwayInput.Invalid -> awayError = text(R.string.error_remote_invalid)
            AwayInput.NotHttps -> awayError = text(R.string.error_remote_https)
            is AwayInput.Check -> if (silentAway == away.url) finish(config.copy(remoteUrl = away.url)) else scope.launch {
                checking = away.url
                val result = checkAway(context, prober, away.url, config)
                checking = null
                when (result) {
                    AwayCheck.Ok -> finish(config.copy(remoteUrl = away.url))
                    is AwayCheck.Silent -> { awayError = result.message; silentAway = away.url }
                    is AwayCheck.Refused -> awayError = result.message
                }
            }
        }
    }

    /** Runs the search; with [pinned] only that address is tried, with the certificate the user accepted. */
    fun attempt(pinned: PendingTrust? = null) {
        val user = username.trim()
        val candidates = pinned?.let { listOf(it.address) } ?: candidateAddresses(address)
        if (candidates.isEmpty()) {
            lines = listOf(CheckLine(false, text(R.string.setup_invalid_address)))
            return
        }
        lines = emptyList()
        scope.launch {
            val result = findServer(candidates, hadCredentials = user.isNotEmpty()) { candidate ->
                checking = candidate
                // The password never goes in clear text to an http address the app chose by itself.
                val send = sendsCredentials(candidate, address)
                prober.probe(candidate, if (send) user else "", if (send) password else "", pinned?.fingerprint)
            }
            checking = null
            lines = when (result) {
                is SetupResult.Found -> {
                    val send = sendsCredentials(result.address, address)
                    val config = ServerConfig(result.address, if (send) user else "", if (send) password else "", pinned != null, pinned?.fingerprint)
                    found = FoundServer(config, typed())
                    emptyList()
                }
                is SetupResult.NeedsTrust -> {
                    trust = PendingTrust(result.address, result.fingerprint)
                    emptyList()
                }
                is SetupResult.WrongLogin -> buildList {
                    add(CheckLine(true, text(R.string.check_found, result.address)))
                    if (result.address.startsWith("https://")) add(CheckLine(true, text(R.string.check_secure)))
                    val withheld = result.hadCredentials && !sendsCredentials(result.address, address)
                    add(CheckLine(false, text(when {
                        withheld -> R.string.error_login_over_http
                        result.hadCredentials -> R.string.error_wrong_login
                        else -> R.string.error_needs_login
                    })))
                }
                is SetupResult.NotFrigate -> listOf(CheckLine(false, text(R.string.error_not_frigate, result.address)))
                SetupResult.NothingAnswered -> listOf(CheckLine(false, text(R.string.error_nothing_answered, hostOf(candidates.first()))))
            }
            // After the list is cleared, so a problem with the away address or with saving stays on screen.
            if (result is SetupResult.Found) found?.let(::withAway)
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Box(Modifier.size(64.dp).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(Icons.Videocam, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.weight(1f))
            // Before anything else, so a new user can read the rest in their language.
            LanguageButton()
        }
        Text(stringResource(R.string.setup_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)

        val pending = trust
        if (pending != null) {
            BackHandler { trust = null }
            TrustCard(
                pending,
                onTrust = { trust = null; attempt(pinned = pending) },
                onCancel = { trust = null },
            )
            return@Column
        }

        Text(stringResource(R.string.setup_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val busy = checking != null
        OutlinedTextField(
            value = address, onValueChange = { address = it }, label = { Text(stringResource(R.string.setup_server)) },
            singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        )
        AwayField(
            awayTicked, onTicked = { awayTicked = it; awayError = null; silentAway = null },
            awayText, onText = { awayText = it; awayError = null; silentAway = null }, enabled = !busy, error = awayError,
        )
        OutlinedTextField(
            value = username, onValueChange = { username = it }, label = { Text(stringResource(R.string.setup_username)) },
            singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        )
        OutlinedTextField(
            value = password, onValueChange = { password = it }, label = { Text(stringResource(R.string.setup_password)) },
            singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth(),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        )
        if (lines.isNotEmpty()) CheckList(lines)
        checking?.let {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(stringResource(R.string.setup_checking, it), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Button(enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp), onClick = {
            // A wrong away address is reported before anything is searched.
            when (awayInput(awayTicked, awayText, home = "", typedHome = address)) {
                AwayInput.Invalid -> awayError = text(R.string.error_remote_invalid)
                AwayInput.NotHttps -> awayError = text(R.string.error_remote_https)
                else -> found?.takeIf { it.typed == typed() }?.let(::withAway) ?: attempt()
            }
        }) {
            Text(stringResource(if (silentAway != null) R.string.save_anyway else R.string.setup_connect))
        }
        // Here too: a phone that cannot connect never gets to Settings.
        if (lines.any { !it.ok }) TextButton(onClick = onShowLog, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.log_title)) }
    }
}

private fun hostOf(address: String): String = try { URI(address).host ?: address } catch (_: Exception) { address }

@Composable
private fun CheckList(lines: List<CheckLine>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        lines.forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // The mark is a character, not only a colour, so it reads the same for everyone.
                Text(if (line.ok) "✓" else "✗", fontWeight = FontWeight.Bold, color = if (line.ok) Status.recorded else MaterialTheme.colorScheme.error)
                Text(line.text, style = MaterialTheme.typography.bodyMedium, color = if (line.ok) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun TrustCard(pending: PendingTrust, onTrust: () -> Unit, onCancel: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.trust_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(pending.address, style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.trust_text), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.trust_fingerprint), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(pending.fingerprint, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onTrust) { Text(stringResource(R.string.trust_accept)) }
                OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
}

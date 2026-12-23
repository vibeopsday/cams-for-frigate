package app.cams.client.domain

import java.net.URI

/**
 * The addresses to try for what the user typed, most likely first. Typed with a scheme: only that. Without a scheme
 * but with a port or a path: https, then http (plain HTTP to Frigate's TLS port gets an HTML error page that would
 * look like "not Frigate"). Only a name or an IP: Frigate's two usual ports, then the default ones.
 */
fun candidateAddresses(input: String): List<String> {
    val typed = input.trim()
    if ("://" in typed) return listOfNotNull(normalizeBaseUrl(typed))
    val plain = normalizeBaseUrl(typed) ?: return emptyList()
    val uri = URI(plain)
    val bare = uri.port == -1 && uri.rawPath.isNullOrEmpty()
    val raw = if (bare) {
        val host = uri.host
        listOf("https://$host:8971", "http://$host:5000", "https://$host", "http://$host")
    } else {
        listOf("https://${plain.removePrefix("http://")}", plain)
    }
    return raw.mapNotNull(::normalizeBaseUrl).distinct()
}

enum class ProbeOutcome { UNREACHABLE, UNTRUSTED_CERTIFICATE, LOGIN_REJECTED, NOT_FRIGATE, OK }

/** What one address answered. [fingerprint] is set for an untrusted certificate, [cameras] when OK. */
data class ProbeResult(val address: String, val outcome: ProbeOutcome, val fingerprint: String? = null, val cameras: Int = 0)

/** Where the search for the server ended. */
sealed interface SetupResult {
    data class Found(val address: String, val cameras: Int) : SetupResult
    data class NeedsTrust(val address: String, val fingerprint: String) : SetupResult
    data class WrongLogin(val address: String, val hadCredentials: Boolean) : SetupResult
    data class NotFrigate(val address: String) : SetupResult
    data object NothingAnswered : SetupResult
}

/**
 * Tries the candidates in order and stops at the first decisive answer: a Frigate server (found, wrong login, or a
 * certificate to confirm). Addresses that do not answer are skipped; something that answers but is not Frigate is
 * reported only if nothing better turns up.
 */
suspend fun findServer(candidates: List<String>, hadCredentials: Boolean, probe: suspend (String) -> ProbeResult): SetupResult {
    var notFrigate: String? = null
    for (address in candidates) {
        val result = probe(address)
        when (result.outcome) {
            ProbeOutcome.UNREACHABLE -> Unit
            ProbeOutcome.NOT_FRIGATE -> if (notFrigate == null) notFrigate = address
            ProbeOutcome.UNTRUSTED_CERTIFICATE -> return SetupResult.NeedsTrust(address, result.fingerprint.orEmpty())
            ProbeOutcome.LOGIN_REJECTED -> return SetupResult.WrongLogin(address, hadCredentials)
            ProbeOutcome.OK -> return SetupResult.Found(address, result.cameras)
        }
    }
    return notFrigate?.let { SetupResult.NotFrigate(it) } ?: SetupResult.NothingAnswered
}

/**
 * Whether the username and password may be sent to [candidate]: always over https; over plain http only when the user
 * typed that http address themselves. An http address the app tried on its own (because https did not answer) never
 * gets the password in clear text.
 */
fun sendsCredentials(candidate: String, typed: String): Boolean =
    candidate.startsWith("https://") || typed.trim().startsWith("http://")

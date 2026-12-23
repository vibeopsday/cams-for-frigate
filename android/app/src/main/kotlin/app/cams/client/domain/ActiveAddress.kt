package app.cams.client.domain

import java.net.URI

/** The address to use now: home while it answers; the away address only when home is silent and one is set. */
fun chooseAddress(home: String, remote: String?, homeAnswers: Boolean): String =
    if (homeAnswers || remote == null) home else remote

/** What the away field of the setup form asks for. */
sealed interface AwayInput {
    /** One address, used everywhere. */
    data object None : AwayInput
    /** The home address typed again: also one address, used everywhere. */
    data object SameAsHome : AwayInput
    data object Invalid : AwayInput
    data object NotHttps : AwayInput
    /** A different address, still to be checked. */
    data class Check(val url: String) : AwayInput
}

/**
 * Reads the "Different address when away" box and its field against the [home] address the app found from what
 * was typed as home ([typedHome]). The same text as the home field, or one of the addresses tried for it, is the
 * home server: one address, used everywhere.
 */
fun awayInput(ticked: Boolean, typed: String, home: String, typedHome: String = ""): AwayInput {
    val trimmed = typed.trim()
    if (!ticked || trimmed.isEmpty()) return AwayInput.None
    fun plain(text: String) = text.trim().trimEnd('/').lowercase()
    if (typedHome.isNotBlank() && plain(trimmed) == plain(typedHome)) return AwayInput.SameAsHome
    val away = normalizeBaseUrl(if ("://" in trimmed) trimmed else "https://$trimmed") ?: return AwayInput.Invalid
    val homeUrl = normalizeBaseUrl(home)
    return when {
        homeUrl != null && sameServer(away, homeUrl) -> AwayInput.SameAsHome
        candidateAddresses(typedHome).any { sameServer(away, it) } -> AwayInput.SameAsHome
        !away.startsWith("https://") -> AwayInput.NotHttps
        else -> AwayInput.Check(away)
    }
}

/** Same scheme, host (any case), port (the default one written or not) and path. */
private fun sameServer(a: String, b: String): Boolean {
    fun key(url: String): List<Any> {
        val u = URI(url)
        val port = if (u.port != -1) u.port else if (u.scheme == "https") 443 else 80
        return listOf(u.scheme.lowercase(), u.host.lowercase(), port, u.path.orEmpty().trimEnd('/'))
    }
    return key(a) == key(b)
}

/**
 * Whether an answer given without a login is Frigate's own: the version text (servers without login) or the web page
 * (servers with login). Used over plain http, where no certificate proves the server.
 */
fun isFrigateVersion(body: String): Boolean = FRIGATE_VERSION.matches(body.trim())
fun isFrigatePage(html: String): Boolean = "<title>Frigate</title>" in html

/** What Frigate's /api/version answers, e.g. "0.18.4-e078001". */
private val FRIGATE_VERSION = Regex("""\d+\.\d+(\.\d+)?(-[0-9A-Za-z.]+)?""")

enum class AwayLoginProblem { WRONG_LOGIN, HOME_HAS_NO_LOGIN }

/**
 * Why the away address refused the login. Its check sends the credentials of the home setup; when the home address
 * was set up without any (e.g. found over plain http, where the password is not sent), it is not a wrong password.
 */
fun awayLoginProblem(homeHasCredentials: Boolean): AwayLoginProblem =
    if (homeHasCredentials) AwayLoginProblem.WRONG_LOGIN else AwayLoginProblem.HOME_HAS_NO_LOGIN

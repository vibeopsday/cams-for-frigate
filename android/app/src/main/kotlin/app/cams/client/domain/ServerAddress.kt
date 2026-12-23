package app.cams.client.domain

import java.net.URI

/** Turns user input into a base URL without trailing slash, or null if it is not a usable http(s) address. */
fun normalizeBaseUrl(input: String): String? {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return null
    val withScheme = if ("://" in trimmed) trimmed else "http://$trimmed"
    val uri = try { URI(withScheme) } catch (_: Exception) { return null }
    if (uri.scheme != "http" && uri.scheme != "https") return null
    if (uri.host.isNullOrEmpty()) return null
    // Credentials belong in the login fields (stored encrypted), never in the address (stored as plain text).
    if (uri.rawUserInfo != null) return null
    if (uri.query != null || uri.fragment != null) return null
    return withScheme.trimEnd('/')
}

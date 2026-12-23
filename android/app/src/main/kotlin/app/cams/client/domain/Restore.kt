package app.cams.client.domain

/** What the stored settings allow at start-up. */
sealed interface Restored {
    /** Nothing stored: first start. */
    data object Empty : Restored

    /** Something is stored but cannot be used as is; set up again, starting from [address]. */
    data class NeedsSetup(val address: String) : Restored

    data class Ok(val config: ServerConfig) : Restored
}

/**
 * Builds the server settings from what was stored. A stored password that cannot be decrypted (e.g. the phone's key
 * was reset) asks for setup again instead of silently becoming an empty password, and so does a "trust this
 * certificate" setting without a pinned certificate (left from versions that trusted any certificate).
 */
fun restoreConfig(url: String?, user: String, storedPassword: String?, decryptedPassword: String?, trust: Boolean, pin: String?, remote: String? = null): Restored {
    if (url == null) return Restored.Empty
    if (storedPassword != null && decryptedPassword == null) return Restored.NeedsSetup(url)
    if (trust && pin == null) return Restored.NeedsSetup(url)
    return Restored.Ok(ServerConfig(url, user, decryptedPassword.orEmpty(), trust, pin, remote))
}

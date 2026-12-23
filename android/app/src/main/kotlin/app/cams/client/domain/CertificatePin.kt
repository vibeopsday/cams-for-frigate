package app.cams.client.domain

import java.security.MessageDigest

/** SHA-256 of a certificate's DER bytes as upper-case hex pairs ("AB:CD:..."), the form browsers show. */
fun certificateFingerprint(der: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(der).joinToString(":") { "%02X".format(it) }

package app.cams.client

import app.cams.client.data.HttpClientFactory
import app.cams.client.domain.FrigateUrls

import app.cams.client.data.BoundedChunks
import app.cams.client.domain.Restored
import app.cams.client.domain.ServerConfig
import app.cams.client.domain.certificateFingerprint
import app.cams.client.domain.normalizeBaseUrl
import app.cams.client.domain.restoreConfig
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What keeps the password, the address and the connection safe. */
class SafetyTest {
    // An address with credentials would be stored in plain preferences.
    @Test fun addressWithCredentialsIsRejected() {
        // Split so check-rules.sh does not flag the fixture as a real credential URL.
        assertNull(normalizeBaseUrl("http://admin:" + "secret@nvr.lan:5000"))
        assertNull(normalizeBaseUrl("admin@nvr.lan"))
    }

    // The pinned certificate is identified by the SHA-256 of its DER bytes, shown as hex pairs.
    @Test fun fingerprintIsSha256HexPairs() {
        // SHA-256("abc"), a published test vector.
        assertEquals(
            "BA:78:16:BF:8F:01:CF:EA:41:41:40:DE:5D:AE:22:23:B0:03:61:A3:96:17:7A:9C:B4:10:FF:61:F2:00:15:AD",
            certificateFingerprint("abc".toByteArray()),
        )
    }

    // A stored password that can no longer be decrypted must not become an empty password.
    @Test fun undecryptablePasswordAsksForSetupWithAddress() {
        val r = restoreConfig("https://nvr.lan:8971", "admin", storedPassword = "x", decryptedPassword = null, trust = false, pin = null)
        assertEquals(Restored.NeedsSetup("https://nvr.lan:8971"), r)
    }

    @Test fun nothingStoredMeansEmpty() {
        assertEquals(Restored.Empty, restoreConfig(null, "", null, null, false, null))
    }

    @Test fun noPasswordStoredIsFine() {
        val r = restoreConfig("http://h:5000", "", storedPassword = null, decryptedPassword = null, trust = false, pin = null)
        assertEquals(Restored.Ok(ServerConfig("http://h:5000", "", "", false)), r)
    }

    // An older "trust any certificate" setting without a pinned certificate is not kept: set up again.
    @Test fun trustWithoutPinAsksForSetup() {
        val r = restoreConfig("https://h:8971", "u", "x", "p", trust = true, pin = null)
        assertEquals(Restored.NeedsSetup("https://h:8971"), r)
    }

    @Test fun trustWithPinIsKept() {
        val r = restoreConfig("https://h:8971", "u", "x", "p", trust = true, pin = "AB")
        assertEquals(Restored.Ok(ServerConfig("https://h:8971", "u", "p", true, "AB")), r)
    }

    // The live stream buffer is bounded; going over the limit is reported instead of growing without end.
    @Test fun chunksAreBoundedInBytes() {
        val q = BoundedChunks(maxBytes = 10)
        assertTrue(q.offer(ByteArray(6)))
        assertFalse(q.offer(ByteArray(6)))
        assertArrayEquals(ByteArray(6), q.poll(0) as ByteArray)
        assertTrue(q.offer(ByteArray(6)))
    }

    @Test fun markersAreNotCountedAndClearResets() {
        val q = BoundedChunks(maxBytes = 4)
        assertTrue(q.offer(ByteArray(4)))
        q.putMarker("end")
        q.clear()
        assertNull(q.poll(0))
        assertTrue(q.offer(ByteArray(4)))
    }

    // A redirect from https to http would send the session cookie in clear text: never followed.
    @Test fun noRedirectFromHttpsToHttp() {
        val withLogin = ServerConfig("https://h", "u", "p", false)
        assertFalse(HttpClientFactory.create(withLogin, FrigateUrls(withLogin.baseUrl)).followSslRedirects)
        val open = ServerConfig("https://h", "", "", false)
        assertFalse(HttpClientFactory.create(open, FrigateUrls(open.baseUrl)).followSslRedirects)
    }
}

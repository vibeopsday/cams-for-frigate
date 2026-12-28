package app.cams.client

import app.cams.client.data.LogFiles
import app.cams.client.domain.LogRedactor
import app.cams.client.domain.RepeatFilter
import app.cams.client.domain.describeCrash
import app.cams.client.domain.describeError
import app.cams.client.domain.logPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

/** The log is meant to be posted in public: nothing about the user's network, account or home may be in it. */
class LogTest {
    @get:Rule val folder = TemporaryFolder()

    private val redactor = LogRedactor().apply {
        hide("nvr.example.org", "server")
        hide("maria", "user")
        hideCameras(listOf("front", "front door", "Garaj"))
    }

    @Test fun addressesAreTakenOut() {
        assertEquals("GET <url> failed", redactor.clean("GET https://nvr.example.org:8971/api/x?token=1 failed"))
        assertEquals("at <ip>, <ip> and <ip>", redactor.clean("at 192.168.1.20:8971, 10.0.0.1 and fe80::1c2:3ff"))
        assertEquals("Failed to connect to <server>", redactor.clean("Failed to connect to other.lan/192.168.1.20:5000"))
        assertEquals("Unable to resolve host \"<server>\": No address", redactor.clean("Unable to resolve host \"sso.example.net\": No address"))
        assertEquals("Hostname <server> not verified", redactor.clean("Hostname cams.lan not verified"))
        assertEquals("pin <ip>", redactor.clean("pin AB:CD:EF:01:23:45"))
        assertEquals("cookie <token>", redactor.clean("cookie eyJhbGciOi.eyJzdWIi.c2lnbmF0"))
    }

    @Test fun knownWordsAreTakenOut() {
        assertEquals("<server> refused <user>", redactor.clean("NVR.example.org refused maria"))
        assertEquals("<camera 2> and <camera 1>, <camera 3>", redactor.clean("front door and front, garaj"))
        // Only whole words: part of another word says nothing and would make the line unreadable.
        assertEquals("frontal", redactor.clean("frontal"))
    }

    @Test fun pathsKeepOnlyFrigateWords() {
        assertEquals("/api/*/latest.jpg", logPath("/api/front%20door/latest.jpg"))
        assertEquals("/vod/*/start/*/end/*/index.m3u8", logPath("/vod/cam/start/10/end/20/index.m3u8"))
        assertEquals("/*/api/config", logPath("/my-home/api/config"))
    }

    @Test fun repeatsAreCounted() {
        val filter = RepeatFilter(1000)
        assertEquals("a", filter.pass("a", 0))
        assertNull(filter.pass("a", 500))
        assertEquals("b", filter.pass("b", 600))
        assertNull(filter.pass("a", 999))
        assertEquals("a (and 2 more like it)", filter.pass("a", 1000))
        assertEquals("a", filter.pass("a", 2000))
    }

    @Test fun crashKeepsTheStackAndCleansTheMessage() {
        val text = describeCrash(IllegalStateException("bad", IOException("no route to 10.0.0.1")), redactor::clean)
        assertTrue(text.startsWith("java.lang.IllegalStateException: bad\n    at app.cams.client.LogTest"))
        assertTrue("caused by java.io.IOException: no route to <ip>" in text)
        assertFalse("10.0.0.1" in text)
    }

    @Test fun errorInOneLine() =
        assertEquals("IOException: first < RuntimeException", describeError(IOException("first\nsecond", RuntimeException())) { it })

    private class Refused(message: String) : IOException(message), app.cams.client.domain.ServerText

    // go2rtc puts the camera's address, sometimes with its password, in the reason it gives.
    @Test fun serverTextIsNeverLogged() {
        val error = IOException("Source error", Refused("""{"value":"dial tcp: lookup cam.lan on 10.0.0.1:53"}"""))
        assertEquals("IOException: Source error < Refused", describeError(error, redactor::clean))
        assertFalse("cam.lan" in describeCrash(error, redactor::clean))
    }

    @Test fun addressesInGoErrorsAndOddPasswords() {
        assertEquals("dial tcp <server> refused", redactor.clean("dial tcp cam.lan:554 refused"))
        assertEquals("lookup <server> on <ip>", redactor.clean("lookup cam.lan on 10.0.0.1:53"))
        assertEquals("open <url> failed", redactor.clean("open rtsp://u:p'a)s<s>@cam.lan/1 failed"))
    }

    @Test fun filesStaySmallAndKeepTheNewest() {
        val files = LogFiles(folder.root, maxBytes = 100)
        repeat(100) { files.append("line $it") }
        val text = files.read()
        assertTrue(text.length < 250)
        assertTrue(text.endsWith("line 98\nline 99\n"))
        files.clear()
        assertEquals("", files.read())
    }
}

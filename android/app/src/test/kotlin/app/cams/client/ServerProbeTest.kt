package app.cams.client

import app.cams.client.domain.ProbeOutcome
import app.cams.client.domain.ProbeResult
import app.cams.client.domain.SetupResult
import app.cams.client.domain.candidateAddresses
import app.cams.client.domain.findServer
import app.cams.client.domain.Restored
import app.cams.client.domain.ServerConfig
import app.cams.client.domain.chooseAddress
import app.cams.client.domain.restoreConfig
import app.cams.client.domain.AwayInput
import app.cams.client.domain.awayInput
import app.cams.client.domain.isFrigatePage
import app.cams.client.domain.isFrigateVersion
import app.cams.client.domain.sendsCredentials
import app.cams.client.domain.AwayLoginProblem
import app.cams.client.domain.awayLoginProblem
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerProbeTest {
    @Test fun bareHostTriesFrigatePortsFirst() {
        assertEquals(
            listOf("https://nvr.lan:8971", "http://nvr.lan:5000", "https://nvr.lan", "http://nvr.lan"),
            candidateAddresses("nvr.lan"),
        )
    }

    // Plain HTTP to Frigate's TLS port gets an nginx HTML error, which would read as "not Frigate".
    @Test fun portWithoutSchemeTriesHttpsFirst() {
        assertEquals(listOf("https://192.168.1.20:8971", "http://192.168.1.20:8971"), candidateAddresses("192.168.1.20:8971"))
    }

    @Test fun schemeKeptAsTyped() {
        assertEquals(listOf("http://h:5000"), candidateAddresses("http://h:5000/"))
    }

    @Test fun pathKeptNoPortsAdded() {
        assertEquals(listOf("https://h/frigate", "http://h/frigate"), candidateAddresses("h/frigate"))
    }

    @Test fun invalidGivesNothing() {
        assertTrue(candidateAddresses("").isEmpty())
        assertTrue(candidateAddresses("ftp://h").isEmpty())
    }

    /** Answers the given outcomes in order, one per candidate, and counts the calls. */
    private class Script(vararg val outcomes: ProbeResult) {
        var calls = 0
        val probe: suspend (String) -> ProbeResult = { address -> outcomes[calls++].copy(address = address) }
    }

    private fun r(outcome: ProbeOutcome, fingerprint: String? = null, cameras: Int = 0) = ProbeResult("", outcome, fingerprint, cameras)

    private val two = listOf("https://a", "http://b")

    @Test fun unreachableThenOk() = runBlocking {
        val s = Script(r(ProbeOutcome.UNREACHABLE), r(ProbeOutcome.OK, cameras = 6))
        assertEquals(SetupResult.Found("http://b", 6), findServer(two, true, s.probe))
        assertEquals(2, s.calls)
    }

    @Test fun stopsAtUntrustedCertificate() = runBlocking {
        val s = Script(r(ProbeOutcome.UNTRUSTED_CERTIFICATE, fingerprint = "AB"), r(ProbeOutcome.OK))
        assertEquals(SetupResult.NeedsTrust("https://a", "AB"), findServer(two, true, s.probe))
        assertEquals(1, s.calls)
    }

    @Test fun notFrigateRememberedIfNothingBetter() = runBlocking {
        val s = Script(r(ProbeOutcome.NOT_FRIGATE), r(ProbeOutcome.UNREACHABLE))
        assertEquals(SetupResult.NotFrigate("https://a"), findServer(two, true, s.probe))
    }

    @Test fun loginRejectedKeepsCredentialsFlag() = runBlocking {
        val s = Script(r(ProbeOutcome.LOGIN_REJECTED), r(ProbeOutcome.OK))
        assertEquals(SetupResult.WrongLogin("https://a", false), findServer(two, false, s.probe))
    }

    @Test fun nothingAnswered() = runBlocking {
        val s = Script(r(ProbeOutcome.UNREACHABLE), r(ProbeOutcome.UNREACHABLE))
        assertEquals(SetupResult.NothingAnswered, findServer(two, true, s.probe))
    }

    // Away-from-home address
    @Test fun homeWhenItAnswers() = assertEquals("http://h:5000", chooseAddress("http://h:5000", "https://r", homeAnswers = true))

    @Test fun remoteWhenHomeSilent() = assertEquals("https://r", chooseAddress("http://h:5000", "https://r", homeAnswers = false))

    @Test fun homeWhenNoRemote() = assertEquals("http://h:5000", chooseAddress("http://h:5000", null, homeAnswers = false))

    @Test fun remoteMustDifferFromHome() = assertEquals(AwayInput.SameAsHome, awayInput(true, "https://h:8971/", "https://h:8971"))

    // The away address goes over the internet, so one typed without a scheme gets https.
    @Test fun remoteNormalized() = assertEquals(AwayInput.Check("https://cams.example.org"), awayInput(true, "cams.example.org", "http://h:5000"))

    @Test fun remoteSameServerOtherSpelling() {
        assertEquals(AwayInput.SameAsHome, awayInput(true, "https://Frigate.LAN", "https://frigate.lan"))
        assertEquals(AwayInput.SameAsHome, awayInput(true, "https://host:443", "https://host"))
        assertEquals(AwayInput.SameAsHome, awayInput(true, "192.168.1.20:8971", "https://192.168.1.20:8971"))
    }

    @Test fun remoteInvalidIsNull() = assertEquals(AwayInput.Invalid, awayInput(true, "ftp://x", "http://h:5000"))

    @Test fun restoreKeepsRemote() {
        val r = restoreConfig("http://h:5000", "", null, null, trust = false, pin = null, remote = "https://r")
        assertEquals(Restored.Ok(ServerConfig("http://h:5000", "", "", false, null, "https://r")), r)
    }

    // Never send a password in clear text to an http address the app chose itself.
    @Test fun credentialsGoOverHttps() = assertTrue(sendsCredentials("https://h:8971", typed = "h"))

    @Test fun noCredentialsToAutoChosenHttp() = assertFalse(sendsCredentials("http://h:5000", typed = "h"))

    @Test fun credentialsToHttpOnlyWhenTyped() = assertTrue(sendsCredentials("http://h:5000", typed = " http://h:5000"))

    // The away check can only send the credentials of the home setup; without any, it is not a wrong password.
    @Test fun awayLoginWithoutHomeCredentialsNeedsSetup() = assertEquals(AwayLoginProblem.HOME_HAS_NO_LOGIN, awayLoginProblem(homeHasCredentials = false))

    @Test fun awayLoginWithCredentialsIsWrongPassword() = assertEquals(AwayLoginProblem.WRONG_LOGIN, awayLoginProblem(homeHasCredentials = true))

    // On plain http nothing proves who answers, so only what Frigate itself answers without a login counts.
    @Test fun versionTextIsFrigate() = assertTrue(isFrigateVersion("0.18.4-e078001\n"))

    @Test fun webPageIsFrigate() = assertTrue(isFrigatePage("<!doctype html><head><title>Frigate</title>"))

    @Test fun anotherDeviceIsNotFrigate() {
        assertFalse(isFrigateVersion("<html>router</html>"))
        assertFalse(isFrigatePage("<html><title>Router</title></html>"))
        assertFalse(isFrigatePage(""))
    }
}

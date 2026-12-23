package app.cams.client

import app.cams.client.domain.AwayInput
import app.cams.client.domain.awayInput
import org.junit.Assert.assertEquals
import org.junit.Test

class AwayInputTest {
    private val home = "https://10.0.0.5:8971"

    @Test fun boxNotTickedIgnoresTheField() = assertEquals(AwayInput.None, awayInput(false, "cams.example.org", home))
    @Test fun tickedButEmptyIsNone() = assertEquals(AwayInput.None, awayInput(true, "  ", home))
    @Test fun nameGetsHttps() = assertEquals(AwayInput.Check("https://cams.example.org"), awayInput(true, "cams.example.org", home))
    @Test fun homeAddressAgainIsSameAsHome() {
        assertEquals(AwayInput.SameAsHome, awayInput(true, "https://10.0.0.5:8971/", home))
        assertEquals(AwayInput.SameAsHome, awayInput(true, "10.0.0.5:8971", home))
    }
    @Test fun plainHttpIsRefused() = assertEquals(AwayInput.NotHttps, awayInput(true, "http://x.org", home))
    @Test fun garbageIsInvalid() = assertEquals(AwayInput.Invalid, awayInput(true, "::", home))

    // The same text in both fields must never be an error, even when the home address
    // was found on another port than the away text would get.
    @Test fun sameTextAsTypedHomeIsSameAsHome() =
        assertEquals(AwayInput.SameAsHome, awayInput(true, "192.168.1.5", "https://192.168.1.5:8971", typedHome = "192.168.1.5"))
    @Test fun sameNameOtherCaseIsSameAsHome() =
        assertEquals(AwayInput.SameAsHome, awayInput(true, "Cams.LAN/", "http://cams.lan:5000", typedHome = "cams.lan"))
    @Test fun oneOfTheTriedAddressesIsSameAsHome() =
        assertEquals(AwayInput.SameAsHome, awayInput(true, "https://cams.lan:8971", "http://cams.lan:5000", typedHome = "cams.lan"))
    // Checked before the search, when only the typed home text is known.
    @Test fun homeHttpAddressIsNotRefusedAsPlainHttp() =
        assertEquals(AwayInput.SameAsHome, awayInput(true, "http://cams.lan:5000", home = "", typedHome = "cams.lan"))
}

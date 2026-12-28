package app.cams.client

import app.cams.client.domain.FrigateUrls
import app.cams.client.domain.Playback
import app.cams.client.domain.ReviewItem
import app.cams.client.domain.normalizeBaseUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Test

class DomainTest {
    @Test fun normalizeAddsSchemeAndTrimsSlash() {
        assertEquals("http://192.168.1.10:5000", normalizeBaseUrl(" 192.168.1.10:5000/ "))
        assertEquals("https://nvr.lan:8971", normalizeBaseUrl("https://nvr.lan:8971"))
        assertEquals("https://nvr.lan/frigate", normalizeBaseUrl("https://nvr.lan/frigate/"))
    }

    @Test fun normalizeRejectsInvalid() {
        assertNull(normalizeBaseUrl(""))
        assertNull(normalizeBaseUrl("ftp://host"))
        assertNull(normalizeBaseUrl("http://"))
        assertNull(normalizeBaseUrl("http://host?x=1"))
    }

    @Test fun urls() {
        val u = FrigateUrls("http://h:5000")
        // Only alerts are used.
        // Without "after" Frigate answers with the last 24 hours only, and it reads 0 as missing.
        assertEquals("http://h:5000/api/review?severity=alert&after=1&limit=30", u.review(30, null))
        assertEquals("http://h:5000/api/review?severity=alert&after=1&limit=30&cameras=Cam01,front+door", u.review(30, null, listOf("Cam01", "front door")))
        assertEquals("http://h:5000/api/review?severity=alert&after=1&limit=30&before=7&cameras=Cam02", u.review(30, 7, setOf("Cam02")))
        assertEquals("http://h:5000/vod/front%20door/start/10/end/20/index.m3u8", u.vod("front door", 10, 20))
        assertEquals("http://h:5000/live/mse/api/ws?src=front+door", u.liveMse("front door"))
        assertEquals("http://h:5000/api/cam/recordings/summary?timezone=Europe%2FBucharest", u.recordingsSummary("cam", "Europe/Bucharest"))
        assertEquals("http://h:5000/api/events/1.2-abc/thumbnail.jpg", u.eventThumbnail("1.2-abc"))
        assertEquals("http://h:5000/api/review/1700000000.1-abc/preview?format=mp4", u.reviewPreview("1700000000.1-abc"))
    }

    @Test fun playbackRanges() {
        val item = ReviewItem("i", "c", 1000, null, emptyList(), emptyList(), null)
        assertEquals(995L to 1105L, Playback.reviewRange(item, 1100))
        assertEquals(995L to 1015L, Playback.reviewRange(item.copy(end = 1010), 5000))
        val zone = ZoneId.of("UTC")
        assertEquals(3600L to 7200L, Playback.hourRange(LocalDate.of(1970, 1, 1), 1, zone))
    }
}

package app.cams.client

import app.cams.client.data.FrigateJson
import app.cams.client.domain.FrigateUrls
import app.cams.client.domain.Playback
import app.cams.client.domain.RecordingSegment
import app.cams.client.domain.ReviewItem
import app.cams.client.domain.activeAlerts
import app.cams.client.domain.alertLabel
import app.cams.client.domain.offlineCameras
import app.cams.client.domain.relativeAge
import app.cams.client.domain.Age
import app.cams.client.domain.AgeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OverviewTest {
    private fun item(camera: String, end: Long?, vararg labels: String) =
        ReviewItem("$camera-$end", camera, 100, end, labels.toList(), emptyList(), null)

    @Test fun statsGiveTheFrameRateOfEachCamera() {
        val json = """{"cameras":{"a":{"camera_fps":5.1},"b":{"camera_fps":0},"c":{}},"detectors":{}}"""
        assertEquals(mapOf("a" to 5.1f, "b" to 0f), FrigateJson.parseCameraFps(json))
        assertEquals(emptyMap<String, Float>(), FrigateJson.parseCameraFps("{}"))
    }

    @Test fun onlyCamerasKnownToDeliverNoFramesAreOffline() {
        assertEquals(setOf("b"), offlineCameras(listOf("a", "b", "c"), mapOf("a" to 5f, "b" to 0f, "other" to 0f)))
    }

    @Test fun onlyUnfinishedAlertsAreActive() {
        val items = listOf(item("a", null, "person"), item("b", 120, "car"), item("c", null))
        // Labels stay Frigate's keys; the screen translates them.
        assertEquals(mapOf("a" to "person", "c" to null), activeAlerts(items))
    }

    @Test fun labelsAreReadable() {
        assertEquals("person", alertLabel(listOf("person-verified", "bob")))
        assertEquals("license_plate", alertLabel(listOf("license_plate")))
        assertNull(alertLabel(emptyList()))
    }

    @Test fun agesAreRounded() {
        // A value, not words: the screen picks the words (and the plural form) of the phone's language.
        assertEquals(Age(AgeUnit.JUST_NOW, 0), relativeAge(now = 1000, time = 970))
        assertEquals(Age(AgeUnit.JUST_NOW, 0), relativeAge(now = 1000, time = 1010))
        assertEquals(Age(AgeUnit.MINUTES, 2), relativeAge(now = 1000, time = 870))
        assertEquals(Age(AgeUnit.HOURS, 3), relativeAge(now = 20_000, time = 9_000))
        assertEquals(Age(AgeUnit.DAYS, 2), relativeAge(now = 200_000, time = 10_000))
        assertEquals(Age(AgeUnit.DAYS, 1), relativeAge(now = 100_000, time = 10_000))
    }

    @Test fun skippingStaysInsideTheCurrentPlayerWindow() {
        assertEquals(25_000L, Playback.skipPosition(positionMs = 15_000, durationMs = 60_000, deltaMs = 10_000))
        assertEquals(0L, Playback.skipPosition(10_000, 60_000, -10_000))
        assertNull(Playback.skipPosition(5_000, 60_000, -10_000))
        assertNull(Playback.skipPosition(55_000, 60_000, 10_000))
        assertNull(Playback.skipPosition(0, -1, 10_000))
    }

    @Test fun skippingOutsideTheWindowJumpsOverGaps() {
        val segments = listOf(RecordingSegment(100, 130, 0, 0), RecordingSegment(200, 260, 0, 0))
        assertEquals(215L, Playback.skipTarget(segments, 205, 10))
        assertEquals(200L, Playback.skipTarget(segments, 125, 10))
        // Back from the start of a recording lands near the end of the previous one, not forward again.
        assertEquals(120L, Playback.skipTarget(segments, 202, -10))
        assertEquals(100L, Playback.skipTarget(segments, 103, -10))
        assertEquals(50L, Playback.skipTarget(emptyList(), 60, -10))
    }

    @Test fun recordingFrameUrl() {
        assertEquals(
            "http://h:5000/api/front%20door/recordings/1700000000/snapshot.jpg?height=180",
            FrigateUrls("http://h:5000").recordingSnapshot("front door", 1_700_000_000, 180),
        )
        assertEquals("http://h:5000/api/stats", FrigateUrls("http://h:5000").stats())
    }
}

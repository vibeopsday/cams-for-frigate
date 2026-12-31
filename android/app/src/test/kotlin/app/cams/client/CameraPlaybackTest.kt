package app.cams.client.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraPlaybackTest {
    @Test
    fun `going live starts from the timeline as it was and ends at now`() {
        val playback = CameraPlayback(start = 1_000, now = 5_000)
        playback.playhead = 1_200
        playback.goLive(now = 5_010)
        assertTrue(playback.live)
        assertEquals("the clock is live at once", 5_010, playback.center)
        assertEquals("the timeline has not moved yet", 1_200, playback.timelineCenter)
        playback.slide = 0
        assertEquals(5_010, playback.timelineCenter)
    }

    @Test
    fun `opening a recording keeps the timeline where the finger left it`() {
        val playback = CameraPlayback(start = null, now = 5_000)
        playback.scrub = 3_000
        playback.open(3_000)
        assertFalse(playback.live)
        assertEquals(3_000, playback.center)
        assertEquals(3_000, playback.timelineCenter)
    }

    @Test
    fun `asking for the same moment again is a new request`() {
        val playback = CameraPlayback(start = 1_000, now = 5_000)
        val first = playback.target
        playback.open(1_000)
        assertNotSame(first, playback.target)
    }

    @Test
    fun `the speed goes back to normal after live`() {
        val playback = CameraPlayback(start = 1_000, now = 5_000)
        playback.speed = 4f
        playback.goLive(5_000)
        assertEquals(1f, playback.speed, 0f)
    }
}

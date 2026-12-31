package app.cams.client

import app.cams.client.domain.CameraLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraLayoutTest {
    private val wide = 16f / 9f
    private val tall = 9f / 16f

    @Test
    fun `a landscape camera on an upright phone has the picture on top and a raised tall timeline`() {
        val layout = CameraLayout.of(411f, 850f, wide, fullscreen = false)
        assertEquals(411f / wide, layout.picture!!, 0.01f)
        assertEquals(CameraLayout.TIMELINE_MAX, layout.timeline, 0.01f)
        assertEquals(102f, layout.lift, 0.01f)
    }

    @Test
    fun `the controls are in the same place for a portrait camera`() {
        for (height in listOf(560f, 640f, 850f)) {
            val landscapeCamera = CameraLayout.of(360f, height, wide, fullscreen = false)
            val portraitCamera = CameraLayout.of(360f, height, tall, fullscreen = false)
            assertNull(portraitCamera.picture)
            assertEquals(landscapeCamera, portraitCamera.copy(picture = landscapeCamera.picture))
        }
    }

    @Test
    fun `nothing overlaps on a short screen`() {
        for (height in listOf(520f, 560f, 600f, 700f)) {
            val layout = CameraLayout.of(360f, height, wide, fullscreen = false)
            val used = CameraLayout.HEADER + layout.picture!! + CameraLayout.BUTTONS + layout.controlsTop
            assertTrue("$height: $used", used <= height + 0.01f)
        }
    }

    @Test
    fun `full screen gives the picture the whole screen`() {
        assertNull(CameraLayout.of(411f, 850f, wide, fullscreen = true).picture)
        assertNull(CameraLayout.of(411f, 850f, tall, fullscreen = true).picture)
    }

    @Test
    fun `sideways the timeline is raised only as far as the buttons in the middle allow`() {
        val normal = CameraLayout.of(850f, 411f, wide, fullscreen = true)
        assertFalse(normal.buttonsAboveTimeline)
        assertTrue(normal.lift > 0f)
        assertTrue(normal.controlsTop <= 411f / 2 - 28f + 0.01f)
        assertEquals(0f, CameraLayout.of(740f, 340f, wide, fullscreen = true).lift, 0.01f)
    }

    @Test
    fun `without room under the picture the controls stay over it`() {
        val layout = CameraLayout.of(411f, 450f, wide, fullscreen = false)
        assertNull(layout.picture)
        assertFalse(layout.buttonsAboveTimeline)
    }
}

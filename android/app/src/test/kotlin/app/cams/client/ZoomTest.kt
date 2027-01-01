package app.cams.client

import app.cams.client.domain.Zoom
import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomTest {
    private fun Zoom.pinch(by: Float, x: Float, y: Float, panX: Float = 0f, panY: Float = 0f) =
        change(by, x, y, panX, panY, width = 800f, height = 400f)

    @Test fun `the point between the fingers stays under them`() {
        val zoom = Zoom().pinch(3f, 600f, 300f)
        assertEquals(600f, zoom.x + 600f * 3, 0.01f)
        assertEquals(300f, zoom.y + 300f * 3, 0.01f)
    }

    @Test fun `fingers under the picture zoom its middle`() {
        assertEquals(Zoom(2f, -400f, -200f), Zoom().pinch(2f, 400f, 900f))
    }

    @Test fun `the picture always covers its frame`() {
        assertEquals(Zoom(2f, -800f, -400f), Zoom(2f).pinch(1f, 0f, 0f, panX = -5000f, panY = -5000f))
        assertEquals(Zoom(2f, 0f, 0f), Zoom(2f, -300f, -100f).pinch(1f, 0f, 0f, panX = 5000f, panY = 5000f))
    }

    @Test fun `the zoom has limits, and at normal size the picture is in its place`() {
        assertEquals(Zoom.MAX, Zoom().pinch(50f, 0f, 0f).scale, 0f)
        val normal = Zoom(3f, -500f, -100f).pinch(0.1f, 400f, 200f)
        assertEquals(1f, normal.scale, 0f)
        assertEquals(0f, normal.x, 0f)
        assertEquals(0f, normal.y, 0f)
    }
}

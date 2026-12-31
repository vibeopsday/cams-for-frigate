package app.cams.client

import app.cams.client.domain.CameraLoop
import org.junit.Assert.assertEquals
import org.junit.Test

class CameraLoopTest {
    @Test
    fun `after the last camera comes the first, and back`() {
        assertEquals(0, CameraLoop.camera(5 + 1, 6))
        assertEquals(5, CameraLoop.camera(0 - 1, 6))
        val last = CameraLoop.startPage(5, 6)
        assertEquals(5, CameraLoop.camera(last, 6))
        assertEquals(0, CameraLoop.camera(last + 1, 6))
        assertEquals(5, CameraLoop.camera(CameraLoop.startPage(0, 6) - 1, 6))
    }

    @Test
    fun `there is room to swipe many rounds both ways`() {
        val start = CameraLoop.startPage(1, 2)
        assert(start > 5_000 && CameraLoop.pages(2) - start > 5_000)
    }

    @Test
    fun `a single camera does not loop`() {
        assertEquals(1, CameraLoop.pages(1))
        assertEquals(0, CameraLoop.startPage(0, 1))
        assertEquals(0, CameraLoop.camera(1, 1))
    }
}

package app.cams.client

import app.cams.client.domain.showArrange
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingTest {
    @Test fun nothingToArrangeWithoutCameras() = assertFalse(showArrange(0))
    @Test fun nothingToArrangeWithOneCamera() = assertFalse(showArrange(1))
    @Test fun twoCamerasCanBeArranged() = assertTrue(showArrange(2))
}

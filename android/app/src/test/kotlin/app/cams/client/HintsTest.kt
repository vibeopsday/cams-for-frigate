package app.cams.client

import app.cams.client.domain.Hint
import app.cams.client.domain.HintPlace
import app.cams.client.domain.nextHint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HintsTest {
    private fun next(place: HintPlace, vararg seen: Hint, cameras: Int = 3, alert: Boolean = false) =
        nextHint(seen.toSet(), place, cameras, alert)

    @Test fun liveShowsWhereToTapFirst() = assertEquals(Hint.OPEN_CAMERA, next(HintPlace.LIVE))
    @Test fun liveHasNothingMoreOnceSeen() = assertNull(next(HintPlace.LIVE, Hint.OPEN_CAMERA))

    @Test fun cameraPageSwipeComesFirst() = assertEquals(Hint.SWIPE_CAMERAS, next(HintPlace.CAMERA_LIVE))
    @Test fun cameraPageTimelineAfterSwipe() = assertEquals(Hint.DRAG_TIMELINE, next(HintPlace.CAMERA_LIVE, Hint.SWIPE_CAMERAS))
    @Test fun oneCameraHasNothingToSwipe() = assertEquals(Hint.DRAG_TIMELINE, next(HintPlace.CAMERA_LIVE, cameras = 1))

    @Test fun backToLiveOnlyAfterTheTimelineHint() {
        assertNull(next(HintPlace.CAMERA_RECORDING))
        assertEquals(Hint.BACK_TO_LIVE, next(HintPlace.CAMERA_RECORDING, Hint.DRAG_TIMELINE))
    }

    @Test fun eventsWithoutAlertsShowNothing() = assertNull(next(HintPlace.EVENTS, alert = false))
    @Test fun eventsWithAnAlertShowThePreview() = assertEquals(Hint.PREVIEW_ALERT, next(HintPlace.EVENTS, alert = true))

    @Test fun allSeenShowsNothing() {
        val all = Hint.entries.toTypedArray()
        HintPlace.entries.forEach { assertNull(next(it, *all, alert = true)) }
    }
}

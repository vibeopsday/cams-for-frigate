package app.cams.client.domain

/** The gestures the app cannot show by itself; each is hinted once, on the real screen. */
enum class Hint { OPEN_CAMERA, SWIPE_CAMERAS, DRAG_TIMELINE, BACK_TO_LIVE, PREVIEW_ALERT }

/** Where the user is, for choosing a hint. */
enum class HintPlace { LIVE, CAMERA_LIVE, CAMERA_RECORDING, EVENTS }

/**
 * The hint due here, or null. One at a time, in the order of the design: open a camera, swipe between cameras,
 * drag the timeline back, return to live; the alert preview waits for an alert to exist.
 */
fun nextHint(seen: Set<Hint>, place: HintPlace, cameraCount: Int, hasAlert: Boolean): Hint? {
    fun due(h: Hint) = h.takeIf { it !in seen }
    return when (place) {
        HintPlace.LIVE -> due(Hint.OPEN_CAMERA)
        HintPlace.CAMERA_LIVE -> (if (cameraCount >= 2) due(Hint.SWIPE_CAMERAS) else null) ?: due(Hint.DRAG_TIMELINE)
        HintPlace.CAMERA_RECORDING -> if (Hint.DRAG_TIMELINE in seen) due(Hint.BACK_TO_LIVE) else null
        HintPlace.EVENTS -> if (hasAlert) due(Hint.PREVIEW_ALERT) else null
    }
}

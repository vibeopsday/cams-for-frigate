package app.cams.client.domain

/**
 * Where the parts of a camera's page go. All sizes are in dp. Pure logic, no Android.
 *
 * On an upright phone the buttons, the time row and the timeline stand [lift] above the bottom edge, in the same place
 * for every camera, within reach of the thumb. A landscape camera has its picture above them ([picture] is its height);
 * a portrait camera, and any camera in full screen, fills the screen ([picture] is null) with the controls over it.
 *
 * @property timeline height of the timeline, the padding around it included.
 * @property buttonsAboveTimeline false when the buttons go in the middle of the picture (phone turned sideways).
 */
data class CameraLayout(val picture: Float?, val timeline: Float, val lift: Float, val buttonsAboveTimeline: Boolean) {
    /** Distance from the bottom edge to the top of the time row. */
    val controlsTop: Float get() = lift + timeline + TIMES

    companion object {
        const val HEADER = 56f
        const val BUTTONS = 88f
        const val TIMES = 64f
        const val TIMELINE_MIN = 92f
        const val TIMELINE_MAX = 132f
        private const val LIFT_RATIO = 0.12f
        /** Half of the play button, which is in the middle of the picture on a phone turned sideways. */
        private const val HALF_BUTTON = 28f

        /** [shape] is the width / height of the camera's picture. */
        fun of(width: Float, height: Float, shape: Float, fullscreen: Boolean): CameraLayout {
            val wantedLift = height * LIFT_RATIO
            // A portrait camera leaves the same room as a normal landscape one, so its timeline is in the same place.
            val picture = width / if (shape < 1f) LiveLayout.LANDSCAPE else shape
            val room = height - HEADER - picture - BUTTONS - TIMES
            if (width > height || room < TIMELINE_MIN) {
                val free = height / 2 - HALF_BUTTON - TIMES - TIMELINE_MIN
                return CameraLayout(null, TIMELINE_MIN, free.coerceIn(0f, wantedLift), buttonsAboveTimeline = false)
            }
            val timeline = room.coerceAtMost(TIMELINE_MAX)
            val lift = (room - timeline).coerceAtMost(wantedLift)
            return CameraLayout(picture.takeIf { shape >= 1f && !fullscreen }, timeline, lift, buttonsAboveTimeline = true)
        }
    }
}

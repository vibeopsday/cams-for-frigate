package app.cams.client.domain

/**
 * Swiping past the last camera comes to the first one, and back. The live pager has no loop of its own, so it gets
 * many more pages than cameras and starts in the middle; each page shows the camera at [camera]. Pure logic, no Android.
 */
object CameraLoop {
    private const val ROUNDS = 10_000

    /** A single camera has nothing to loop over. */
    fun pages(cameras: Int): Int = if (cameras > 1) cameras * ROUNDS else cameras

    fun startPage(camera: Int, cameras: Int): Int = if (cameras > 1) cameras * (ROUNDS / 2) + camera else camera

    fun camera(page: Int, cameras: Int): Int = page.mod(cameras)
}

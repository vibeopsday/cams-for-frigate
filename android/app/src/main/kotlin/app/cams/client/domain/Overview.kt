package app.cams.client.domain

/** Pure logic behind the Live screen's status: which cameras are offline, which have an alert going on. */

/** A camera delivering fewer frames per second than this is not delivering any. */
private const val OFFLINE_FPS = 0.1f

/** Cameras the server reports as delivering no frames. A camera missing from the statistics is not called offline. */
fun offlineCameras(cameras: List<String>, cameraFps: Map<String, Float>): Set<String> =
    cameras.filterTo(LinkedHashSet()) { (cameraFps[it] ?: return@filterTo false) < OFFLINE_FPS }

/**
 * Camera -> label of the alert that has not ended yet (Frigate's key, e.g. "person"; null when it has none).
 * [alerts] are newest first; the newest one of a camera counts.
 */
fun activeAlerts(alerts: List<ReviewItem>): Map<String, String?> =
    alerts.filter { it.end == null }.asReversed().associate { it.camera to alertLabel(it.labels) }

/** The first label of an alert as Frigate names it, without "-verified" (e.g. "person"); null if it has none. */
fun alertLabel(labels: List<String>): String? = labels.firstOrNull()?.removeSuffix("-verified")

enum class AgeUnit { JUST_NOW, MINUTES, HOURS, DAYS }

/** How long ago, in the largest whole unit; the screen puts it in words. */
data class Age(val unit: AgeUnit, val count: Long)

/** How long ago [time] was, in the largest whole unit. Both are epoch seconds. */
fun relativeAge(now: Long, time: Long): Age {
    val seconds = now - time
    return when {
        seconds < 60 -> Age(AgeUnit.JUST_NOW, 0)
        seconds < 3600 -> Age(AgeUnit.MINUTES, seconds / 60)
        seconds < 86_400 -> Age(AgeUnit.HOURS, seconds / 3600)
        else -> Age(AgeUnit.DAYS, seconds / 86_400)
    }
}

package app.cams.client.domain

import java.net.URLEncoder

/** Builds every Frigate URL the app uses. Pure, so it is unit-tested. See docs/API_USED.md. */
class FrigateUrls(private val base: String) {
    fun login() = "$base/api/login"
    fun config() = "$base/api/config"

    /** Frigate's version; used only to see whether an address answers. */
    fun webPage() = "$base/"
    fun version() = "$base/api/version"

    fun go2rtcStreams() = "$base/api/go2rtc/streams"

    /**
     * Alerts only. [cameras] empty means all cameras; Frigate expects them comma-separated. "after" is always sent:
     * without it Frigate goes back 24 hours only, and it takes 0 as missing.
     */
    fun review(limit: Int, before: Long?, cameras: Collection<String> = emptyList(), onlyNew: Boolean = false): String {
        val b = before?.let { "&before=$it" } ?: ""
        val c = if (cameras.isEmpty()) "" else "&cameras=" + cameras.joinToString(",") { enc(it) }
        val r = if (onlyNew) "&reviewed=0" else ""
        return "$base/api/review?severity=alert&after=1&limit=$limit$b$c$r"
    }

    /** Alerts per day, all and viewed ones. */
    fun reviewSummary(timezone: String, cameras: Collection<String> = emptyList()): String {
        val c = if (cameras.isEmpty()) "" else "&cameras=" + cameras.joinToString(",") { enc(it) }
        return "$base/api/review/summary?timezone=${enc(timezone)}$c"
    }

    fun reviewsViewed() = "$base/api/reviews/viewed"

    /** Server statistics, including the frame rate of every camera. */
    fun stats() = "$base/api/stats"

    /** One picture out of the recordings, at [time]. */
    fun recordingSnapshot(camera: String, time: Long, height: Int) =
        "$base/api/${seg(camera)}/recordings/$time/snapshot.jpg?height=$height"

    /** Short low-quality clip of what happened in a review item, as produced by Frigate. */
    fun reviewPreview(reviewId: String) = "$base/api/review/${seg(reviewId)}/preview?format=mp4"

    fun eventThumbnail(eventId: String) = "$base/api/events/${seg(eventId)}/thumbnail.jpg"

    fun latestJpg(camera: String, height: Int) = "$base/api/${seg(camera)}/latest.jpg?h=$height"

    fun recordingsSummary(camera: String, timezone: String) =
        "$base/api/${seg(camera)}/recordings/summary?timezone=${enc(timezone)}"

    fun recordings(camera: String, after: Long, before: Long) =
        "$base/api/${seg(camera)}/recordings?after=$after&before=$before"

    fun vod(camera: String, startTs: Long, endTs: Long) =
        "$base/vod/${seg(camera)}/start/$startTs/end/$endTs/index.m3u8"

    /** go2rtc MSE WebSocket, proxied by Frigate's nginx (the only live endpoint it exposes over HTTP(S)). */
    fun liveMse(src: String) = "$base/live/mse/api/ws?src=${enc(src)}"

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun seg(s: String) = enc(s).replace("+", "%20")
}

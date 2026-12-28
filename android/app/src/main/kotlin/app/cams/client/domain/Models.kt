package app.cams.client.domain

import java.time.LocalDate

data class ServerConfig(
    val baseUrl: String,
    val username: String,
    val password: String,
    val trustSelfSigned: Boolean,
    /** SHA-256 fingerprint of the server certificate trusted at setup; required when [trustSelfSigned]. */
    val certSha256: String? = null,
    /** Address used away from home (needs a publicly trusted certificate); null if none. */
    val remoteUrl: String? = null,
)

/** A Frigate alert (a review item of severity "alert"). Times are epoch seconds; [end] is null while it goes on. */
data class ReviewItem(
    val id: String,
    val camera: String,
    val start: Long,
    val end: Long?,
    val labels: List<String>,
    val zones: List<String>,
    val thumbEventId: String?,
    /** Whether this Frigate user has already seen it. True when the server does not say. */
    val viewed: Boolean = true,
)

/** How many alerts a day has, and how many of them this Frigate user has seen. */
data class AlertDay(val total: Int, val viewed: Int) {
    val new: Int get() = (total - viewed).coerceAtLeast(0)
}

data class RecordingHour(val hour: Int, val events: Int, val durationSec: Int)

data class RecordingDay(val day: LocalDate, val hours: List<RecordingHour>)

/** One recorded segment (about 10 s). Times are epoch seconds. */
data class RecordingSegment(val start: Long, val end: Long, val motion: Int, val objects: Int)

/** A live stream option of a camera: label shown to the user and the go2rtc stream name to play. */
data class LiveStream(val label: String, val src: String)

enum class Activity { RECORDED, MOTION, OBJECT }

/** A stretch of the timeline with one activity level. */
data class TimelineSpan(val start: Long, val end: Long, val activity: Activity)

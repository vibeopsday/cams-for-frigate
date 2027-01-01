package app.cams.client.domain

import java.time.ZoneId

/** Empty hours looked into, one after another, for the recording nearest to a moment. */
private const val MAX_EMPTY_HOURS = 6

/**
 * The hours that have recordings, by their start in epoch seconds. This short list is enough to draw the timeline; what
 * was recorded inside an hour is a much longer one, asked for only around the moment being watched.
 */
data class RecordedHours(val starts: List<Long>) {
    /** With the hours that began after the list was read, up to [now]. */
    fun until(now: Long): RecordedHours {
        val last = starts.lastOrNull() ?: return this
        return RecordedHours(starts + generateSequence(last + HOUR_SECONDS) { it + HOUR_SECONDS }.takeWhile { it <= now }.toList().takeLast(24))
    }

    fun at(time: Long): Long? = starts.lastOrNull { it <= time }?.takeIf { time < it + HOUR_SECONDS }

    /** The hours within [reach] hours of [time], the nearest first. */
    fun near(time: Long, reach: Int): List<Long> {
        val own = time - Math.floorMod(time - (starts.firstOrNull() ?: 0), HOUR_SECONDS)
        return starts.filter { Math.abs(it - own) <= reach * HOUR_SECONDS }.sortedBy { Math.abs(it - own) }
    }

    /** The timeline: [detailed] hours as recorded, the others as one plain stretch each. */
    fun spans(detailed: Map<Long, List<RecordingSegment>>, now: Long): List<TimelineSpan> {
        val plain = starts.filter { it !in detailed }.map { TimelineSpan(it, minOf(it + HOUR_SECONDS, maxOf(now, it)), Activity.RECORDED) }
        return (plain + Playback.buildSpans(joinHours(detailed))).sortedBy { it.start }
    }

    /**
     * Where playback starts when [time] is asked for: there, or at the next recording after it, or near the end of the
     * last one before it. [load] gives the recordings of an hour; only the hours needed are loaded. Null without any.
     */
    suspend fun nearestRecording(time: Long, load: suspend (hour: Long) -> List<RecordingSegment>): Long? {
        at(time)?.let { hour ->
            val segments = load(hour)
            if (segments.any { time >= it.start && time < it.end }) return time
            segments.filter { it.start > time }.minOfOrNull { it.start }?.let { return it }
        }
        for (hour in starts.filter { it > time }.take(MAX_EMPTY_HOURS)) {
            load(hour).filter { it.start > time }.minOfOrNull { it.start }?.let { return it }
        }
        for (hour in starts.filter { it <= time }.takeLast(MAX_EMPTY_HOURS).reversed()) {
            load(hour).maxByOrNull { it.end }?.let { return maxOf(it.start, it.end - Playback.PAD_SECONDS) }
        }
        return null
    }

    companion object {
        const val HOUR_SECONDS = 3600L

        fun of(days: List<RecordingDay>, zone: ZoneId): RecordedHours =
            RecordedHours(days.flatMap { day -> day.hours.map { day.day.atTime(it.hour, 0).atZone(zone).toEpochSecond() } }.distinct().sorted())

        /** The hours' recordings in order. One that runs over the hour is in the lists of both, and counts once. */
        fun joinHours(detailed: Map<Long, List<RecordingSegment>>): List<RecordingSegment> =
            detailed.entries.sortedBy { it.key }.flatMap { it.value }.distinctBy { it.start }
    }
}

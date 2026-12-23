package app.cams.client.domain

import java.time.LocalDate
import java.time.ZoneId

object Playback {
    const val PAD_SECONDS = 5L

    /** Epoch seconds of local midnight for every day from [first] to [last] inclusive (day markers on the timeline). */
    fun dayStarts(first: LocalDate, last: LocalDate, zone: ZoneId): List<Long> =
        generateSequence(first) { it.plusDays(1) }.takeWhile { !it.isAfter(last) }.map { it.atStartOfDay(zone).toEpochSecond() }.toList()

    /** Merges segments into timeline spans; neighbouring segments with the same activity become one span. */
    fun buildSpans(segments: List<RecordingSegment>): List<TimelineSpan> {
        val spans = mutableListOf<TimelineSpan>()
        for (s in segments.sortedBy { it.start }) {
            val activity = when {
                s.objects > 0 -> Activity.OBJECT
                s.motion > 0 -> Activity.MOTION
                else -> Activity.RECORDED
            }
            val last = spans.lastOrNull()
            if (last != null && last.activity == activity && s.start - last.end <= 1) {
                spans[spans.size - 1] = last.copy(end = maxOf(last.end, s.end))
            } else {
                spans += TimelineSpan(s.start, s.end, activity)
            }
        }
        return spans
    }

    private val TICK_STEPS = listOf(5L, 10L, 30L, 60L, 300L, 900L, 1800L, 3600L, 7200L, 14400L)

    /** Smallest tick interval (seconds) that keeps ticks at least [minSpacingPx] apart. */
    fun tickStep(pxPerSecond: Float, minSpacingPx: Float): Long =
        TICK_STEPS.firstOrNull { it * pxPerSecond >= minSpacingPx } ?: TICK_STEPS.last()

    /** Interval of the small ticks drawn between the labelled ones. */
    fun minorTickStep(step: Long): Long = when (step) {
        5L -> 1L
        10L -> 2L
        30L -> 5L
        60L -> 10L
        300L -> 60L
        900L -> 300L
        1800L -> 300L
        3600L -> 900L
        7200L -> 1800L
        else -> 3600L
    }

    /** Moves a time that falls in a gap to the next recording (or to the last one), so playback always has video. */
    fun snapToRecording(segments: List<RecordingSegment>, time: Long): Long {
        val sorted = segments.sortedBy { it.start }
        if (sorted.isEmpty()) return time
        if (sorted.any { time >= it.start && time < it.end }) return time
        return sorted.firstOrNull { it.start > time }?.start ?: (sorted.last().end - PAD_SECONDS).coerceAtLeast(sorted.last().start)
    }

    /** The player position [deltaMs] away, or null when that falls outside what the player has open. */
    fun skipPosition(positionMs: Long, durationMs: Long, deltaMs: Long): Long? =
        (positionMs + deltaMs).takeIf { durationMs > 0 && it >= 0 && it < durationMs }

    /** The moment [delta] seconds away from [time]; a gap is jumped over in the direction of the skip. */
    fun skipTarget(segments: List<RecordingSegment>, time: Long, delta: Long): Long {
        val target = time + delta
        if (delta >= 0) return snapToRecording(segments, target)
        val sorted = segments.sortedBy { it.start }
        if (sorted.isEmpty() || sorted.any { target >= it.start && target < it.end }) return target
        val previous = sorted.lastOrNull { it.end <= target } ?: return sorted.first().start
        return maxOf(previous.start, previous.end + delta)
    }

    /**
     * Maps a player position to wall-clock time. The HLS playlist from Frigate starts at playStart and
     * skips gaps between segments, so the position only advances over recorded time.
     */
    fun wallTime(segments: List<RecordingSegment>, playStart: Long, positionSec: Long): Long {
        var remaining = positionSec
        for (s in segments.sortedBy { it.start }) {
            if (s.end <= playStart) continue
            val from = maxOf(s.start, playStart)
            val length = s.end - from
            if (remaining < length) return from + remaining
            remaining -= length
        }
        return playStart + positionSec
    }

    fun reviewRange(item: ReviewItem, nowEpoch: Long): Pair<Long, Long> =
        (item.start - PAD_SECONDS) to ((item.end ?: nowEpoch) + PAD_SECONDS)

    fun hourRange(day: LocalDate, hour: Int, zone: ZoneId): Pair<Long, Long> {
        val start = day.atTime(hour, 0).atZone(zone)
        return start.toEpochSecond() to start.plusHours(1).toEpochSecond()
    }
}

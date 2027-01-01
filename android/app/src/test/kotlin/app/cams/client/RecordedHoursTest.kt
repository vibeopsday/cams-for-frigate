package app.cams.client

import app.cams.client.domain.Activity
import app.cams.client.domain.RecordedHours
import app.cams.client.domain.RecordingDay
import app.cams.client.domain.RecordingHour
import app.cams.client.domain.RecordingSegment
import app.cams.client.domain.TimelineSpan
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class RecordedHoursTest {
    private val h = 3600L
    private val loaded = mutableListOf<Long>()
    private fun segment(start: Long, end: Long) = RecordingSegment(start, end, 0, 0)
    private fun nearest(hours: List<Long>, time: Long, recorded: Map<Long, List<RecordingSegment>>) = runBlocking {
        RecordedHours(hours).nearestRecording(time) { loaded += it; recorded[it].orEmpty() }
    }

    @Test fun `hours come from the days, in the local time zone`() {
        val days = listOf(RecordingDay(LocalDate.of(1970, 1, 2), listOf(RecordingHour(3, 0, 10), RecordingHour(2, 0, 10))))
        assertEquals(listOf(24 * h, 25 * h), RecordedHours.of(days, ZoneId.of("UTC+2")).starts)
    }

    @Test fun `a recorded moment needs only its own hour`() {
        assertEquals(h + 5, nearest(listOf(0, h, 2 * h), h + 5, mapOf(h to listOf(segment(h, h + 10)))))
        assertEquals(listOf(h), loaded)
    }

    @Test fun `a gap goes on to the next recording, in a later hour too`() {
        val recorded = mapOf(h to listOf(segment(h, h + 10), segment(h + 50, h + 60)), 5 * h to listOf(segment(5 * h + 7, 5 * h + 17)))
        assertEquals(h + 50, nearest(listOf(h, 5 * h), h + 20, recorded))
        assertEquals(5 * h + 7, nearest(listOf(h, 5 * h), h + 100, recorded))
        assertEquals(5 * h + 7, nearest(listOf(h, 5 * h), 3 * h, recorded))
    }

    @Test fun `after the last recording it is the end of that one`() {
        val recorded = mapOf(h to listOf(segment(h, h + 10)))
        assertEquals(h + 5, nearest(listOf(h), h + 100, recorded))
        assertEquals(h + 5, nearest(listOf(h), 9 * h, recorded))
        assertNull(nearest(emptyList(), 9 * h, recorded))
    }

    @Test fun `hours that began since the list was read are known`() {
        assertEquals(listOf(h, 2 * h, 3 * h), RecordedHours(listOf(h)).until(3 * h + 5).starts)
        assertEquals(emptyList<Long>(), RecordedHours(emptyList()).until(3 * h).starts)
    }

    @Test fun `the nearest hours come first`() {
        assertEquals(listOf(5 * h, 4 * h, 6 * h), RecordedHours(listOf(0, 4 * h, 5 * h, 6 * h, 9 * h)).near(5 * h + 10, 1))
    }

    @Test fun `hours without details are plain, up to now`() {
        val spans = RecordedHours(listOf(0, h, 2 * h)).spans(mapOf(h to listOf(RecordingSegment(h, h + 10, 1, 0))), 2 * h + 60)
        assertEquals(listOf(TimelineSpan(0, h, Activity.RECORDED), TimelineSpan(h, h + 10, Activity.MOTION), TimelineSpan(2 * h, 2 * h + 60, Activity.RECORDED)), spans)
    }

    @Test fun `a recording over the full hour counts once`() {
        val over = segment(2 * h - 5, 2 * h + 5)
        assertEquals(listOf(over, segment(2 * h + 5, 2 * h + 15)), RecordedHours.joinHours(mapOf(2 * h to listOf(over, segment(2 * h + 5, 2 * h + 15)), h to listOf(over))))
    }
}

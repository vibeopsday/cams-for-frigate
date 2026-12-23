package app.cams.client

import app.cams.client.data.FrigateJson
import app.cams.client.domain.Activity
import app.cams.client.domain.FrigateUrls
import app.cams.client.domain.Playback
import app.cams.client.domain.RecordingSegment
import app.cams.client.domain.TimelineSpan
import org.junit.Assert.assertEquals
import org.junit.Test

class TimelineTest {
    private fun seg(start: Long, end: Long, motion: Int = 0, objects: Int = 0) = RecordingSegment(start, end, motion, objects)

    @Test fun spansMergeSameActivityAndSplitOnGaps() {
        val spans = Playback.buildSpans(listOf(seg(0, 10), seg(10, 20), seg(20, 30, motion = 2), seg(30, 40, motion = 1, objects = 1), seg(100, 110)))
        assertEquals(
            listOf(
                TimelineSpan(0, 20, Activity.RECORDED),
                TimelineSpan(20, 30, Activity.MOTION),
                TimelineSpan(30, 40, Activity.OBJECT),
                TimelineSpan(100, 110, Activity.RECORDED),
            ),
            spans,
        )
    }

    @Test fun wallTimeSkipsGaps() {
        val segments = listOf(seg(0, 10), seg(10, 20), seg(100, 110))
        assertEquals(5L, Playback.wallTime(segments, 0, 5))
        assertEquals(15L, Playback.wallTime(segments, 5, 10))
        // 20 s recorded so far, the next position lands in the segment after the gap
        assertEquals(103L, Playback.wallTime(segments, 0, 23))
        assertEquals(8L, Playback.wallTime(segments, 5, 3))
    }

    @Test fun parseSegmentsIsLenient() {
        val json = """[{"id":"a","start_time":10.5,"end_time":20.9,"motion":3,"objects":0,"dBFS":null,"extra":1},{"start_time":1},{"start_time":30,"end_time":40}]"""
        val segments = FrigateJson.parseSegments(json)
        assertEquals(listOf(seg(10, 20, 3, 0), seg(30, 40)), segments)
    }

    @Test fun recordingsUrl() {
        assertEquals("http://h/api/front%20door/recordings?after=1&before=2", FrigateUrls("http://h").recordings("front door", 1, 2))
    }
}

class SnapTest {
    private val segments = listOf(RecordingSegment(0, 10, 0, 0), RecordingSegment(100, 110, 0, 0))

    @Test fun snapKeepsTimeInsideRecording() = assertEquals(5L, Playback.snapToRecording(segments, 5))
    @Test fun snapMovesGapToNextRecording() = assertEquals(100L, Playback.snapToRecording(segments, 50))
    @Test fun snapAfterLastGoesToEndOfLastRecording() = assertEquals(105L, Playback.snapToRecording(segments, 500))
}

class StreamsAndTicksTest {
    @Test fun liveStreamsParsed() {
        val json = """{"cameras":{"a":{"live":{"streams":{"Main":"a_main","Sub":"a_sub"}}},"b":{"live":{"streams":{}}},"c":{}}}"""
        val streams = FrigateJson.parseLiveStreams(json)
        assertEquals(setOf("a"), streams.keys)
        assertEquals(listOf("Main" to "a_main", "Sub" to "a_sub"), streams.getValue("a").map { it.label to it.src })
    }

    @Test fun tickStepGrowsWithZoomOut() {
        assertEquals(1800L, Playback.tickStep(160f / 3600f, 70f))   // 160 px/hour: 70 px needs 1575 s, so 30 min
        assertEquals(60L, Playback.tickStep(2f, 100f))               // 2 px/s
        assertEquals(5L, Playback.tickStep(100f, 100f))              // very zoomed in
        assertEquals(14400L, Playback.tickStep(0.0001f, 100f))       // fallback to the largest
    }
}

class StreamNamesTest {
    @Test fun streamNamesAreTheKeys() {
        assertEquals(listOf("Cam01", "Cam01_sub"), FrigateJson.parseStreamNames("""{"Cam01":{"producers":[]},"Cam01_sub":{}}"""))
        assertEquals(emptyList<String>(), FrigateJson.parseStreamNames("[]"))
    }
}

class DayStartsTest {
    @Test fun midnightsOfEachDay() {
        val utc = java.time.ZoneId.of("UTC")
        val starts = Playback.dayStarts(java.time.LocalDate.of(1970, 1, 1), java.time.LocalDate.of(1970, 1, 3), utc)
        assertEquals(listOf(0L, 86400L, 172800L), starts)
    }

    @Test fun dstDayIsLongerOrShorterButStillOneMarkerPerDay() {
        val zone = java.time.ZoneId.of("Europe/Bucharest")
        val starts = Playback.dayStarts(java.time.LocalDate.of(2026, 10, 24), java.time.LocalDate.of(2026, 10, 26), zone)
        assertEquals(3, starts.size)
        assertEquals(25 * 3600L, starts[2] - starts[1])   // 25 October 2026: clocks go back, 25-hour day
        assertEquals(24 * 3600L, starts[1] - starts[0])
    }
}

class EventsMergeTest {
    private fun item(id: String, start: Long, end: Long? = start + 5) =
        app.cams.client.domain.ReviewItem(id, "c", start, end, emptyList(), emptyList(), null)

    private fun merge(existing: List<app.cams.client.domain.ReviewItem>, fresh: List<app.cams.client.domain.ReviewItem>, page: Int) =
        app.cams.client.domain.mergeLatest(existing, fresh, page).map { it.id }

    @Test fun newItemsGoOnTopAndOlderLoadedPagesAreKept() {
        val existing = listOf(item("b", 90), item("a", 80), item("old", 10))
        val fresh = listOf(item("c", 100), item("b", 90))
        assertEquals(listOf("c", "b", "a", "old"), merge(existing, fresh, 2).let { it })
    }

    @Test fun shortPageReplacesEverything() {
        assertEquals(listOf("c"), merge(listOf(item("a", 80), item("gone", 70)), listOf(item("c", 100)), 5))
    }

    @Test fun finishedItemReplacesTheInProgressOne() {
        val result = app.cams.client.domain.mergeLatest(listOf(item("a", 100, null)), listOf(item("a", 100, 130), item("z", 90)), 2)
        assertEquals(130L, result.first().end)
        assertEquals(2, result.size)
    }

    @Test fun emptyFreshKeepsWhatIsShown() {
        val existing = listOf(item("a", 80))
        assertEquals(existing, app.cams.client.domain.mergeLatest(existing, emptyList(), 5))
    }
}

package app.cams.client

import app.cams.client.data.FrigateJson
import app.cams.client.domain.AlertDay
import app.cams.client.domain.FrigateUrls
import app.cams.client.domain.ReviewItem
import app.cams.client.domain.appendOlder
import app.cams.client.domain.endOfDay
import app.cams.client.domain.groupByDay
import app.cams.client.domain.markAllViewed
import app.cams.client.domain.mergeLatest
import app.cams.client.domain.monthCells
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class AlertDaysTest {
    private fun item(id: String, start: Long) = ReviewItem(id, "c", start, start + 5, emptyList(), emptyList(), null, viewed = false)

    @Test fun urls() {
        val u = FrigateUrls("http://h")
        assertEquals("http://h/api/review?severity=alert&after=1&limit=9&before=7&reviewed=0", u.review(9, 7, onlyNew = true))
        assertEquals("http://h/api/review/summary?timezone=Europe%2FBucharest&cameras=front+door", u.reviewSummary("Europe/Bucharest", listOf("front door")))
        assertEquals("http://h/api/reviews/viewed", u.reviewsViewed())
    }

    @Test fun viewedIsReadAsBooleanOrNumber() {
        fun viewed(field: String) = FrigateJson.parseReviews("""[{"id":"a","camera":"c","start_time":1.5$field}]""").single().viewed
        assertEquals(false, viewed(""","has_been_reviewed":false"""))
        assertEquals(false, viewed(""","has_been_reviewed":0"""))
        assertEquals(true, viewed(""","has_been_reviewed":true"""))
        assertEquals(true, viewed(""","has_been_reviewed":1"""))
        // A server that does not say: nothing is called new for ever.
        assertEquals(true, viewed(""))
    }

    @Test fun daysAreReadAndTheRestLeftOut() {
        val text = """{"last24Hours":{"total_alert":9,"reviewed_alert":1},
            "2026-12-25":{"day":"2026-12-25","total_alert":3,"reviewed_alert":1,"total_detection":8},
            "2026-12-24":{"total_alert":0,"reviewed_alert":0,"total_detection":2},
            "2026-12-23":{"total_alert":2,"reviewed_alert":null},"2026-12-22":7}"""
        assertEquals(mapOf(LocalDate.of(2026, 12, 25) to AlertDay(3, 1), LocalDate.of(2026, 12, 23) to AlertDay(2, 0)), FrigateJson.parseAlertDays(text))
        assertEquals(2, AlertDay(3, 1).new)
        assertEquals(emptyMap<LocalDate, AlertDay>(), FrigateJson.parseAlertDays("""{"last24Hours":{}}"""))
    }

    @Test fun viewedBody() = assertEquals("""{"ids":["a","b"],"reviewed":true}""", FrigateJson.viewedBody(listOf("a", "b")))

    @Test fun olderPageOverlapsWithoutDoubles() =
        assertEquals(listOf("c", "b", "a"), appendOlder(listOf(item("c", 9), item("b", 8)), listOf(item("b", 8), item("a", 8))).map { it.id })

    // More than a page came while the app was away: keeping the old pages would hide the alerts in between.
    @Test fun refreshWithoutOverlapLeavesNoHole() =
        assertEquals(listOf("z", "y"), mergeLatest(listOf(item("b", 8), item("a", 7)), listOf(item("z", 90), item("y", 80)), 2).map { it.id })

    @Test fun groupsFollowTheLocalDay() {
        val zone = ZoneId.of("Europe/Bucharest")
        val midnight = LocalDate.of(2026, 12, 28).atStartOfDay(zone).toEpochSecond()
        val groups = groupByDay(listOf(item("c", midnight + 1), item("b", midnight), item("a", midnight - 1)), zone)
        assertEquals(listOf(LocalDate.of(2026, 12, 28), LocalDate.of(2026, 12, 27)), groups.keys.toList())
        assertEquals(midnight, endOfDay(LocalDate.of(2026, 12, 27), zone))
    }

    @Test fun endOfDayWhenTheClockChanges() {
        val zone = ZoneId.of("Europe/Bucharest")
        val day = LocalDate.of(2026, 10, 25)
        assertEquals(25 * 3600L, endOfDay(day, zone) - day.atStartOfDay(zone).toEpochSecond())
    }

    @Test fun monthStartsUnderTheRightWeekday() {
        val monday = monthCells(YearMonth.of(2026, 12), DayOfWeek.MONDAY)
        assertNull(monday[0])
        assertEquals(LocalDate.of(2026, 12, 1), monday[1])
        assertEquals(32, monday.size)
        assertEquals(LocalDate.of(2026, 12, 1), monthCells(YearMonth.of(2026, 12), DayOfWeek.SUNDAY)[2])
    }

    /** A server that stores nothing while it is asked, as when answers come from a cache. */
    private fun slowServer(alerts: List<ReviewItem>, page: Int): suspend (Long) -> List<ReviewItem> =
        { before -> alerts.filter { it.start < before }.sortedByDescending { it.start }.take(page) }

    @Test fun allNewAlertsAreMarkedThoughTheServerStoresThemLater() = runBlocking {
        val sent = mutableListOf<List<String>>()
        markAllViewed(100, slowServer((1..8).map { item("$it", it * 10L) }, page = 3)) { items -> sent += items.map { it.id } }
        assertEquals(listOf("8", "7", "6", "5", "4", "3", "2", "1"), sent.flatten())
    }

    @Test fun alertsOfOneSecondOnTwoPagesAreAllMarked() = runBlocking {
        val sent = mutableListOf<String>()
        markAllViewed(100, slowServer(listOf(item("a", 9), item("b", 8), item("c", 8), item("d", 7)), page = 3)) { items -> sent += items.map { it.id } }
        assertEquals(listOf("a", "b", "c", "d"), sent)
    }

    @Test fun nothingNewSendsNothing() = runBlocking {
        markAllViewed(100, { emptyList() }) { throw AssertionError("nothing to send") }
    }
}

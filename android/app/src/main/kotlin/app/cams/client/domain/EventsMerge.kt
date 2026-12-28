package app.cams.client.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/**
 * Merges a freshly fetched first page of review items into the list already shown (newest first), so the list can be
 * refreshed in place: new items appear on top, items that changed (e.g. finished since) are replaced, deleted ones
 * disappear, and older pages the user already loaded are kept.
 */
fun mergeLatest(existing: List<ReviewItem>, fresh: List<ReviewItem>, pageSize: Int): List<ReviewItem> {
    if (fresh.isEmpty()) return existing
    // A short page means the server has nothing else: it is the whole list.
    if (fresh.size < pageSize) return fresh
    val freshIds = fresh.mapTo(HashSet()) { it.id }
    // Nothing in common: more than a page is new, so there would be a hole between the two. The rest loads by scrolling.
    if (existing.none { it.id in freshIds }) return fresh
    val oldestFresh = fresh.minOf { it.start }
    return fresh + existing.filter { it.start < oldestFresh && it.id !in freshIds }
}

/** Adds the next older page. Pages may overlap by a second, so that alerts of the same second are not skipped. */
fun appendOlder(existing: List<ReviewItem>, page: List<ReviewItem>): List<ReviewItem> {
    val known = existing.mapTo(HashSet()) { it.id }
    return existing + page.filter { it.id !in known }
}

/** The items in day groups, in the order they come. */
fun groupByDay(items: List<ReviewItem>, zone: ZoneId): Map<LocalDate, List<ReviewItem>> =
    items.groupBy { Instant.ofEpochSecond(it.start).atZone(zone).toLocalDate() }

/** The end of [day]: alerts before it are those of the day and older ones. */
fun endOfDay(day: LocalDate, zone: ZoneId): Long = day.plusDays(1).atStartOfDay(zone).toEpochSecond()

/** The cells of a month in a calendar whose weeks start with [firstDay]: null for the empty ones before day 1. */
fun monthCells(month: YearMonth, firstDay: DayOfWeek): List<LocalDate?> {
    val empty = Math.floorMod(month.atDay(1).dayOfWeek.value - firstDay.value, 7)
    return List(empty) { null } + (1..month.lengthOfMonth()).map(month::atDay)
}

/**
 * Marks as viewed every new alert that started before [before]: [newAlerts] gives a page of them older than a time, newest
 * first, and [markViewed] tells the server. A page asked for again can still have the same alerts (Frigate's answers may
 * be some seconds old), so the way on is back in time, not "what is still new".
 */
suspend fun markAllViewed(before: Long, newAlerts: suspend (before: Long) -> List<ReviewItem>, markViewed: suspend (List<ReviewItem>) -> Unit) {
    val done = HashSet<String>()
    var from = before
    while (true) {
        val page = newAlerts(from)
        val items = page.filter { done.add(it.id) }
        if (items.isEmpty()) return
        markViewed(items)
        // One second more, for the other alerts of that same second.
        from = page.last().start + 1
    }
}

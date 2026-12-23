package app.cams.client.domain

/**
 * Merges a freshly fetched first page of review items into the list already shown (newest first), so the list can be
 * refreshed in place: new items appear on top, items that changed (e.g. finished since) are replaced, deleted ones
 * disappear, and older pages the user already loaded are kept.
 */
fun mergeLatest(existing: List<ReviewItem>, fresh: List<ReviewItem>, pageSize: Int): List<ReviewItem> {
    if (fresh.isEmpty()) return existing
    // A short page means the server has nothing else: it is the whole list.
    if (fresh.size < pageSize) return fresh
    val oldestFresh = fresh.minOf { it.start }
    val freshIds = fresh.mapTo(HashSet()) { it.id }
    return fresh + existing.filter { it.start < oldestFresh && it.id !in freshIds }
}

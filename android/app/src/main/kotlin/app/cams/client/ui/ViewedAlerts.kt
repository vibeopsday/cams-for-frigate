package app.cams.client.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.cams.client.data.ApiException
import app.cams.client.data.FrigateApi
import app.cams.client.domain.ReviewItem
import app.cams.client.domain.markAllViewed
import kotlinx.coroutines.delay

private const val MARK_PAGE = 100
/** Longer than an answer can be kept on the way (5 s in Frigate's own proxy). */
private const val RECHECK_MS = 6_000L

/** Which alerts were marked as viewed from here, and the marking itself. Shared by the screens that show alerts. */
class ViewedAlerts {
    /** A list asked for before the marking would still call these new. */
    private var ids by mutableStateOf<Set<String>>(emptySet())

    /** Goes up whenever the counts have changed and are to be asked for again. */
    var changes by mutableIntStateOf(0)
        private set
    var markingAll by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun isNew(item: ReviewItem) = !item.viewed && item.id !in ids

    /** Opening an alert is viewing it. If Frigate cannot be told, it stays new. */
    suspend fun mark(api: FrigateApi, item: ReviewItem) {
        try {
            send(api, listOf(item))
        } catch (_: ApiException) {
            return
        }
        recheck()
    }

    /** All alerts of [cameras] (empty means all) that are new and started before [before]. */
    suspend fun markAll(api: FrigateApi, before: Long, cameras: Set<String>) {
        if (markingAll) return
        markingAll = true
        error = null
        try {
            markAllViewed(before, { api.alerts(it, MARK_PAGE, cameras, onlyNew = true) }) { send(api, it) }
        } catch (e: ApiException) {
            error = Words.error(e)
        } finally {
            markingAll = false
        }
        recheck()
    }

    private suspend fun send(api: FrigateApi, items: List<ReviewItem>) {
        api.markViewed(items.map { it.id })
        ids = ids + items.map { it.id }
        changes++
    }

    /** Once more a little later, for a server that was slow to store it or a proxy that kept the old answer. */
    private suspend fun recheck() {
        delay(RECHECK_MS)
        changes++
    }
}

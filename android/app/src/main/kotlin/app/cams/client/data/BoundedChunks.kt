package app.cams.client.data

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * The chunks of a live stream waiting to be read, limited in bytes. If the player reads slower than the server sends
 * (slow phone, several streams at once), [offer] refuses instead of letting memory and the delay grow without end.
 * Markers (end of stream, errors) are not counted.
 */
class BoundedChunks(private val maxBytes: Long) {
    private val queue = LinkedBlockingQueue<Any>()
    private val bytes = AtomicLong(0)

    /** Adds a chunk; false (and nothing added) if that would go over the limit. */
    fun offer(chunk: ByteArray): Boolean {
        if (bytes.get() + chunk.size > maxBytes) return false
        bytes.addAndGet(chunk.size.toLong())
        queue.put(chunk)
        return true
    }

    fun putMarker(marker: Any) = queue.put(marker)

    /** The next chunk or marker, or null after [timeoutSeconds]. */
    fun poll(timeoutSeconds: Long): Any? {
        val next = queue.poll(timeoutSeconds, TimeUnit.SECONDS)
        if (next is ByteArray) bytes.addAndGet(-next.size.toLong())
        return next
    }

    fun clear() {
        queue.clear()
        bytes.set(0)
    }
}

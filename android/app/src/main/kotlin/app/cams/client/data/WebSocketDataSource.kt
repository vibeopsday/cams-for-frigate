package app.cams.client.data

import app.cams.client.domain.ServerText
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import java.io.IOException
import java.io.InterruptedIOException

/** go2rtc's own words on why there is no stream; they can hold the camera's address. */
private class StreamRefused(message: String) : IOException(message), ServerText

/**
 * Frigate's live view is go2rtc's MSE WebSocket: the client asks for "mse", the server answers with
 * binary fragmented-MP4 chunks. This exposes those chunks as one byte stream that ExoPlayer can read.
 */
@UnstableApi
class WebSocketDataSource(private val client: OkHttpClient) : BaseDataSource(/* isNetwork = */ true) {
    private val queue = BoundedChunks(MAX_QUEUED_BYTES)
    private var socket: WebSocket? = null
    private var uri: Uri? = null
    private var current = ByteArray(0)
    private var offset = 0

    private class Failure(val error: IOException)
    private object End

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        queue.clear()
        current = ByteArray(0)
        offset = 0
        val request = Request.Builder().url(dataSpec.uri.toString()).build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send("""{"type":"mse","value":"$CODECS"}""")
            }

            private var chunks = 0
            private var initSegment: ByteArray? = null

            /** Queues a chunk; if the player has fallen too far behind, the stream fails (and restarts close to now). */
            private fun queueChunk(webSocket: WebSocket, chunk: ByteArray) {
                if (!queue.offer(chunk)) {
                    queue.putMarker(Failure(IOException("Live stream is falling behind (the phone cannot keep up)")))
                    webSocket.cancel()
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                val chunk = bytes.toByteArray()
                // The first chunk is the MP4 init segment. go2rtc can describe the video wrongly in it, so it is held
                // back until the first fragment (which carries the real parameters) arrives, then corrected.
                when (chunks++) {
                    0 -> initSegment = chunk
                    1 -> {
                        queueChunk(webSocket, Mp4InitFixer.fix(initSegment ?: ByteArray(0), chunk))
                        queueChunk(webSocket, chunk)
                        initSegment = null
                    }
                    else -> queueChunk(webSocket, chunk)
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (text.contains("\"error\"")) queue.putMarker(Failure(StreamRefused("Server error: $text")))
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                queue.putMarker(End)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                val status = response?.let { " (HTTP ${it.code})" } ?: ""
                queue.putMarker(Failure(IOException("WebSocket failed$status: ${t.message}", t)))
            }
        })
        transferStarted(dataSpec)
        return C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, bufferOffset: Int, length: Int): Int {
        if (length == 0) return 0
        while (offset >= current.size) {
            val next = try {
                queue.poll(READ_TIMEOUT_SECONDS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException()
            } ?: throw IOException("Live stream timed out")
            when (next) {
                End -> return C.RESULT_END_OF_INPUT
                is Failure -> throw next.error
                else -> {
                    current = next as ByteArray
                    offset = 0
                }
            }
        }
        val count = minOf(length, current.size - offset)
        System.arraycopy(current, offset, buffer, bufferOffset, count)
        offset += count
        bytesTransferred(count)
        return count
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        socket?.cancel()
        socket = null
        queue.clear()
        transferEnded()
    }

    private companion object {
        const val READ_TIMEOUT_SECONDS = 15L
        /** About 30 s of a 4K main stream; far more than the player keeps (3 s), so only a real stall reaches it. */
        const val MAX_QUEUED_BYTES = 16L * 1024 * 1024
        // Codecs this phone can decode, in the format go2rtc's own web player sends.
        const val CODECS = "avc1.640029,avc1.64002A,avc1.640033,hvc1.1.6.L153.B0,mp4a.40.2,mp4a.40.5,flac,opus"
    }
}

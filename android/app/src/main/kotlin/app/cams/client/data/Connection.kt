package app.cams.client.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import app.cams.client.domain.FrigateUrls
import app.cams.client.domain.LiveLayout
import app.cams.client.domain.ServerConfig
import app.cams.client.domain.chooseAddress
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Everything tied to one configured server: HTTP clients, URL builder, API and an image cache. With an away address,
 * [active] says which address is used; it is Compose state, so screens build their URLs again when it changes.
 */
class Connection(val config: ServerConfig, sessions: SessionStore? = null, network: () -> Long? = { null }) {
    /** Fingerprint of the certificate the server presented, while setting up a self-signed server (not yet pinned). */
    @Volatile var seenCertificate: String? = null
        private set
    private val homeUrls = FrigateUrls(config.baseUrl)
    private val homeHttp: OkHttpClient = HttpClientFactory.create(config, homeUrls, sessionsFor(config.baseUrl, sessions), network) { seenCertificate = it }
    // The away address must have a publicly trusted certificate: pinning is for the home address only.
    private val remoteUrls = config.remoteUrl?.let(::FrigateUrls)
    private val remoteHttp: OkHttpClient? = config.remoteUrl?.let { remote ->
        HttpClientFactory.create(config.copy(baseUrl = remote, trustSelfSigned = false, certSha256 = null), FrigateUrls(remote), sessionsFor(remote, sessions), network)
    }

    var active by mutableStateOf(config.baseUrl)
        private set
    val atHome: Boolean get() = active == config.baseUrl
    val urls: FrigateUrls get() = if (atHome) homeUrls else remoteUrls ?: homeUrls
    val http: OkHttpClient get() = if (atHome) homeHttp else remoteHttp ?: homeHttp
    val api: FrigateApi = FrigateClient({ http }, { urls }, config)

    /** Uses home when it answers within a short time, else the away address (when there is one). */
    suspend fun refreshActive() {
        val remote = config.remoteUrl ?: return
        val homeAnswers = withContext(Dispatchers.IO) {
            try {
                // No automatic login and no session here: they go only to a server proven to be the home one.
                val probe = homeHttp.newBuilder().cookieJar(okhttp3.CookieJar.NO_COOKIES).authenticator(okhttp3.Authenticator.NONE)
                    .callTimeout(HOME_PROBE_SECONDS, TimeUnit.SECONDS).build()
                if (config.baseUrl.startsWith("https://")) {
                    // The certificate proves the server, so any answer counts.
                    probe.newCall(Request.Builder().url(homeUrls.version()).build()).execute().close()
                    true
                } else {
                    HttpClientFactory.isFrigate(probe, homeUrls)
                }
            } catch (_: java.io.IOException) {
                false
            }
        }
        val chosen = chooseAddress(config.baseUrl, remote, homeAnswers)
        if (chosen != active) AppLog.add(if (chosen == remote) "Using the away address" else "Using the home address")
        active = chosen
    }

    // Sized in kilobytes, not in pictures: a few large snapshots must not fill the memory the app is allowed.
    private val images = object : LruCache<String, Bitmap>(IMAGE_CACHE_KB) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }

    /** Video aspect ratio per stream, remembered between runs, so layouts and placeholders match the video from the start. */
    val videoAspects = AspectCache

    /** Shape of a camera's picture, for layouts that show cameras rather than a particular stream. */
    fun cameraShape(camera: String): Float = LiveLayout.cameraShape(videoAspects["cam:$camera"], videoAspects[camera])

    /** Remembers the shape of a camera from its snapshot. Kept apart from the per-stream video shapes. */
    fun rememberSnapshotShape(camera: String, snapshot: Bitmap) {
        LiveLayout.shapeOf(snapshot.width, snapshot.height)?.let { videoAspects["cam:$camera"] = it }
    }

    /**
     * Closes the pooled connections that are not in use. While the app is in the background the network sleeps and
     * routers drop idle connections without telling us; reusing one later would hang until the read timeout.
     */
    suspend fun dropIdleConnections() = withContext(Dispatchers.IO) {
        homeHttp.connectionPool.evictAll()
        remoteHttp?.connectionPool?.evictAll()
    }

    fun cachedBitmap(url: String): Bitmap? = images.get(url)

    /** Short description of what the server answers for url; shown when playback fails, to help diagnose setup problems. */
    suspend fun probe(url: String): String = withContext(Dispatchers.IO) {
        try {
            http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                val body = response.peekBody(300).string().replace(Regex("\\s+"), " ")
                "HTTP ${response.code}, ${response.header("Content-Type") ?: "no content type"}: $body"
            }
        } catch (e: java.io.IOException) {
            "No response: ${e.message}"
        }
    }

    /** [cache] false for pictures looked at once, so they do not push the others out of the cache. */
    suspend fun loadBitmap(url: String, cache: Boolean = true): Bitmap? = withContext(Dispatchers.IO) {
        try {
            http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body?.byteStream()?.let(BitmapFactory::decodeStream)?.also { if (cache) images.put(url, it) }
            }
        } catch (_: java.io.IOException) {
            null
        } catch (_: RuntimeException) {
            null // e.g. a corrupt picture
        } catch (_: OutOfMemoryError) {
            images.evictAll()
            null
        }
    }

    /** Releases the HTTP client's threads, sockets and cached pictures when this server is no longer used. */
    fun close() {
        images.evictAll()
        val clients = listOfNotNull(homeHttp, remoteHttp)
        clients.forEach { it.dispatcher.cancelAll() }
        // Closing a TLS socket writes to the network, which Android forbids on the main thread (crashed on Change).
        kotlin.concurrent.thread(name = "close-connection", isDaemon = true) {
            clients.forEach {
                it.connectionPool.evictAll()
                it.dispatcher.executorService.shutdown()
            }
        }
    }

    private companion object {
        /** An eighth of the memory the app may use. */
        val IMAGE_CACHE_KB = (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()
        const val HOME_PROBE_SECONDS = 2L
    }
}

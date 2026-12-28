package app.cams.client.data

import app.cams.client.domain.AlertDay
import app.cams.client.domain.FrigateUrls
import app.cams.client.domain.LiveStream
import app.cams.client.domain.RecordingDay
import app.cams.client.domain.RecordingSegment
import app.cams.client.domain.ReviewItem
import app.cams.client.domain.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.LocalDate

interface FrigateApi {
    /** Logs in (if credentials are set) and verifies the server answers. Throws ApiException with a user-readable message. */
    suspend fun connect()
    suspend fun cameras(): List<String>
    suspend fun liveStreams(): Map<String, List<LiveStream>>

    /** Names of all go2rtc streams (a camera can have e.g. a main and a sub stream). */
    suspend fun go2rtcStreams(): List<String>

    /** Alerts, newest first; [onlyNew] leaves out the ones this Frigate user has seen. */
    suspend fun alerts(before: Long?, limit: Int, cameras: Collection<String> = emptyList(), onlyNew: Boolean = false): List<ReviewItem>

    /** The days with alerts, in the days of [timezone]. */
    suspend fun alertDays(timezone: String, cameras: Collection<String> = emptyList()): Map<LocalDate, AlertDay>

    /** Marks alerts as viewed in Frigate, for this Frigate user. */
    suspend fun markViewed(ids: List<String>)

    /** Frigate's version, e.g. "0.18.4-abcdef0". */
    suspend fun version(): String

    /** Frames per second currently received from each camera. */
    suspend fun cameraFps(): Map<String, Float>
    suspend fun recordingDays(camera: String, timezone: String): List<RecordingDay>
    suspend fun recordingSegments(camera: String, after: Long, before: Long): List<RecordingSegment>
}

/** [currentHttp] and [currentUrls] are read on every call, so requests follow the address in use (home or away). */
class FrigateClient(
    private val currentHttp: () -> OkHttpClient,
    private val currentUrls: () -> FrigateUrls,
    private val config: ServerConfig,
) : FrigateApi {
    private val http get() = currentHttp()
    private val urls get() = currentUrls()

    override suspend fun connect() {
        io {
            if (config.username.isNotEmpty() && !HttpClientFactory.login(http, config, urls)) {
                throw AuthException(ApiError.LOGIN_REJECTED, "Login rejected: check username and password")
            }
        }
        cameras()
    }

    override suspend fun cameras() = io {
        val body = get(urls.config())
        // The parser is lenient (an HTML page would read as "no cameras"), so check it really is Frigate's config.
        if (!FrigateJson.isFrigateConfig(body)) throw NotFrigateException("This is not a Frigate server")
        FrigateJson.parseCameras(body).also(AppLog::hideCameras)
    }

    override suspend fun liveStreams() = io { FrigateJson.parseLiveStreams(get(urls.config())) }

    override suspend fun go2rtcStreams() = io { FrigateJson.parseStreamNames(get(urls.go2rtcStreams())) }

    override suspend fun alerts(before: Long?, limit: Int, cameras: Collection<String>, onlyNew: Boolean) =
        io { FrigateJson.parseReviews(getFresh(urls.review(limit, before, cameras, onlyNew))) }

    override suspend fun alertDays(timezone: String, cameras: Collection<String>) =
        io { FrigateJson.parseAlertDays(getFresh(urls.reviewSummary(timezone, cameras))) }

    override suspend fun markViewed(ids: List<String>) {
        io { send(Request.Builder().url(urls.reviewsViewed()).post(FrigateJson.viewedBody(ids).toRequestBody(JSON)).build()) }
    }

    override suspend fun version() = io { get(urls.version()).trim() }

    override suspend fun cameraFps() = io { FrigateJson.parseCameraFps(get(urls.stats())) }

    override suspend fun recordingDays(camera: String, timezone: String) =
        io { FrigateJson.parseRecordingDays(get(urls.recordingsSummary(camera, timezone))) }

    override suspend fun recordingSegments(camera: String, after: Long, before: Long) =
        io { FrigateJson.parseSegments(get(urls.recordings(camera, after, before))) }

    /** Blocking; called inside [io], which also turns a parse failure of the answer into [NotFrigateException]. */
    private fun get(url: String): String = send(Request.Builder().url(url).build())

    /**
     * Frigate's own proxy keeps answers for 5 seconds, so after marking alerts as viewed they would still come as new;
     * this header, which Frigate's web page sends too, asks for a fresh answer.
     */
    private fun getFresh(url: String): String = send(Request.Builder().url(url).header("X-Cache-Bypass", "1").build())

    private fun send(request: Request): String =
        http.newCall(request).execute().use { response ->
            when {
                response.code == 401 || response.code == 403 -> throw AuthException(ApiError.NOT_AUTHORIZED, "Not authorized (HTTP ${response.code})", "HTTP ${response.code}")
                !response.isSuccessful -> throw HttpStatusException(response.code)
                else -> response.body?.string() ?: throw ApiException(ApiError.EMPTY_RESPONSE, "Empty response")
            }
        }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            if (generateSequence<Throwable>(e) { it.cause }.any { it.message?.contains(HttpClientFactory.CERTIFICATE_CHANGED) == true }) {
                throw ApiException(ApiError.CERTIFICATE_CHANGED, "The server's certificate has changed")
            }
            throw ApiException(ApiError.UNREACHABLE, "Cannot reach server", e.message ?: e.javaClass.simpleName)
        } catch (e: IllegalArgumentException) {
            // Includes kotlinx.serialization's errors: the answer is not Frigate's JSON. Its message quotes the answer,
            // so the log gets only the place in the code.
            AppLog.add("Answer not understood in ${e.stackTrace.firstOrNull { it.className.startsWith("app.cams.") }?.methodName}: ${e.javaClass.simpleName}")
            throw NotFrigateException("Invalid server response")
        }
    }

    private companion object {
        val JSON = "application/json".toMediaType()
    }
}

package app.cams.client.data

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import app.cams.client.domain.logPath
import app.cams.client.domain.FrigateUrls
import app.cams.client.domain.isFrigatePage
import app.cams.client.domain.isFrigateVersion
import app.cams.client.domain.ServerConfig
import app.cams.client.domain.certificateFingerprint
import okhttp3.Connection
import okhttp3.ConnectionPool
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

/** What went wrong, so the screen can say it in the phone's language (ui/ErrorText.kt). */
enum class ApiError { UNREACHABLE, CERTIFICATE_CHANGED, LOGIN_REJECTED, NOT_AUTHORIZED, SERVER_ERROR, EMPTY_RESPONSE, NOT_FRIGATE, PASSWORD_STORAGE }

/**
 * [message] stays English for logs and tests; [detail] is technical text shown as is (an HTTP code, a system error).
 */
open class ApiException(val kind: ApiError, message: String, val detail: String? = null) : Exception(message)

/** The server refused the credentials (HTTP 401/403, or the login was rejected). */
class AuthException(kind: ApiError, message: String, detail: String? = null) : ApiException(kind, message, detail)

/** The server answered with an HTTP error other than 401/403 (e.g. 404 from a proxy on the wrong path, 502). */
class HttpStatusException(val code: Int) : ApiException(ApiError.SERVER_ERROR, "Server error (HTTP $code)", "HTTP $code")

/** Something answered, but not with Frigate's API (e.g. a reverse proxy page or another app). */
class NotFrigateException(message: String) : ApiException(ApiError.NOT_FRIGATE, message)

/**
 * Keeps the session cookies between runs, so a start needs no login (slow on the server on purpose). [address] is the
 * server's base URL, so a session is only ever given back for the server it came from.
 */
interface SessionStore {
    fun load(address: String): String?
    fun save(address: String, cookies: String)
}

/** [sessions] for an https [address] only: over http nothing proves the server, so no session is kept to be sent at start. */
fun sessionsFor(address: String, sessions: SessionStore?): SessionStore? = sessions.takeIf { address.startsWith("https://") }

/** Cookies in memory, started from and copied to [sessions] when there is one. Used on network threads only. */
private class SessionCookieJar(
    private val address: String,
    private val sessions: SessionStore?,
    private val connections: ConnectionPool,
    private val network: () -> Long?,
) : CookieJar {
    // Over http nothing proves the server, and on another network its address can be another machine: the cookies are
    // used only on the network they came from. Asked at every request, so none goes out before a change is noticed.
    private val bound = !address.startsWith("https://")
    private var cookiesFrom: Long? = null
    // OkHttp asks for the cookies and hands over those of the answer on the same thread, so this is the network the
    // answered request went out on, whatever other requests did meanwhile.
    private val sentOn = ThreadLocal<Long?>()

    // Stored as one Set-Cookie text per line; read at the first request, not when the app draws its first screen.
    private val server = address.toHttpUrlOrNull()
    private val cookies: MutableList<Cookie> by lazy {
        val lines = if (server == null) emptyList() else sessions?.load(address).orEmpty().lines()
        lines.mapNotNull { Cookie.parse(server!!, it) }.toMutableList()
    }

    /** What is kept: the cookies of the configured server, not those of another host a redirect led to. */
    private fun own() = cookies.filter { it.domain == server?.host || (!it.hostOnly && server?.host.orEmpty().endsWith("." + it.domain)) }

    /** Whether the network is still the one this thread's last request went out on; always so over https. */
    fun sameNetwork(): Boolean = !bound || network() == sentOn.get()

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (bound && (sentOn.get() != cookiesFrom || network() != cookiesFrom)) return // from the network before
        val before = own().map { it.name to it.value }
        this.cookies.removeAll { old -> cookies.any { it.name == old.name && it.domain == old.domain && it.path == old.path } }
        this.cookies.addAll(cookies)
        // Written only when something changed: a proxy may repeat its cookie in every answer.
        val now = own()
        if (now.map { it.name to it.value } != before) sessions?.save(address, now.joinToString("\n"))
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        if (bound) {
            val current = network()
            if (current != cookiesFrom) {
                cookies.clear()
                // A connection left open would still lead to the machine of the network before.
                connections.evictAll()
            }
            cookiesFrom = current
            sentOn.set(current)
        }
        val now = System.currentTimeMillis()
        cookies.removeAll { it.expiresAt < now }
        return cookies.filter { it.matches(url) }
    }
}

/** Refuses, before anything is sent, a connection first used on another network: it leads to the machine of that one. */
private class OneNetworkPerConnection(private val network: () -> Long?) : Interceptor {
    private val firstUsedOn = java.util.WeakHashMap<Connection, Long?>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val connection = chain.connection()
        if (connection != null) {
            val now = network()
            val first = synchronized(firstUsedOn) { if (connection in firstUsedOn) firstUsedOn[connection] else now.also { firstUsedOn[connection] = it } }
            if (first != now) {
                connection.socket().close()
                throw java.io.IOException("The network has changed")
            }
        }
        return chain.proceed(chain.request())
    }
}

/** Writes the requests that fail to the log: what was asked (without names), and the status or the network error. */
private object FailureLog : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val what = "${request.method} ${logPath(request.url.encodedPath)}"
        try {
            return chain.proceed(request).also { if (it.code >= 400) AppLog.add("$what: HTTP ${it.code}") }
        } catch (e: java.io.IOException) {
            // Closing a screen cancels its requests: not a failure.
            if (!chain.call().isCanceled()) AppLog.add(what, e)
            throw e
        }
    }
}

object HttpClientFactory {
    private val JSON = "application/json".toMediaType()

    /** Once with the session another request has just opened, once after a login of its own. */
    private const val MAX_RETRIES = 2

    /** Enough for the head of Frigate's page, where the title is. */
    private const val IDENTITY_MAX_BYTES = 4096L

    /**
     * The returned client logs in when Frigate answers 401, so every request
     * (API, images, video) recovers from an expired session without extra code. [network] identifies the network in use.
     */
    fun create(config: ServerConfig, urls: FrigateUrls, sessions: SessionStore? = null, network: () -> Long? = { null }, onCertificate: (String) -> Unit = {}): OkHttpClient {
        java.net.URI(config.baseUrl).host?.let { AppLog.hide(it, "server") }
        AppLog.hide(config.username, "user")
        val connections = ConnectionPool()
        val jar = SessionCookieJar(config.baseUrl, sessions.takeIf { config.username.isNotEmpty() }, connections, network)
        val builder = OkHttpClient.Builder()
            .connectionPool(connections)
            .cookieJar(jar)
            .addInterceptor(FailureLog)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            // A redirect from https to http would carry the session cookie in clear text.
            .followSslRedirects(false)
        if (!config.baseUrl.startsWith("https://")) builder.addNetworkInterceptor(OneNetworkPerConnection(network))
        if (config.trustSelfSigned) trustPinned(builder, java.net.URI(config.baseUrl).host, config.certSha256, onCertificate)
        val plain = builder.build()
        if (config.username.isEmpty()) return plain
        val anonymous = plain.newBuilder().cookieJar(CookieJar.NO_COOKIES).build()
        return plain.newBuilder().authenticator { _, response ->
            val isLogin = response.request.url.toString() == urls.login()
            if (isLogin || generateSequence(response) { it.priorResponse }.count() > MAX_RETRIES) null
            else synchronized(plain) {
                // The retry goes out on the connection of this 401: not with a session, if that was another network.
                if (!jar.sameNetwork()) return@synchronized null
                // Requests sent together all get 401, but one login serves them all: the server makes a login slow on
                // purpose, and one after another they delayed the start by seconds. Other cookies than the ones this
                // request sent mean someone logged in meanwhile; if that is not so, the second 401 logs in.
                val sent = response.networkResponse?.request?.header("Cookie").orEmpty()
                val now = plain.cookieJar.loadForRequest(response.request.url).joinToString("; ") { "${it.name}=${it.value}" }
                when {
                    now.isNotEmpty() && now != sent -> response.request
                    // Over http another machine can have this address at another network: no password to a stranger.
                    !config.baseUrl.startsWith("https://") &&
                        !(isFrigate(anonymous, urls) && jar.sameNetwork()) -> null
                    login(plain, config, urls) -> response.request
                    else -> null
                }
            }
        }.build()
    }

    /** Whether Frigate answers at [urls], asked without a login. Throws on network errors. */
    fun isFrigate(client: OkHttpClient, urls: FrigateUrls): Boolean {
        // Over new connections: one left open from the network before would answer for the wrong place.
        val fresh = client.newBuilder().connectionPool(ConnectionPool()).build()
        fun start(url: String): String = fresh.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (response.isSuccessful) response.body?.let { readStart(it, IDENTITY_MAX_BYTES) }.orEmpty() else ""
        }
        try {
            return isFrigatePage(start(urls.webPage())) || isFrigateVersion(start(urls.version()))
        } finally {
            fresh.connectionPool.evictAll()
        }
    }

    /** Returns true on success, false on rejected credentials; throws on network errors. */
    fun login(client: OkHttpClient, config: ServerConfig, urls: FrigateUrls): Boolean {
        val body = buildJsonObject { put("user", config.username); put("password", config.password) }
            .toString().toRequestBody(JSON)
        val request = Request.Builder().url(urls.login()).post(body).build()
        client.newCall(request).execute().use {
            if (it.isSuccessful) AppLog.add("Logged in")
            return it.isSuccessful
        }
    }

    /**
     * Self-signed HTTPS, opt-in per server: only the certificate pinned at setup is accepted (by its SHA-256), so a
     * different certificate (someone in the middle) is refused. With [pin] null (only while setting up) the
     * certificate is accepted and reported through [onCertificate], so the user can confirm it and it gets pinned.
     */
    private fun trustPinned(builder: OkHttpClient.Builder, host: String, pin: String?, onCertificate: (String) -> Unit) {
        val pinned = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {
                throw CertificateException("Client certificates are not used")
            }

            override fun checkServerTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {
                val leaf = chain.firstOrNull() ?: throw CertificateException("No server certificate")
                val fingerprint = certificateFingerprint(leaf.encoded)
                if (pin == null) onCertificate(fingerprint)
                else if (!fingerprint.equals(pin, ignoreCase = true)) throw CertificateException(CERTIFICATE_CHANGED)
            }

            override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = emptyArray()
        }
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(pinned), SecureRandom()) }
        // The pinned certificate is what proves the server; the name check only keeps the client on that one host.
        builder.sslSocketFactory(ssl.socketFactory, pinned).hostnameVerifier { h, _ -> h == host }
    }

    /** Marks the failure of a pinned certificate check, so it can be explained to the user. */
    const val CERTIFICATE_CHANGED = "Server certificate does not match the one trusted at setup"
}

/** At most [max] bytes from the start of [body], as text; a shorter answer comes back whole. */
fun readStart(body: okhttp3.ResponseBody, max: Long): String {
    val source = body.source()
    source.request(max) // reads up to max bytes; false (not an error) when the answer is shorter
    return source.buffer.readUtf8(minOf(source.buffer.size, max))
}

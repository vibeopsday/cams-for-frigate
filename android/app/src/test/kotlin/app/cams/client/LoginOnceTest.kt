package app.cams.client

import app.cams.client.data.HttpClientFactory
import app.cams.client.data.SessionStore
import app.cams.client.data.sessionsFor
import app.cams.client.domain.FrigateUrls
import app.cams.client.domain.ServerConfig
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * At start several requests go out at once, before there is a session. The server's login is slow on purpose (password
 * hashing), so one login must serve them all. The server here is a few lines on the loopback interface; no network.
 */
class LoginOnceTest {
    private val logins = AtomicInteger()
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val base = "http://localhost:${server.localPort}"

    /** What the server shows without a login; Frigate's page has this title. */
    @Volatile private var webPage = "<html><head><title>Frigate</title></head></html>"
    private val cookiesSeen = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val refused = AtomicInteger()
    @Volatile private var keepOpen = false
    @Volatile private var networkNow: () -> Long = { 0 }
    private val networksOfSocket = java.util.concurrent.ConcurrentHashMap<Int, MutableSet<Long>>()
    @Volatile private var duringPage: (() -> Unit)? = null
    @Volatile private var duringLogin: (() -> Unit)? = null
    @Volatile private var redirectTo: String? = null

    @After fun stop() = server.close()

    /** Answers 401 without the current session; the first [together] such answers wait for each other. */
    private fun serve(together: Int, extraCookieOn401: String? = null) {
        val waiting = CountDownLatch(together)
        thread(isDaemon = true) {
            while (true) {
                val socket = try { server.accept() } catch (_: java.io.IOException) { break }
                thread(isDaemon = true) {
                    socket.use {
                        val input = it.getInputStream().bufferedReader()
                        do answer(it, input, waiting, extraCookieOn401) while (keepOpen && !it.isClosed)
                    }
                }
            }
        }
    }

    private fun answer(socket: Socket, input: java.io.BufferedReader, waiting: CountDownLatch, extraCookie: String?) {
        val path = input.readLine()?.split(" ")?.get(1) ?: return socket.close()
        networksOfSocket.getOrPut(socket.port) { java.util.concurrent.CopyOnWriteArraySet() } += networkNow()
        val headers = generateSequence { input.readLine()?.takeIf { it.isNotEmpty() } }.map { it.lowercase() }.toList()
        val length = headers.firstOrNull { it.startsWith("content-length:") }?.substringAfter(":")?.trim()?.toInt() ?: 0
        repeat(length) { input.read() }
        headers.filterTo(cookiesSeen) { it.startsWith("cookie:") }
        val session = headers.any { it.startsWith("cookie:") && "session=s${logins.get()}" in it }
        var body = ""
        val (status, cookie) = when {
            path == "/" -> { duringPage?.invoke(); body = webPage; "200 OK" to null }
            path == "/api/config" && redirectTo != null -> "302 Found\r\nLocation: $redirectTo/other" to null
            path == "/other" -> "200 OK" to "foreign=1"
            path == "/api/login" -> { duringLogin?.invoke(); "200 OK" to "session=s${logins.incrementAndGet()}" }
            session -> "200 OK" to null
            else -> {
                refused.incrementAndGet()
                waiting.countDown()
                waiting.await(10, TimeUnit.SECONDS)
                "401 Unauthorized" to extraCookie
            }
        }
        val setCookie = cookie?.let { "Set-Cookie: $it; Path=/\r\n" }.orEmpty()
        socket.getOutputStream().write("HTTP/1.1 $status\r\n${setCookie}Content-Length: ${body.length}\r\n${if (keepOpen) "" else "Connection: close\r\n"}\r\n$body".toByteArray())
    }

    private class FakeSessions : SessionStore {
        val saved = HashMap<String, String>()
        override fun load(address: String) = saved[address]
        override fun save(address: String, cookies: String) { saved[address] = cookies }
    }

    /** Each call is a new client, as after the app was closed; only [sessions] is kept. */
    private fun codesOf(requests: Int, user: String = "user", sessions: SessionStore? = null): List<Int> {
        val http = HttpClientFactory.create(ServerConfig(base, user, "test", false), FrigateUrls(base), sessions)
        val pool = Executors.newFixedThreadPool(requests)
        try {
            val call = Callable { http.newCall(Request.Builder().url("$base/api/config").build()).execute().use { it.code } }
            return pool.invokeAll(List(requests) { call }).map { it.get() }
        } finally {
            pool.shutdown()
        }
    }

    @Test fun requestsSentTogetherShareOneLogin() {
        serve(together = 3)
        assertEquals(listOf(200, 200, 200), codesOf(3))
        assertEquals(1, logins.get())
    }

    // A proxy in front of Frigate may set its own cookie on the 401 itself; that is not a session, so log in still.
    @Test fun aProxyCookieIsNotTakenForASession() {
        serve(together = 1, extraCookieOn401 = "sticky=a")
        assertEquals(listOf(200), codesOf(1))
        assertEquals(1, logins.get())
    }

    @Test fun aRestartGoesOnWithTheSavedSession() {
        serve(together = 1)
        val sessions = FakeSessions()
        assertEquals(listOf(200), codesOf(1, sessions = sessions))
        assertEquals(listOf(200), codesOf(1, sessions = sessions))
        assertEquals(1, logins.get())
    }

    // Expired, or ended by the server (e.g. the password was changed): log in again and keep the new session.
    @Test fun aRefusedSavedSessionLogsInAgain() {
        serve(together = 1)
        val sessions = FakeSessions()
        codesOf(1, sessions = sessions)
        logins.incrementAndGet() // the server now accepts only a newer session
        assertEquals(listOf(200), codesOf(1, sessions = sessions))
        assertEquals(3, logins.get())
        assertTrue("session=s3" in sessions.saved.getValue(base))
    }

    @Test fun anUnreadableSavedSessionIsIgnored() {
        serve(together = 1)
        val sessions = FakeSessions().apply { saved[base] = "\n;;=\u0000" }
        assertEquals(listOf(200), codesOf(1, sessions = sessions))
        assertEquals(1, logins.get())
    }

    @Test fun nothingIsSavedWithoutALogin() {
        serve(together = 1, extraCookieOn401 = "sticky=a")
        val sessions = FakeSessions()
        assertEquals(listOf(401), codesOf(1, user = "", sessions = sessions))
        assertTrue(sessions.saved.isEmpty())
    }

    // A redirect can lead to another host; its cookies must not come back later as the Frigate server's own.
    @Test fun anotherHostsCookieIsNotSaved() {
        redirectTo = "http://${InetAddress.getLoopbackAddress().hostAddress}:${server.localPort}"
        serve(together = 1)
        val sessions = FakeSessions()
        assertEquals(listOf(200), codesOf(1, sessions = sessions))
        assertTrue(sessions.saved.values.none { "foreign" in it })
    }

    // Over http nothing proves the server: at another network a saved session would go to whoever has that address.
    @Test fun sessionsAreKeptOnlyForHttps() {
        val sessions = FakeSessions()
        assertSame(sessions, sessionsFor("https://nvr.lan:8971", sessions))
        assertNull(sessionsFor("http://nvr.lan:8971", sessions))
    }

    // Over http another machine can have the server's address at another network; it must not be given the password.
    @Test fun noPasswordOverHttpToSomethingElse() {
        webPage = "<html><head><title>Router</title></head></html>"
        serve(together = 1)
        assertEquals(listOf(401), codesOf(1))
        assertEquals(0, logins.get())
    }

    /** One client, one request on each of [networks]; what each answered. */
    private fun codesOn(vararg networks: Long?): List<Int> {
        var now: Long? = null
        val http = HttpClientFactory.create(ServerConfig(base, "user", "test", false), FrigateUrls(base), network = { now })
        return networks.map { network ->
            now = network
            http.newCall(Request.Builder().url("$base/api/config").build()).execute().use { it.code }
        }
    }

    // Over http another machine can have the server's address on the next network; it must not be given the session.
    @Test fun anHttpSessionStaysOnItsNetwork() {
        serve(together = 1)
        var now = 1L
        val http = HttpClientFactory.create(ServerConfig(base, "user", "test", false), FrigateUrls(base), network = { now })
        fun code() = http.newCall(Request.Builder().url("$base/api/config").build()).execute().use { it.code }
        assertEquals(listOf(200, 200), listOf(code(), code()))
        assertEquals(1, logins.get())
        webPage = "<html><head><title>Router</title></head></html>"
        cookiesSeen.clear()
        now = 2L
        assertEquals(401, code())
        assertTrue(cookiesSeen.isEmpty())
    }

    @Test fun backOnAKnownServerItLogsInAgain() {
        serve(together = 1)
        assertEquals(listOf(200, 200), codesOn(1, 2))
        assertEquals(2, logins.get())
    }

    // The login is slow: its answer can arrive when another request has already gone out on the next network.
    @Test fun aLateLoginAnswerDoesNotMoveToTheNextNetwork() {
        serve(together = 1)
        val now = java.util.concurrent.atomic.AtomicLong(1)
        val http = HttpClientFactory.create(ServerConfig(base, "user", "test", false), FrigateUrls(base), network = { now.get() })
        fun code() = http.newCall(Request.Builder().url("$base/api/config").build()).execute().use { it.code }
        var other: Thread? = null
        duringLogin = {
            webPage = "<html><head><title>Router</title></head></html>"
            now.set(2)
            val before = refused.get()
            other = thread { code() }
            while (refused.get() == before) Thread.onSpinWait()
        }
        assertEquals(401, code())
        other?.join()
        assertTrue(cookiesSeen.none { "session=" in it })
    }

    // Checked on one network, sent on the next: the check says nothing about the server there.
    @Test fun noPasswordWhenTheNetworkChangesAfterTheCheck() {
        serve(together = 1)
        val now = java.util.concurrent.atomic.AtomicLong(1)
        val http = HttpClientFactory.create(ServerConfig(base, "user", "test", false), FrigateUrls(base), network = { now.get() })
        duringPage = { now.set(2) }
        assertEquals(401, http.newCall(Request.Builder().url("$base/api/config").build()).execute().use { it.code })
        assertEquals(0, logins.get())
    }

    // A connection busy while the network changes goes back among the open ones afterwards; it must not be used again.
    @Test fun aConnectionIsUsedOnOneNetworkOnly() {
        keepOpen = true
        val now = java.util.concurrent.atomic.AtomicLong(1)
        serve(together = 1)
        val http = HttpClientFactory.create(ServerConfig(base, "", "", false), FrigateUrls(base), network = { now.get() })
        fun get(path: String) = try {
            http.newCall(Request.Builder().url(base + path).build()).execute().use { it.body?.string() }
        } catch (_: java.io.IOException) {
            null
        }
        networkNow = { now.get() }
        duringPage = {
            duringPage = null
            now.set(2)
            thread { get("/other") }.join()
        }
        get("/")
        repeat(3) { get("/other") }
        assertTrue(networksOfSocket.size > 1)
        assertTrue(networksOfSocket.values.all { it.size == 1 })
    }
}

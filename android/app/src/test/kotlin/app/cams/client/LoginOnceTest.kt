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
    @Volatile private var redirectTo: String? = null

    @After fun stop() = server.close()

    /** Answers 401 without the current session; the first [together] such answers wait for each other. */
    private fun serve(together: Int, extraCookieOn401: String? = null) {
        val waiting = CountDownLatch(together)
        thread(isDaemon = true) {
            while (true) {
                val socket = try { server.accept() } catch (_: java.io.IOException) { break }
                thread(isDaemon = true) { socket.use { answer(it, waiting, extraCookieOn401) } }
            }
        }
    }

    private fun answer(socket: Socket, waiting: CountDownLatch, extraCookie: String?) {
        val input = socket.getInputStream().bufferedReader()
        val path = input.readLine()?.split(" ")?.get(1) ?: return
        val headers = generateSequence { input.readLine()?.takeIf { it.isNotEmpty() } }.map { it.lowercase() }.toList()
        val length = headers.firstOrNull { it.startsWith("content-length:") }?.substringAfter(":")?.trim()?.toInt() ?: 0
        repeat(length) { input.read() }
        val session = headers.any { it.startsWith("cookie:") && "session=s${logins.get()}" in it }
        var body = ""
        val (status, cookie) = when {
            path == "/" -> { body = webPage; "200 OK" to null }
            path == "/api/config" && redirectTo != null -> "302 Found\r\nLocation: $redirectTo/other" to null
            path == "/other" -> "200 OK" to "foreign=1"
            path == "/api/login" -> "200 OK" to "session=s${logins.incrementAndGet()}"
            session -> "200 OK" to null
            else -> {
                waiting.countDown()
                waiting.await(10, TimeUnit.SECONDS)
                "401 Unauthorized" to extraCookie
            }
        }
        val setCookie = cookie?.let { "Set-Cookie: $it; Path=/\r\n" }.orEmpty()
        socket.getOutputStream().write("HTTP/1.1 $status\r\n${setCookie}Content-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray())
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
}

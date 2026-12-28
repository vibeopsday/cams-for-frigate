package app.cams.client

import app.cams.client.data.ApiException
import app.cams.client.data.AuthException
import app.cams.client.data.FrigateClient
import app.cams.client.data.HttpStatusException
import app.cams.client.data.ApiError
import app.cams.client.data.readStart
import app.cams.client.data.NotFrigateException
import app.cams.client.domain.FrigateUrls
import app.cams.client.domain.ServerConfig
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The setup tells "wrong login" and "not Frigate" apart by the type of error; no network, canned answers. */
class FrigateClientErrorsTest {
    private fun client(code: Int, type: String, body: String): FrigateClient {
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("x")
                .body(body.toResponseBody(type.toMediaType())).build()
        }.build()
        return FrigateClient({ http }, { FrigateUrls("http://h") }, ServerConfig("http://h", "", "", false))
    }

    private fun errorOf(c: FrigateClient): ApiException = try {
        runBlocking { c.cameras() }
        fail("expected an error")
        throw IllegalStateException()
    } catch (e: ApiException) {
        e
    }

    @Test fun unauthorizedIsAuthException() {
        assertTrue(errorOf(client(401, "application/json", "{}")) is AuthException)
    }

    @Test fun htmlIsNotFrigate() {
        assertTrue(errorOf(client(200, "text/html", "<html>proxy</html>")) is NotFrigateException)
    }

    @Test fun serverErrorIsPlainApiException() {
        val e = errorOf(client(500, "text/plain", "boom"))
        assertFalse(e is AuthException)
        assertFalse(e is NotFrigateException)
    }

    // A proxy answering 404/502 is an answer (wrong path, Frigate down), not "nothing answered".
    @Test fun notFoundIsHttpStatus() {
        val e = errorOf(client(404, "text/html", "<html>not found</html>"))
        assertTrue(e is HttpStatusException)
        assertTrue((e as HttpStatusException).code == 404)
    }

    // Every error the user can see carries a kind, so the screen words it in the phone's language.
    @Test fun errorsCarryAKind() {
        assertEquals(ApiError.NOT_AUTHORIZED, errorOf(client(401, "application/json", "{}")).kind)
        assertEquals(ApiError.NOT_FRIGATE, errorOf(client(200, "text/html", "<html></html>")).kind)
        assertEquals(ApiError.SERVER_ERROR, errorOf(client(502, "text/html", "bad gateway")).kind)
    }

    // The home check reads only the start of the answer; a short one (Frigate's version) must come back whole.
    @Test fun shortAnswerIsReadWhole() =
        assertEquals("0.18.4-e078001", readStart("0.18.4-e078001".toResponseBody("text/plain".toMediaType()), 64))

    @Test fun longAnswerIsCut() =
        assertEquals("x".repeat(64), readStart("x".repeat(10_000).toResponseBody("text/html".toMediaType()), 64))
}

/** Marking alerts as viewed is the only thing the app changes on the server. */
class MarkViewedTest {
    @Test fun sendsTheIds() {
        var sent = ""
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            sent = "${request.method} ${request.url} " + okio.Buffer().also { request.body!!.writeTo(it) }.readUtf8()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("x")
                .body("{}".toResponseBody("application/json".toMediaType())).build()
        }.build()
        runBlocking { FrigateClient({ http }, { FrigateUrls("http://h") }, ServerConfig("http://h", "", "", false)).markViewed(listOf("1.2-a")) }
        assertEquals("""POST http://h/api/reviews/viewed {"ids":["1.2-a"],"reviewed":true}""", sent)
    }

    // Without it Frigate's proxy repeats its answer of the last 5 seconds, from before the marking.
    @Test fun alertsAndCountsAreAskedForFresh() {
        val asked = mutableListOf<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            asked += "${chain.request().url.encodedPath} ${chain.request().header("X-Cache-Bypass")}"
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("x")
                .body("[]".toResponseBody("application/json".toMediaType())).build()
        }.build()
        val api = FrigateClient({ http }, { FrigateUrls("http://h") }, ServerConfig("http://h", "", "", false))
        runBlocking { api.alerts(null, 5); api.alertDays("UTC") }
        assertEquals(listOf("/api/review 1", "/api/review/summary 1"), asked)
    }
}

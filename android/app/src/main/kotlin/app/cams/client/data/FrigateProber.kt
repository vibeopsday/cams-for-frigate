package app.cams.client.data

import app.cams.client.domain.FrigateUrls
import app.cams.client.domain.ProbeOutcome
import app.cams.client.domain.ProbeResult
import app.cams.client.domain.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/**
 * Tells what one address is, for the guided setup: nothing there, a server with a certificate the phone does not
 * trust, Frigate refusing the login, something that is not Frigate, or Frigate itself. The credentials are sent only
 * once the connection is trusted (by the phone, or by the [pin] the user confirmed).
 */
class FrigateProber(private val connectTimeoutMs: Long = 5_000) {

    suspend fun probe(address: String, username: String, password: String, pin: String?): ProbeResult =
        withContext(Dispatchers.IO) {
            if (pin == null) reachability(address)?.let { return@withContext it }
            val connection = Connection(ServerConfig(address, username, password, pin != null, pin))
            try {
                connection.api.connect()
                ProbeResult(address, ProbeOutcome.OK, cameras = connection.api.cameras().size)
            } catch (_: AuthException) {
                ProbeResult(address, ProbeOutcome.LOGIN_REJECTED)
            } catch (_: NotFrigateException) {
                ProbeResult(address, ProbeOutcome.NOT_FRIGATE)
            } catch (_: HttpStatusException) {
                // It answered (a proxy on the wrong path, or Frigate down behind it): not "nothing there".
                ProbeResult(address, ProbeOutcome.NOT_FRIGATE)
            } catch (_: ApiException) {
                ProbeResult(address, ProbeOutcome.UNREACHABLE)
            } finally {
                connection.close()
            }
        }

    /** Null when the address answers over a connection the phone trusts; otherwise why not. */
    private fun reachability(address: String): ProbeResult? {
        val client = OkHttpClient.Builder()
            .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
            .build()
        return try {
            client.newCall(Request.Builder().url(FrigateUrls(address).version()).build()).execute().close()
            null
        } catch (_: SSLException) {
            // Either a certificate the phone does not trust, or no TLS at all on that port.
            fingerprint(address)?.let { ProbeResult(address, ProbeOutcome.UNTRUSTED_CERTIFICATE, it) }
                ?: ProbeResult(address, ProbeOutcome.UNREACHABLE)
        } catch (_: IOException) {
            ProbeResult(address, ProbeOutcome.UNREACHABLE)
        } finally {
            client.dispatcher.executorService.shutdown()
            client.connectionPool.evictAll()
        }
    }

    /** The certificate the server presents, read without sending any credentials; null if there is no TLS handshake. */
    private fun fingerprint(address: String): String? {
        val capture = Connection(ServerConfig(address, "", "", trustSelfSigned = true, certSha256 = null))
        return try {
            capture.http.newCall(Request.Builder().url(capture.urls.version()).build()).execute().close()
            capture.seenCertificate
        } catch (_: IOException) {
            capture.seenCertificate
        } finally {
            capture.close()
        }
    }
}

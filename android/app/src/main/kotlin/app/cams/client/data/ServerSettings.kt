package app.cams.client.data

import android.content.Context
import android.util.Base64
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import app.cams.client.domain.Restored
import app.cams.client.domain.ServerConfig
import app.cams.client.domain.restoreConfig
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface ServerSettings {
    fun load(): Restored

    /** Throws [ApiException] when the password cannot be stored securely. */
    fun save(config: ServerConfig)
    fun clear()

    /** The sessions of the saved server; [save] and [clear] forget them, as the login may have changed. */
    val sessions: SessionStore
}

/** App-private SharedPreferences; the password is encrypted with an Android Keystore key. */
class PrefsServerSettings(context: Context) : ServerSettings {
    private val prefs = context.getSharedPreferences("server", Context.MODE_PRIVATE)
    private val box = SecretBox()

    override fun load(): Restored {
        val stored = prefs.getString(KEY_PASSWORD, null)
        return restoreConfig(
            url = prefs.getString(KEY_URL, null),
            user = prefs.getString(KEY_USER, "") ?: "",
            storedPassword = stored,
            decryptedPassword = stored?.let { box.decrypt(it) },
            trust = prefs.getBoolean(KEY_TRUST, false),
            pin = prefs.getString(KEY_PIN, null),
            remote = prefs.getString(KEY_REMOTE, null),
        )
    }

    override fun save(config: ServerConfig) {
        val encrypted = try {
            box.encrypt(config.password)
        } catch (e: Exception) {
            // The phone's secure key store can fail (rare, device specific); better a clear message than a crash.
            throw ApiException(ApiError.PASSWORD_STORAGE, "Could not store the password securely", e.javaClass.simpleName)
        }
        prefs.edit()
            .apply { prefs.all.keys.filter { it.startsWith(KEY_SESSION) }.forEach(::remove) }
            .putString(KEY_URL, config.baseUrl)
            .putString(KEY_USER, config.username)
            .putString(KEY_PASSWORD, encrypted)
            .putBoolean(KEY_TRUST, config.trustSelfSigned)
            .putString(KEY_PIN, config.certSha256)
            .putString(KEY_REMOTE, config.remoteUrl)
            .apply()
    }

    override fun clear() = prefs.edit().clear().apply()

    // Encrypted like the password. Any failure of the key store only means one more login.
    override val sessions = object : SessionStore {
        override fun load(address: String) = prefs.getString(KEY_SESSION + address, null)?.let(box::decrypt)

        override fun save(address: String, cookies: String) {
            val encrypted = try { box.encrypt(cookies) } catch (_: Exception) { return }
            prefs.edit().putString(KEY_SESSION + address, encrypted).apply()
        }
    }

    private companion object {
        const val KEY_URL = "url"
        const val KEY_USER = "user"
        const val KEY_PASSWORD = "password"
        const val KEY_TRUST = "trust_self_signed"
        const val KEY_PIN = "cert_sha256"
        const val KEY_SESSION = "session:"
        const val KEY_REMOTE = "remote_url"
    }
}

private class SecretBox {
    private fun key(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv + cipher.doFinal(plain.toByteArray()), Base64.NO_WRAP)
    }

    fun decrypt(encoded: String): String? = try {
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORM)
            .apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_SIZE)) }
        String(cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE))
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "cams_settings"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}

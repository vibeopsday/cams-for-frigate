package app.cams.client.data

import android.content.Context
import android.content.SharedPreferences

/**
 * The shape (width / height) of each camera's video, remembered between runs. Knowing it before the stream starts lets
 * the placeholder and the layout match the video from the first frame, so nothing is stretched or resized while the
 * real stream is being opened. Kept in app-private storage; nothing here is secret.
 */
object AspectCache {
    private var prefs: SharedPreferences? = null
    private val values = HashMap<String, Float>()

    fun init(context: Context) {
        val p = context.getSharedPreferences("aspects", Context.MODE_PRIVATE)
        prefs = p
        p.all.forEach { (key, value) -> (value as? Float)?.takeIf { it in VALID }?.let { values[key] = it } }
    }

    operator fun get(key: String): Float? = values[key]

    operator fun set(key: String, value: Float) {
        if (value !in VALID || values[key] == value) return
        values[key] = value
        prefs?.edit()?.putFloat(key, value)?.apply()
    }

    /** Forgets everything (used when the server changes: camera names may mean something else there). */
    fun clear() {
        values.clear()
        prefs?.edit()?.clear()?.apply()
    }

    private val VALID = 0.2f..5f
}

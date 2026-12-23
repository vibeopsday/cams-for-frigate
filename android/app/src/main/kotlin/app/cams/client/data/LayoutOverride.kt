package app.cams.client.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf

data class LayoutData(val left: List<String>, val right: List<String>)

/** User-defined camera layout: which cameras go in the left vs right column of the Live grid. */
object LayoutOverride {
    private var prefs: SharedPreferences? = null

    /** null = automatic layout (portrait cameras auto-placed on the right). */
    val layout: MutableState<LayoutData?> = mutableStateOf(null)

    /** Order of the cameras when swiping in full screen; null = follow the Live grid. */
    val swipe: MutableState<List<String>?> = mutableStateOf(null)

    fun init(context: Context) {
        val p = context.getSharedPreferences("layout_override", Context.MODE_PRIVATE)
        prefs = p
        swipe.value = p.getString("swipe", null)?.split(",")?.filter { it.isNotEmpty() }
        val left = p.getString("left", null)?.split(",")?.filter { it.isNotEmpty() } ?: return
        val right = p.getString("right", null)?.split(",")?.filter { it.isNotEmpty() } ?: return
        layout.value = LayoutData(left, right)
    }

    fun save(data: LayoutData) {
        layout.value = data
        prefs?.edit()
            ?.putString("left", data.left.joinToString(","))
            ?.putString("right", data.right.joinToString(","))
            ?.apply()
    }

    /** Returns the camera list sorted by override order (left column first, then right, then any new cameras). */
    fun applyOrder(cameras: List<String>): List<String> {
        val data = layout.value ?: return cameras
        val rawSet = cameras.toSet()
        val known = data.left.toSet() + data.right.toSet()
        val new = cameras.filter { it !in known }
        return (data.left + data.right + new).filter { it in rawSet }
    }

    fun saveSwipe(order: List<String>) {
        swipe.value = order
        prefs?.edit()?.putString("swipe", order.joinToString(","))?.apply()
    }

    fun clearLayout() {
        layout.value = null
        prefs?.edit()?.remove("left")?.remove("right")?.apply()
    }

    fun clearSwipe() {
        swipe.value = null
        prefs?.edit()?.remove("swipe")?.apply()
    }

    fun clear() {
        layout.value = null
        swipe.value = null
        prefs?.edit()?.clear()?.apply()
    }
}

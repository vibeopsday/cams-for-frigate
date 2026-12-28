package app.cams.client

import app.cams.client.ui.Words
import android.app.Application
import app.cams.client.data.AppLog
import app.cams.client.data.AspectCache
import app.cams.client.data.LayoutOverride
import app.cams.client.data.PrefsServerSettings
import app.cams.client.data.ServerSettings

class CamsApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLog.init(filesDir)
        AppLog.add("Started ${BuildConfig.VERSION_NAME}")
        AspectCache.init(this)
        LayoutOverride.init(this)
        Words.init(this)
    }

    val settings: ServerSettings by lazy { PrefsServerSettings(this) }
}

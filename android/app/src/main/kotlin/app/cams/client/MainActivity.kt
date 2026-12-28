package app.cams.client

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.cams.client.data.AppLog
import app.cams.client.data.LanguageStore
import app.cams.client.ui.CamsTheme
import app.cams.client.ui.Words
import app.cams.client.ui.ProvideReconnect
import app.cams.client.ui.Root

class MainActivity : ComponentActivity() {
    // Before Android 13 the app applies the language chosen inside it; from 13 on the system does.
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(LanguageStore.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Words.refresh(this)
        enableEdgeToEdge()
        val settings = (application as CamsApp).settings
        setContent { CamsTheme { ProvideReconnect { Root(settings) } } }
    }

    override fun onStart() {
        super.onStart()
        AppLog.add("App in front")
    }

    override fun onStop() {
        super.onStop()
        AppLog.add("App in the background")
    }
}

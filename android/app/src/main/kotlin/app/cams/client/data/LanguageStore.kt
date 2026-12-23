package app.cams.client.data

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import app.cams.client.domain.AppLanguage
import app.cams.client.domain.languageFromTag
import java.util.Locale

/**
 * The language chosen inside the app. On Android 13+ the system keeps it (the same choice as Settings > Apps >
 * Language, so the two never disagree); before that a preference keeps it and every activity applies it itself.
 */
object LanguageStore {
    private const val PREFS = "ui"
    private const val KEY = "language"

    fun current(context: Context): AppLanguage =
        if (Build.VERSION.SDK_INT >= 33) {
            languageFromTag(context.getSystemService(LocaleManager::class.java).applicationLocales.get(0)?.toLanguageTag())
        } else {
            languageFromTag(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))
        }

    /** Applies [language]; the activity is recreated with it (by the system on 13+, here before that). */
    fun set(activity: Activity, language: AppLanguage) {
        if (Build.VERSION.SDK_INT >= 33) {
            activity.getSystemService(LocaleManager::class.java).applicationLocales = LocaleList.forLanguageTags(language.tag.orEmpty())
        } else {
            activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, language.tag).commit()
            activity.recreate()
        }
    }

    /** The context an activity should use: with the chosen language before Android 13, unchanged otherwise. */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val tag = current(base).tag ?: return base
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(Locale.forLanguageTag(tag)))
        return base.createConfigurationContext(config)
    }
}

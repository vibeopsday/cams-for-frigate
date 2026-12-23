package app.cams.client.domain

/** The languages the app has texts for; [PHONE] follows the phone's language. */
enum class AppLanguage(val tag: String?) { PHONE(null), ENGLISH("en"), ROMANIAN("ro") }

/** The choice behind a stored or system language tag; a language the app has no texts for means "phone language". */
fun languageFromTag(tag: String?): AppLanguage {
    val primary = tag?.substringBefore('-')?.substringBefore('_')?.lowercase().orEmpty()
    return AppLanguage.entries.firstOrNull { it.tag != null && it.tag == primary } ?: AppLanguage.PHONE
}

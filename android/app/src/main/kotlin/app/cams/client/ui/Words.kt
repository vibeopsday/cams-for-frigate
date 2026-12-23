package app.cams.client.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.cams.client.R
import app.cams.client.data.ApiError
import app.cams.client.data.ApiException
import app.cams.client.domain.Age
import app.cams.client.domain.AgeUnit

/**
 * Words for things decided outside the screens: errors met in background work, ages, Frigate's object labels.
 * Holds the application context only (set once in CamsApp), never an activity.
 */
object Words {
    private lateinit var app: Context

    fun init(context: Context) {
        app = context.applicationContext
    }

    /** Follows the activity's language (chosen inside the app) without keeping the activity itself. */
    fun refresh(activity: Context) {
        app = activity.applicationContext.createConfigurationContext(activity.resources.configuration)
    }

    /** The error in the phone's language; technical detail (an HTTP code, a system message) is kept as is. */
    fun error(e: ApiException): String {
        val detail = e.detail ?: e.message.orEmpty()
        return when (e.kind) {
            ApiError.UNREACHABLE -> app.getString(R.string.err_unreachable, detail)
            ApiError.CERTIFICATE_CHANGED -> app.getString(R.string.err_certificate_changed)
            ApiError.LOGIN_REJECTED -> app.getString(R.string.error_wrong_login)
            ApiError.NOT_AUTHORIZED -> app.getString(R.string.err_not_authorized, detail)
            ApiError.SERVER_ERROR -> app.getString(R.string.err_server, detail)
            ApiError.EMPTY_RESPONSE -> app.getString(R.string.err_empty)
            ApiError.NOT_FRIGATE -> app.getString(R.string.err_not_frigate)
            ApiError.PASSWORD_STORAGE -> app.getString(R.string.err_password_storage, detail)
        }
    }

    fun inProgress(): String = app.getString(R.string.in_progress)
}

/** "5 min ago" and the like, with the plural form of the phone's language. */
@Composable
fun ageText(age: Age): String {
    val n = age.count.toInt()
    return when (age.unit) {
        AgeUnit.JUST_NOW -> stringResource(R.string.age_just_now)
        AgeUnit.MINUTES -> pluralStringResource(R.plurals.age_minutes, n, n)
        AgeUnit.HOURS -> pluralStringResource(R.plurals.age_hours, n, n)
        AgeUnit.DAYS -> pluralStringResource(R.plurals.age_days, n, n)
    }
}

/** Frigate's object label in words: the common ones translated, any other one as Frigate names it ("ups_van" -> "Ups van"). */
@Composable
fun labelText(key: String?): String = when (key) {
    null -> stringResource(R.string.label_alert)
    "person" -> stringResource(R.string.label_person)
    "car" -> stringResource(R.string.label_car)
    "truck" -> stringResource(R.string.label_truck)
    "bus" -> stringResource(R.string.label_bus)
    "motorcycle" -> stringResource(R.string.label_motorcycle)
    "bicycle" -> stringResource(R.string.label_bicycle)
    "dog" -> stringResource(R.string.label_dog)
    "cat" -> stringResource(R.string.label_cat)
    "bird" -> stringResource(R.string.label_bird)
    "horse" -> stringResource(R.string.label_horse)
    "package" -> stringResource(R.string.label_package)
    "face" -> stringResource(R.string.label_face)
    "license_plate" -> stringResource(R.string.label_license_plate)
    else -> key.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

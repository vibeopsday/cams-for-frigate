package app.cams.client.data

import app.cams.client.domain.AlertDay
import app.cams.client.domain.RecordingDay
import app.cams.client.domain.LiveStream
import app.cams.client.domain.RecordingHour
import app.cams.client.domain.RecordingSegment
import app.cams.client.domain.ReviewItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import java.time.LocalDate

/** Lenient parsing of Frigate responses: unknown or missing fields never crash the app. */
object FrigateJson {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** True when [text] is Frigate's configuration (an object with "cameras"), whatever else it contains. */
    fun isFrigateConfig(text: String): Boolean = try {
        (json.parseToJsonElement(text) as? JsonObject)?.get("cameras") is JsonObject
    } catch (_: IllegalArgumentException) {
        false
    }

    fun parseCameras(text: String): List<String> {
        val cameras = (json.parseToJsonElement(text) as? JsonObject)?.get("cameras") as? JsonObject
            ?: return emptyList()
        return cameras.filter { (_, v) -> ((v as? JsonObject)?.get("enabled") as? JsonPrimitive)?.booleanOrNull != false }
            .keys.toList()
    }

    fun parseReviews(text: String): List<ReviewItem> {
        val array = json.parseToJsonElement(text) as? JsonArray ?: return emptyList()
        return array.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val data = o["data"] as? JsonObject
            val detections = data.strings("detections")
            ReviewItem(
                id = o.str("id") ?: return@mapNotNull null,
                camera = o.str("camera") ?: return@mapNotNull null,
                start = o.num("start_time")?.toLong() ?: return@mapNotNull null,
                end = o.num("end_time")?.toLong(),
                labels = (data.strings("objects") + data.strings("sub_labels")).distinct(),
                zones = data.strings("zones"),
                thumbEventId = detections.firstOrNull(),
                viewed = (o["has_been_reviewed"] as? JsonPrimitive)?.content?.let { it != "false" && it != "0" } ?: true,
            )
        }
    }

    /** The days with alerts; other entries of the answer (such as "last24Hours") are left out. */
    fun parseAlertDays(text: String): Map<LocalDate, AlertDay> {
        val days = json.parseToJsonElement(text) as? JsonObject ?: return emptyMap()
        return days.mapNotNull { (key, value) ->
            val day = try { LocalDate.parse(key) } catch (_: Exception) { return@mapNotNull null }
            val o = value as? JsonObject ?: return@mapNotNull null
            val total = o.num("total_alert")?.toInt() ?: 0
            if (total == 0) null else day to AlertDay(total, o.num("reviewed_alert")?.toInt() ?: 0)
        }.toMap()
    }

    fun viewedBody(ids: List<String>): String = buildJsonObject {
        put("ids", JsonArray(ids.map(::JsonPrimitive)))
        put("reviewed", JsonPrimitive(true))
    }.toString()

    /** camera -> `cameras.<name>.camera_fps` of the statistics; cameras without the field are left out. */
    fun parseCameraFps(text: String): Map<String, Float> {
        val cameras = (json.parseToJsonElement(text) as? JsonObject)?.get("cameras") as? JsonObject ?: return emptyMap()
        return cameras.mapNotNull { (name, value) ->
            (value as? JsonObject)?.num("camera_fps")?.let { name to it.toFloat() }
        }.toMap()
    }

    fun parseRecordingDays(text: String): List<RecordingDay> {
        val array = json.parseToJsonElement(text) as? JsonArray ?: return emptyList()
        return array.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val day = try { LocalDate.parse(o.str("day") ?: return@mapNotNull null) } catch (_: Exception) { return@mapNotNull null }
            val hours = (o["hours"] as? JsonArray).orEmpty().mapNotNull { h ->
                val ho = h as? JsonObject ?: return@mapNotNull null
                RecordingHour(
                    hour = ho.str("hour")?.toIntOrNull() ?: return@mapNotNull null,
                    events = ho.num("events")?.toInt() ?: 0,
                    durationSec = ho.num("duration")?.toInt() ?: 0,
                )
            }.sortedByDescending { it.hour }
            RecordingDay(day, hours)
        }.sortedByDescending { it.day }
    }

    /** camera -> live streams from `cameras.<name>.live.streams`; cameras without any are left out. */
    fun parseLiveStreams(text: String): Map<String, List<LiveStream>> {
        val cameras = (json.parseToJsonElement(text) as? JsonObject)?.get("cameras") as? JsonObject ?: return emptyMap()
        return cameras.mapNotNull { (name, value) ->
            val streams = (((value as? JsonObject)?.get("live") as? JsonObject)?.get("streams") as? JsonObject)
                ?.mapNotNull { (label, v) -> (v as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.let { LiveStream(label, it) } }
                .orEmpty()
            if (streams.isEmpty()) null else name to streams
        }.toMap()
    }

    fun parseStreamNames(text: String): List<String> =
        (json.parseToJsonElement(text) as? JsonObject)?.keys?.toList().orEmpty()

    fun parseSegments(text: String): List<RecordingSegment> {
        val array = json.parseToJsonElement(text) as? JsonArray ?: return emptyList()
        return array.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val start = o.num("start_time")?.toLong() ?: return@mapNotNull null
            val end = o.num("end_time")?.toLong() ?: return@mapNotNull null
            RecordingSegment(start, end, o.num("motion")?.toInt() ?: 0, o.num("objects")?.toInt() ?: 0)
        }.sortedBy { it.start }
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private fun JsonObject.num(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull

    private fun JsonObject?.strings(key: String): List<String> =
        ((this?.get(key)) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p !is JsonNull }?.content }

    private fun JsonArray?.orEmpty(): List<kotlinx.serialization.json.JsonElement> = this ?: emptyList()
}

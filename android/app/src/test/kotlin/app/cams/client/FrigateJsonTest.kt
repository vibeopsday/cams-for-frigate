package app.cams.client

import app.cams.client.data.FrigateJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class FrigateJsonTest {
    @Test fun camerasSkipsDisabled() {
        val json = """{"cameras":{"front":{"enabled":true,"x":1},"back":{"enabled":false},"yard":{}},"other":1}"""
        assertEquals(listOf("front", "yard"), FrigateJson.parseCameras(json))
        assertEquals(emptyList<String>(), FrigateJson.parseCameras("{}"))
    }

    @Test fun reviewsParseAndTolerateMissingFields() {
        val json = """[
          {"id":"1.1-a","camera":"front","start_time":1700000000.5,"end_time":1700000010.2,"severity":"alert",
           "thumb_path":"/x","data":{"detections":["e1","e2"],"objects":["person"],"sub_labels":["bob","person"],"zones":["porch"],"future":1}},
          {"id":"2.2-b","camera":"back","start_time":1700000100,"end_time":null,"severity":"detection"},
          {"camera":"broken"}
        ]"""
        val items = FrigateJson.parseReviews(json)
        assertEquals(2, items.size)
        assertEquals(1700000000L, items[0].start)
        assertEquals(1700000010L, items[0].end)
        assertEquals(listOf("person", "bob"), items[0].labels)
        assertEquals(listOf("porch"), items[0].zones)
        assertEquals("e1", items[0].thumbEventId)
        assertNull(items[1].end)
        assertNull(items[1].thumbEventId)
    }

    @Test fun recordingDaysSortedNewestFirst() {
        val json = """[
          {"day":"2024-05-01","events":1,"hours":[{"hour":"09","events":0,"motion":3,"objects":0,"duration":3000},{"hour":"13","events":2,"duration":3600}]},
          {"day":"2024-05-02","hours":[]},
          {"day":"bad","hours":[]}
        ]"""
        val days = FrigateJson.parseRecordingDays(json)
        assertEquals(listOf(LocalDate.of(2024, 5, 2), LocalDate.of(2024, 5, 1)), days.map { it.day })
        assertEquals(listOf(13, 9), days[1].hours.map { it.hour })
        assertEquals(2, days[1].hours[0].events)
        assertEquals(3000, days[1].hours[1].durationSec)
    }
}

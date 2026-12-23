package app.cams.client

import app.cams.client.data.H264Sps
import app.cams.client.data.Mp4InitFixer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.ByteArrayOutputStream

class Mp4InitFixerTest {
    // SPS/PPS taken from a real camera stream (Main profile, level 4.2, 1920x1080).
    private val sps = hex("674d002a963540f0044fcb37010101400002ee000057e401")
    private val pps = hex("68ee3c80")

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    private fun int(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())
    private fun short(v: Int) = byteArrayOf((v ushr 8).toByte(), v.toByte())
    private fun box(type: String, vararg parts: ByteArray): ByteArray {
        val payload = ByteArrayOutputStream().also { o -> parts.forEach { o.write(it) } }.toByteArray()
        return int(payload.size + 8) + type.toByteArray() + payload
    }

    /** An init segment that describes the video wrongly, like the one go2rtc sent for one camera: Baseline 128x96. */
    private fun bogusInit(): ByteArray {
        val tkhd = box("tkhd", ByteArray(76) + int(128 shl 16) + int(96 shl 16))
        val avcC = box("avcC", hex("014200290" + "0ffe1" + "0004" + "6742002900" + "01" + "0001" + "68").let { it })
        val avc1Fields = ByteArray(24) + short(128) + short(96) + ByteArray(78 - 28)
        val avc1 = box("avc1", avc1Fields, avcC)
        val stsd = box("stsd", ByteArray(4), int(1), avc1)
        val moov = box("moov", box("trak", tkhd, box("mdia", box("minf", box("stbl", stsd)))))
        return box("ftyp", "isom".toByteArray(), int(0)) + moov
    }

    private fun fragment(): ByteArray {
        val nals = int(sps.size) + sps + int(pps.size) + pps + int(5) + hex("6588840000")
        return box("moof", ByteArray(8)) + box("mdat", nals)
    }

    private fun find(data: ByteArray, type: String): Int {
        val tag = type.toByteArray()
        return (0..data.size - 4).first { i -> tag.indices.all { data[i + it] == tag[it] } }
    }

    private fun readInt(b: ByteArray, i: Int) = ((b[i].toInt() and 0xFF) shl 24) or ((b[i + 1].toInt() and 0xFF) shl 16) or ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)

    @Test fun spsSizeIs1080p() = assertEquals(1920 to 1080, H264Sps.size(sps))

    @Test fun initSegmentIsCorrected() {
        val fixed = Mp4InitFixer.fix(bogusInit(), fragment())
        // Box sizes stay consistent: walking the top-level boxes ends exactly at the end of the data.
        var pos = 0
        while (pos < fixed.size) pos += readInt(fixed, pos)
        assertEquals(fixed.size, pos)
        val tkhd = find(fixed, "tkhd")
        val tkhdEnd = tkhd - 4 + readInt(fixed, tkhd - 4)
        assertEquals(1920 shl 16, readInt(fixed, tkhdEnd - 8))
        assertEquals(1080 shl 16, readInt(fixed, tkhdEnd - 4))
        val avc1 = find(fixed, "avc1") + 4
        assertEquals(1920, ((fixed[avc1 + 24].toInt() and 0xFF) shl 8) or (fixed[avc1 + 25].toInt() and 0xFF))
        assertEquals(1080, ((fixed[avc1 + 26].toInt() and 0xFF) shl 8) or (fixed[avc1 + 27].toInt() and 0xFF))
        val avcC = find(fixed, "avcC") + 4
        assertEquals(0x4d, fixed[avcC + 1].toInt())
        assertArrayEquals(sps, fixed.copyOfRange(avcC + 8, avcC + 8 + sps.size))
    }

    @Test fun unexpectedDataIsLeftUnchanged() {
        val init = bogusInit()
        assertSame(init, Mp4InitFixer.fix(init, ByteArray(10)))          // no mdat/SPS found
        val noAvc = box("ftyp", "isom".toByteArray(), int(0))
        assertSame(noAvc, Mp4InitFixer.fix(noAvc, fragment()))           // not H.264
    }

    // Boxes nested very deep (from a hostile or broken server) must not overflow the stack and
    // crash the app; the init segment is left as it was.
    @Test fun deeplyNestedBoxesAreLeftUnchanged() {
        val depth = 200_000
        val init = ByteArray(depth * 8 + 8)
        for (i in 0 until depth) {
            val at = i * 8
            int(init.size - at).copyInto(init, at)
            "moov".toByteArray(Charsets.ISO_8859_1).copyInto(init, at + 4)
        }
        int(8).copyInto(init, depth * 8)
        "avcC".toByteArray(Charsets.ISO_8859_1).copyInto(init, depth * 8 + 4)
        assertArrayEquals(init, Mp4InitFixer.fix(init, fragment()))
    }
}

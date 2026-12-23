package app.cams.client.data

import java.io.ByteArrayOutputStream

/**
 * go2rtc builds the fragmented-MP4 init segment from what the camera announces. Some cameras announce placeholder
 * H.264 parameters (e.g. Baseline 128x96) while the real stream is different; browsers cope, but Android's decoder is
 * configured from the init segment and fails or renders badly. The first fragment carries the real SPS/PPS, so the
 * init segment is rewritten with them (avcC, track and sample-entry sizes). Anything unexpected leaves it unchanged.
 */
object Mp4InitFixer {
    fun fix(init: ByteArray, firstFragment: ByteArray): ByteArray {
        return try {
            val (sps, pps) = findParameterSets(firstFragment) ?: return init
            val (width, height) = H264Sps.size(sps) ?: return init
            if (!containsAvcC(init)) return init
            val fixed = rewrite(init, 0, init.size, Fix(sps, pps, width, height), depth = 0)
            if (fixed.contentEquals(init)) init else fixed
        } catch (_: RuntimeException) {
            init
        }
    }

    private class Fix(val sps: ByteArray, val pps: ByteArray, val width: Int, val height: Int)

    private fun containsAvcC(data: ByteArray): Boolean {
        val tag = "avcC".toByteArray(Charsets.ISO_8859_1)
        return (0..data.size - 4).any { i -> tag.indices.all { data[i + it] == tag[it] } }
    }

    /** SPS and PPS NAL units (without length prefix) from the AVCC-formatted samples of the first fragment. */
    private fun findParameterSets(fragment: ByteArray): Pair<ByteArray, ByteArray>? {
        var pos = 0
        while (pos + 8 <= fragment.size) {
            val size = readInt(fragment, pos)
            val type = String(fragment, pos + 4, 4, Charsets.ISO_8859_1)
            if (size < 8 || pos + size > fragment.size) return null
            if (type == "mdat") return scanNals(fragment, pos + 8, pos + size)
            pos += size
        }
        return null
    }

    private fun scanNals(data: ByteArray, from: Int, to: Int): Pair<ByteArray, ByteArray>? {
        var sps: ByteArray? = null
        var pps: ByteArray? = null
        var pos = from
        while (pos + 4 < to) {
            val length = readInt(data, pos)
            if (length <= 0 || pos + 4 + length > to) return null
            val nal = data.copyOfRange(pos + 4, pos + 4 + length)
            when (nal[0].toInt() and 0x1F) {
                7 -> if (sps == null) sps = nal
                8 -> if (pps == null) pps = nal
                1, 5 -> return if (sps != null && pps != null) sps to pps else null
            }
            pos += 4 + length
        }
        return if (sps != null && pps != null) sps to pps else null
    }

    /** [depth] is how many boxes deep this is; a real init segment is about 7, so more means bad data (no deep recursion). */
    private fun rewrite(data: ByteArray, from: Int, to: Int, fix: Fix, depth: Int): ByteArray {
        require(depth <= MAX_DEPTH)
        val out = ByteArrayOutputStream()
        var pos = from
        while (pos + 8 <= to) {
            val size = readInt(data, pos)
            val type = String(data, pos + 4, 4, Charsets.ISO_8859_1)
            require(size >= 8 && pos + size <= to)
            val start = pos + 8
            val end = pos + size
            val payload: ByteArray = when (type) {
                "moov", "trak", "mdia", "minf", "stbl" -> rewrite(data, start, end, fix, depth + 1)
                "stsd" -> data.copyOfRange(start, start + 8) + rewrite(data, start + 8, end, fix, depth + 1)
                "avc1" -> {
                    val head = data.copyOfRange(start, start + AVC1_FIELDS)
                    writeShort(head, 24, fix.width)
                    writeShort(head, 26, fix.height)
                    head + rewrite(data, start + AVC1_FIELDS, end, fix, depth + 1)
                }
                "avcC" -> avcC(fix.sps, fix.pps)
                "tkhd" -> data.copyOfRange(start, end).also { tkhd ->
                    // Width and height are the last two 16.16 values; audio tracks have 0 and are left alone.
                    if (readInt(tkhd, tkhd.size - 8) != 0) {
                        writeInt(tkhd, tkhd.size - 8, fix.width shl 16)
                        writeInt(tkhd, tkhd.size - 4, fix.height shl 16)
                    }
                }
                else -> data.copyOfRange(start, end)
            }
            writeBox(out, type, payload)
            pos = end
        }
        return out.toByteArray()
    }

    private fun avcC(sps: ByteArray, pps: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(1)
        out.write(sps[1].toInt()); out.write(sps[2].toInt()); out.write(sps[3].toInt())
        out.write(0xFF)                       // 4-byte NAL lengths
        out.write(0xE1)                       // one SPS
        out.write(sps.size shr 8); out.write(sps.size and 0xFF); out.write(sps)
        out.write(1)                          // one PPS
        out.write(pps.size shr 8); out.write(pps.size and 0xFF); out.write(pps)
        if ((sps[1].toInt() and 0xFF) in HIGH_PROFILES) {
            out.write(0xFC or 1)              // chroma 4:2:0
            out.write(0xF8); out.write(0xF8)  // 8-bit luma and chroma
            out.write(0)                      // no SPS extensions
        }
        return out.toByteArray()
    }

    private fun writeBox(out: ByteArrayOutputStream, type: String, payload: ByteArray) {
        val header = ByteArray(8)
        writeInt(header, 0, payload.size + 8)
        out.write(header, 0, 4)
        out.write(type.toByteArray(Charsets.ISO_8859_1))
        out.write(payload)
    }

    private fun readInt(b: ByteArray, i: Int) =
        ((b[i].toInt() and 0xFF) shl 24) or ((b[i + 1].toInt() and 0xFF) shl 16) or ((b[i + 2].toInt() and 0xFF) shl 8) or (b[i + 3].toInt() and 0xFF)

    private fun writeInt(b: ByteArray, i: Int, v: Int) {
        b[i] = (v ushr 24).toByte(); b[i + 1] = (v ushr 16).toByte(); b[i + 2] = (v ushr 8).toByte(); b[i + 3] = v.toByte()
    }

    private fun writeShort(b: ByteArray, i: Int, v: Int) {
        b[i] = (v ushr 8).toByte(); b[i + 1] = v.toByte()
    }

    private const val AVC1_FIELDS = 78
    private const val MAX_DEPTH = 16
    private val HIGH_PROFILES = setOf(100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 139, 134, 135)
}

/** Reads the picture size from an H.264 sequence parameter set (NAL unit including its header byte). */
object H264Sps {
    fun size(nal: ByteArray): Pair<Int, Int>? = try {
        parse(unescape(nal))
    } catch (_: RuntimeException) {
        null
    }

    private fun unescape(nal: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var zeros = 0
        for (i in 1 until nal.size) {
            val b = nal[i].toInt() and 0xFF
            if (zeros >= 2 && b == 3) { zeros = 0; continue }
            zeros = if (b == 0) zeros + 1 else 0
            out.write(b)
        }
        return out.toByteArray()
    }

    private class Bits(val data: ByteArray) {
        var pos = 0
        fun bit(): Int {
            require(pos / 8 < data.size)
            val value = (data[pos / 8].toInt() shr (7 - pos % 8)) and 1
            pos++
            return value
        }
        fun bits(n: Int): Int { var v = 0; repeat(n) { v = (v shl 1) or bit() }; return v }
        fun ue(): Int {
            var zeros = 0
            while (bit() == 0) { zeros++; require(zeros < 32) }
            return (1 shl zeros) - 1 + bits(zeros)
        }
        fun se(): Int { val k = ue(); return if (k % 2 == 1) (k + 1) / 2 else -(k / 2) }
    }

    private fun parse(rbsp: ByteArray): Pair<Int, Int> {
        val r = Bits(rbsp)
        val profile = r.bits(8)
        r.bits(8); r.bits(8)
        r.ue()
        var chroma = 1
        if (profile in setOf(100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 139, 134, 135)) {
            chroma = r.ue()
            if (chroma == 3) r.bit()
            r.ue(); r.ue(); r.bit()
            if (r.bit() == 1) {
                repeat(if (chroma != 3) 8 else 12) { i ->
                    if (r.bit() == 1) {
                        var last = 8; var next = 8
                        repeat(if (i < 6) 16 else 64) {
                            if (next != 0) { next = (last + r.se() + 256) % 256 }
                            last = if (next == 0) last else next
                        }
                    }
                }
            }
        }
        r.ue()
        when (r.ue()) {
            0 -> r.ue()
            1 -> { r.bit(); r.se(); r.se(); repeat(r.ue()) { r.se() } }
        }
        r.ue(); r.bit()
        val widthMbs = r.ue() + 1
        val heightMapUnits = r.ue() + 1
        val frameMbsOnly = r.bit()
        if (frameMbsOnly == 0) r.bit()
        r.bit()
        var left = 0; var right = 0; var top = 0; var bottom = 0
        if (r.bit() == 1) { left = r.ue(); right = r.ue(); top = r.ue(); bottom = r.ue() }
        val cropX = if (chroma == 0 || chroma == 3) 1 else 2
        val cropY = (if (chroma == 1) 2 else 1) * (2 - frameMbsOnly)
        return (widthMbs * 16 - cropX * (left + right)) to ((2 - frameMbsOnly) * heightMapUnits * 16 - cropY * (top + bottom))
    }
}

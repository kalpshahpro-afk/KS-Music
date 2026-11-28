package com.example.audio

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import kotlin.math.pow

enum class ReplayGainMode {
    OFF,
    TRACK,
    ALBUM
}

data class ReplayGainTags(
    val trackGainDb: Float? = null,
    val albumGainDb: Float? = null
) {
    fun resolveGainDb(mode: ReplayGainMode): Float = when (mode) {
        ReplayGainMode.OFF -> 0f
        ReplayGainMode.TRACK -> trackGainDb ?: albumGainDb ?: 0f
        ReplayGainMode.ALBUM -> albumGainDb ?: trackGainDb ?: 0f
    }
}

/**
 * Pure-Kotlin ReplayGain tag reader and dB-to-linear gain converter.
 * Supports:
 * - ID3v2.3 / ID3v2.4 TXXX frames (REPLAYGAIN_TRACK_GAIN, REPLAYGAIN_ALBUM_GAIN)
 * - FLAC Vorbis Comments (REPLAYGAIN_TRACK_GAIN=..., REPLAYGAIN_ALBUM_GAIN=...)
 * - MP4 / M4A freeform '----' atoms (replaygain_track_gain, replaygain_album_gain)
 */
object ReplayGainEngine {

    private const val MAX_SCAN_BYTES = 512 * 1024
    private val GAIN_VALUE_REGEX = Regex("""([+-]?\d+(?:\.\d+)?)""")

    fun dbToLinear(gainDb: Float): Double {
        if (!gainDb.isFinite()) return 1.0
        val clamped = gainDb.coerceIn(-24f, 24f).toDouble()
        return 10.0.pow(clamped / 20.0)
    }

    fun parseGainDbValue(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val match = GAIN_VALUE_REGEX.find(raw.trim()) ?: return null
        val value = match.groupValues[1].toFloatOrNull() ?: return null
        return value.takeIf { it.isFinite() }?.coerceIn(-24f, 24f)
    }

    fun extractFromUri(context: Context, uriString: String): ReplayGainTags {
        return try {
            openStream(context, uriString)?.use { stream ->
                val data = readUpTo(stream, MAX_SCAN_BYTES)
                extractFromBytes(data)
            } ?: ReplayGainTags()
        } catch (_: Exception) {
            ReplayGainTags()
        }
    }

    fun extractFromBytes(data: ByteArray): ReplayGainTags {
        if (data.size < 12) return ReplayGainTags()

        // 1. ID3v2 header ("ID3")
        if (data[0] == 'I'.code.toByte() &&
            data[1] == 'D'.code.toByte() &&
            data[2] == '3'.code.toByte()
        ) {
            return parseId3v2Txxx(data)
        }

        // 2. FLAC ("fLaC")
        if (data[0] == 'f'.code.toByte() &&
            data[1] == 'L'.code.toByte() &&
            data[2] == 'a'.code.toByte() &&
            data[3] == 'C'.code.toByte()
        ) {
            return parseFlacVorbis(data)
        }

        // 3. MP4 / M4A ("ftyp" at offset 4)
        if (data[4] == 'f'.code.toByte() &&
            data[5] == 't'.code.toByte() &&
            data[6] == 'y'.code.toByte() &&
            data[7] == 'p'.code.toByte()
        ) {
            return parseMp4Freeform(data)
        }

        return ReplayGainTags()
    }

    private fun parseId3v2Txxx(data: ByteArray): ReplayGainTags {
        if (data.size < 10) return ReplayGainTags()
        val majorVersion = data[3].toInt() and 0xFF
        if (majorVersion != 3 && majorVersion != 4) return ReplayGainTags()
        val flags = data[5].toInt() and 0xFF
        val tagSize = readSynchsafeInt(data, 6)
        var pos = 10

        if ((flags and 0x40) != 0 && pos + 4 <= data.size) {
            val extSize = if (majorVersion == 4) readSynchsafeInt(data, pos) else readBigEndianInt(data, pos)
            pos += extSize + if (majorVersion == 3) 4 else 0
        }

        val end = minOf(data.size, 10 + tagSize)
        var trackGain: Float? = null
        var albumGain: Float? = null

        while (pos + 10 <= end) {
            if (data[pos] == 0.toByte()) break
            val frameId = String(data, pos, 4, StandardCharsets.ISO_8859_1)
            val frameSize = if (majorVersion == 4) {
                readSynchsafeInt(data, pos + 4)
            } else {
                readBigEndianInt(data, pos + 4)
            }
            pos += 10
            if (frameSize <= 0 || pos + frameSize > end) break

            if (frameId == "TXXX" && frameSize > 2) {
                val encoding = data[pos].toInt() and 0xFF
                val isUtf16 = encoding == 1 || encoding == 2
                val frameEnd = pos + frameSize
                val termEnd = findNullTerminatorEnd(data, pos + 1, frameEnd, isUtf16)
                val nullWidth = if (isUtf16) 2 else 1
                val descLen = (termEnd - nullWidth - (pos + 1)).coerceAtLeast(0)
                val desc = decodeId3String(data, pos + 1, descLen, encoding).trim().uppercase()
                val valueLen = (frameEnd - termEnd).coerceAtLeast(0)
                val value = decodeId3String(data, termEnd, valueLen, encoding).trim()

                when (desc) {
                    "REPLAYGAIN_TRACK_GAIN" -> trackGain = parseGainDbValue(value)
                    "REPLAYGAIN_ALBUM_GAIN" -> albumGain = parseGainDbValue(value)
                }
            }
            pos += frameSize
        }

        return ReplayGainTags(trackGainDb = trackGain, albumGainDb = albumGain)
    }

    private fun parseFlacVorbis(data: ByteArray): ReplayGainTags {
        var pos = 4
        var trackGain: Float? = null
        var albumGain: Float? = null

        while (pos + 4 <= data.size) {
            val header = data[pos].toInt() and 0xFF
            val isLast = (header and 0x80) != 0
            val blockType = header and 0x7F
            val blockLen = ((data[pos + 1].toInt() and 0xFF) shl 16) or
                ((data[pos + 2].toInt() and 0xFF) shl 8) or
                (data[pos + 3].toInt() and 0xFF)
            pos += 4
            if (pos + blockLen > data.size) break

            if (blockType == 4) { // VORBIS_COMMENT
                val end = pos + blockLen
                var cursor = pos
                if (cursor + 4 <= end) {
                    val vendorLen = readLittleEndianInt(data, cursor)
                    cursor += 4 + vendorLen
                }
                if (cursor + 4 <= end) {
                    val count = readLittleEndianInt(data, cursor).coerceIn(0, 512)
                    cursor += 4
                    for (i in 0 until count) {
                        if (cursor + 4 > end) break
                        val len = readLittleEndianInt(data, cursor)
                        cursor += 4
                        if (len <= 0 || cursor + len > end) break
                        val comment = String(data, cursor, len, StandardCharsets.UTF_8)
                        cursor += len
                        val eq = comment.indexOf('=')
                        if (eq > 0) {
                            val key = comment.substring(0, eq).trim().uppercase()
                            val value = comment.substring(eq + 1).trim()
                            when (key) {
                                "REPLAYGAIN_TRACK_GAIN" -> trackGain = parseGainDbValue(value)
                                "REPLAYGAIN_ALBUM_GAIN" -> albumGain = parseGainDbValue(value)
                            }
                        }
                    }
                }
            }

            pos += blockLen
            if (isLast) break
        }

        return ReplayGainTags(trackGainDb = trackGain, albumGainDb = albumGain)
    }

    private fun parseMp4Freeform(data: ByteArray): ReplayGainTags {
        var trackGain: Float? = null
        var albumGain: Float? = null

        // Scan for freeform '----' atoms containing 'name' and 'data' children
        var i = 4
        while (i + 8 < data.size) {
            if (data[i] == '-'.code.toByte() &&
                data[i + 1] == '-'.code.toByte() &&
                data[i + 2] == '-'.code.toByte() &&
                data[i + 3] == '-'.code.toByte() &&
                i >= 4
            ) {
                val atomSize = readBigEndianInt(data, i - 4)
                val atomEnd = (i - 4 + atomSize).coerceAtMost(data.size)
                if (atomSize >= 24 && atomEnd > i + 4) {
                    var cursor = i + 4
                    var nameStr: String? = null
                    var dataStr: String? = null
                    while (cursor + 8 <= atomEnd) {
                        val childSize = readBigEndianInt(data, cursor)
                        if (childSize < 8 || cursor + childSize > atomEnd) break
                        val childType = String(data, cursor + 4, 4, StandardCharsets.ISO_8859_1)
                        when (childType) {
                            "name" -> {
                                if (childSize > 12) {
                                    nameStr = String(data, cursor + 12, childSize - 12, StandardCharsets.UTF_8).trim().uppercase()
                                }
                            }
                            "data" -> {
                                if (childSize > 16) {
                                    dataStr = String(data, cursor + 16, childSize - 16, StandardCharsets.UTF_8).trim()
                                }
                            }
                        }
                        cursor += childSize
                    }
                    when (nameStr) {
                        "REPLAYGAIN_TRACK_GAIN" -> trackGain = parseGainDbValue(dataStr)
                        "REPLAYGAIN_ALBUM_GAIN" -> albumGain = parseGainDbValue(dataStr)
                    }
                }
            }
            i++
        }

        return ReplayGainTags(trackGainDb = trackGain, albumGainDb = albumGain)
    }

    private fun openStream(context: Context, uriString: String): InputStream? {
        val uri = Uri.parse(uriString)
        return when (uri.scheme) {
            "file" -> uri.path?.let { File(it) }?.takeIf { it.exists() }?.let { FileInputStream(it) }
            else -> context.contentResolver.openInputStream(uri)
        }
    }

    private fun readUpTo(stream: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream(minOf(maxBytes, 65536))
        val buf = ByteArray(8192)
        var remaining = maxBytes
        while (remaining > 0) {
            val read = stream.read(buf, 0, minOf(buf.size, remaining))
            if (read <= 0) break
            out.write(buf, 0, read)
            remaining -= read
        }
        return out.toByteArray()
    }

    private fun findNullTerminatorEnd(data: ByteArray, start: Int, end: Int, isUtf16: Boolean): Int {
        var i = start
        if (isUtf16) {
            while (i + 1 < end) {
                if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) return i + 2
                i += 2
            }
        } else {
            while (i < end) {
                if (data[i] == 0.toByte()) return i + 1
                i++
            }
        }
        return end
    }

    private fun decodeId3String(data: ByteArray, offset: Int, length: Int, encoding: Int): String {
        if (length <= 0) return ""
        val charset: Charset = when (encoding) {
            0 -> StandardCharsets.ISO_8859_1
            1 -> StandardCharsets.UTF_16
            2 -> StandardCharsets.UTF_16BE
            else -> StandardCharsets.UTF_8
        }
        return String(data, offset, length, charset).trimEnd('\u0000')
    }

    private fun readSynchsafeInt(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0x7F) shl 21) or
            ((data[offset + 1].toInt() and 0x7F) shl 14) or
            ((data[offset + 2].toInt() and 0x7F) shl 7) or
            (data[offset + 3].toInt() and 0x7F)
    }

    private fun readBigEndianInt(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)
    }

    private fun readLittleEndianInt(data: ByteArray, offset: Int): Int {
        return (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)
    }
}

package com.example.lyrics

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

data class ExtractedEmbeddedLyrics(
    val synced: Boolean,
    val text: String,
    val tagType: String
)

/**
 * Pure-Kotlin safe embedded lyrics extractor supporting:
 * - ID3v2.3 / ID3v2.4 SYLT (Synchronized Lyrics, preferred) and USLT (Unsynchronized Lyrics)
 * - FLAC Vorbis Comment LYRICS / UNSYNCEDLYRICS tags
 * - MP4 / M4A ©lyr atom (within scanned header/moov window)
 *
 * Caps stream reads so large lossless files never cause OOM or UI stalls.
 */
object EmbeddedLyricsReader {

    private const val MAX_SCAN_BYTES = 512 * 1024 // 512 KB header/tag scan budget

    fun extract(context: Context, uriString: String): ExtractedEmbeddedLyrics? {
        return try {
            openStream(context, uriString)?.use { stream ->
                val data = readUpTo(stream, MAX_SCAN_BYTES)
                if (data.size < 12) return null

                // 1. Check ID3v2 header ("ID3")
                if (data[0] == 'I'.code.toByte() &&
                    data[1] == 'D'.code.toByte() &&
                    data[2] == '3'.code.toByte()
                ) {
                    parseId3v2(data)?.let { return it }
                }

                // 2. Check FLAC ("fLaC")
                if (data[0] == 'f'.code.toByte() &&
                    data[1] == 'L'.code.toByte() &&
                    data[2] == 'a'.code.toByte() &&
                    data[3] == 'C'.code.toByte()
                ) {
                    parseFlacVorbisLyrics(data)?.let { return it }
                }

                // 3. Check MP4/M4A ("ftyp" at offset 4) for ©lyr atom
                if (data.size > 12 &&
                    data[4] == 'f'.code.toByte() &&
                    data[5] == 't'.code.toByte() &&
                    data[6] == 'y'.code.toByte() &&
                    data[7] == 'p'.code.toByte()
                ) {
                    parseMp4Lyrics(data)?.let { return it }
                }

                null
            }
        } catch (_: Exception) {
            null
        }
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

    private fun parseId3v2(data: ByteArray): ExtractedEmbeddedLyrics? {
        if (data.size < 10) return null
        val majorVersion = data[3].toInt() and 0xFF
        if (majorVersion != 3 && majorVersion != 4) return null
        val flags = data[5].toInt() and 0xFF
        val tagSize = readSynchsafeInt(data, 6)
        var pos = 10

        // Skip extended header if present
        if ((flags and 0x40) != 0 && pos + 4 <= data.size) {
            val extSize = if (majorVersion == 4) readSynchsafeInt(data, pos) else readBigEndianInt(data, pos)
            pos += extSize + if (majorVersion == 3) 4 else 0
        }

        val end = minOf(data.size, 10 + tagSize)
        var usltFallback: ExtractedEmbeddedLyrics? = null

        while (pos + 10 <= end) {
            if (data[pos] == 0.toByte()) break // padding reached
            val frameId = String(data, pos, 4, StandardCharsets.ISO_8859_1)
            val frameSize = if (majorVersion == 4) {
                readSynchsafeInt(data, pos + 4)
            } else {
                readBigEndianInt(data, pos + 4)
            }
            pos += 10
            if (frameSize <= 0 || pos + frameSize > end) break

            when (frameId) {
                "SYLT" -> {
                    parseSyltFrame(data, pos, frameSize)?.let { return it }
                }
                "USLT" -> {
                    if (usltFallback == null) {
                        usltFallback = parseUsltFrame(data, pos, frameSize)
                    }
                }
            }
            pos += frameSize
        }

        return usltFallback
    }

    /**
     * ID3v2 USLT:
     * [0] encoding (0=ISO-8859-1, 1=UTF-16 w/ BOM, 2=UTF-16BE, 3=UTF-8)
     * [1..3] language (3 bytes)
     * [4..?] content descriptor (null-terminated)
     * [?..end] lyrics text
     */
    private fun parseUsltFrame(data: ByteArray, offset: Int, length: Int): ExtractedEmbeddedLyrics? {
        if (length <= 5) return null
        val encoding = data[offset].toInt() and 0xFF
        val isUtf16 = encoding == 1 || encoding == 2
        val bodyStart = offset + 4
        val frameEnd = offset + length

        val textStart = findNullTerminatorEnd(data, bodyStart, frameEnd, isUtf16)
        if (textStart >= frameEnd) return null
        val raw = decodeId3String(data, textStart, frameEnd - textStart, encoding).trim()
        if (raw.isEmpty()) return null

        val parsed = LrcParser.parse(raw)
        return ExtractedEmbeddedLyrics(
            synced = parsed.isSynced,
            text = raw,
            tagType = "Embedded USLT"
        )
    }

    /**
     * ID3v2 SYLT:
     * [0] encoding
     * [1..3] language
     * [4] timestamp format (1 = MPEG frames, 2 = milliseconds)
     * [5] content type
     * [6..?] descriptor (null-terminated)
     * repeating: text (null-terminated) + 4-byte big-endian timestamp
     */
    private fun parseSyltFrame(data: ByteArray, offset: Int, length: Int): ExtractedEmbeddedLyrics? {
        if (length <= 8) return null
        val encoding = data[offset].toInt() and 0xFF
        val isUtf16 = encoding == 1 || encoding == 2
        val tsFormat = data[offset + 4].toInt() and 0xFF
        if (tsFormat != 2) return null // Only millisecond timestamps can be accurately synced

        val frameEnd = offset + length
        var cursor = findNullTerminatorEnd(data, offset + 6, frameEnd, isUtf16)
        val lrcBuilder = StringBuilder()
        var lineCount = 0

        while (cursor < frameEnd) {
            val termEnd = findNullTerminatorEnd(data, cursor, frameEnd, isUtf16)
            val nullWidth = if (isUtf16) 2 else 1
            val textLen = (termEnd - nullWidth - cursor).coerceAtLeast(0)
            if (termEnd + 4 > frameEnd) break

            val lineText = decodeId3String(data, cursor, textLen, encoding)
                .replace("\r", "")
                .replace("\n", " ")
                .trim()
            val timestampMs = readBigEndianInt(data, termEnd).toLong() and 0xFFFFFFFFL
            if (lineText.isNotEmpty()) {
                lrcBuilder.append(LrcParser.formatTimestamp(timestampMs))
                lrcBuilder.append(lineText)
                lrcBuilder.append('\n')
                lineCount++
            }
            cursor = termEnd + 4
        }

        if (lineCount == 0) return null
        return ExtractedEmbeddedLyrics(
            synced = true,
            text = lrcBuilder.toString().trim(),
            tagType = "Embedded SYLT"
        )
    }

    private fun parseFlacVorbisLyrics(data: ByteArray): ExtractedEmbeddedLyrics? {
        var pos = 4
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
                parseVorbisCommentBlock(data, pos, blockLen)?.let { return it }
            }
            pos += blockLen
            if (isLast) break
        }
        return null
    }

    private fun parseVorbisCommentBlock(data: ByteArray, offset: Int, length: Int): ExtractedEmbeddedLyrics? {
        val end = offset + length
        var pos = offset
        if (pos + 4 > end) return null
        val vendorLen = readLittleEndianInt(data, pos)
        pos += 4 + vendorLen
        if (pos + 4 > end) return null
        val commentCount = readLittleEndianInt(data, pos).coerceIn(0, 512)
        pos += 4

        for (i in 0 until commentCount) {
            if (pos + 4 > end) break
            val commentLen = readLittleEndianInt(data, pos)
            pos += 4
            if (commentLen <= 0 || pos + commentLen > end) break
            val comment = String(data, pos, commentLen, StandardCharsets.UTF_8)
            pos += commentLen

            val eqIdx = comment.indexOf('=')
            if (eqIdx > 0) {
                val key = comment.substring(0, eqIdx).uppercase()
                if (key == "LYRICS" || key == "UNSYNCEDLYRICS" || key == "SYNCEDLYRICS") {
                    val value = comment.substring(eqIdx + 1).trim()
                    if (value.isNotEmpty()) {
                        val parsed = LrcParser.parse(value)
                        return ExtractedEmbeddedLyrics(
                            synced = parsed.isSynced,
                            text = value,
                            tagType = "Embedded Vorbis"
                        )
                    }
                }
            }
        }
        return null
    }

    private fun parseMp4Lyrics(data: ByteArray): ExtractedEmbeddedLyrics? {
        // Scan for ©lyr atom marker (0xA9, 'l', 'y', 'r') followed by 'data' atom
        val target0 = 0xA9.toByte()
        for (i in 4 until data.size - 24) {
            if (data[i] == target0 &&
                data[i + 1] == 'l'.code.toByte() &&
                data[i + 2] == 'y'.code.toByte() &&
                data[i + 3] == 'r'.code.toByte()
            ) {
                val dataAtomStart = i + 4
                if (dataAtomStart + 16 <= data.size &&
                    data[dataAtomStart + 4] == 'd'.code.toByte() &&
                    data[dataAtomStart + 5] == 'a'.code.toByte() &&
                    data[dataAtomStart + 6] == 't'.code.toByte() &&
                    data[dataAtomStart + 7] == 'a'.code.toByte()
                ) {
                    val dataAtomSize = readBigEndianInt(data, dataAtomStart)
                    val textOffset = dataAtomStart + 16
                    val textLen = (dataAtomSize - 16).coerceAtMost(data.size - textOffset)
                    if (textLen > 0) {
                        val value = String(data, textOffset, textLen, StandardCharsets.UTF_8).trim()
                        if (value.isNotEmpty()) {
                            val parsed = LrcParser.parse(value)
                            return ExtractedEmbeddedLyrics(
                                synced = parsed.isSynced,
                                text = value,
                                tagType = "Embedded MP4"
                            )
                        }
                    }
                }
            }
        }
        return null
    }

    private fun findNullTerminatorEnd(data: ByteArray, start: Int, end: Int, isUtf16: Boolean): Int {
        var i = start
        if (isUtf16) {
            while (i + 1 < end) {
                if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) {
                    return i + 2
                }
                i += 2
            }
        } else {
            while (i < end) {
                if (data[i] == 0.toByte()) {
                    return i + 1
                }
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

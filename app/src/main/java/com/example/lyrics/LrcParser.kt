package com.example.lyrics

import androidx.compose.runtime.Immutable

@Immutable
data class LyricLine(
    val timestampMs: Long,
    val text: String
)

@Immutable
data class ParsedLyrics(
    val isSynced: Boolean,
    val syncedLines: List<LyricLine>,
    val plainLines: List<String>,
    val headerOffsetMs: Long = 0L
)

/**
 * Parses standard and enhanced LRC lyrics supporting:
 * - [mm:ss.xx] (centiseconds)
 * - [mm:ss.xxx] (milliseconds)
 * - [mm:ss] (whole seconds)
 * - Multiple timestamps per line (e.g. [00:12.00][00:45.50]Chorus line)
 * - [offset:+/-ms] header tag
 * Falls back cleanly to plain unsynced text lines when no timestamps are present.
 */
object LrcParser {

    private val TIMESTAMP_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val OFFSET_TAG_REGEX = Regex("""^\[\s*offset\s*:\s*([+-]?\d+)\s*]$""", RegexOption.IGNORE_CASE)
    private val METADATA_TAG_REGEX = Regex("""^\[[a-zA-Z]{2,}:.*]$""")

    fun parse(rawText: String): ParsedLyrics {
        val normalized = rawText.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (normalized.isEmpty()) {
            return ParsedLyrics(isSynced = false, syncedLines = emptyList(), plainLines = emptyList())
        }

        val timedLines = mutableListOf<LyricLine>()
        val rawPlainLines = mutableListOf<String>()
        var headerOffsetMs = 0L

        for (rawLine in normalized.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            val offsetMatch = OFFSET_TAG_REGEX.matchEntire(line)
            if (offsetMatch != null) {
                headerOffsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                continue
            }

            val matches = TIMESTAMP_REGEX.findAll(line).toList()
            if (matches.isNotEmpty()) {
                val lyricBody = TIMESTAMP_REGEX.replace(line, "").trim()
                for (m in matches) {
                    val mins = m.groupValues[1].toLongOrNull() ?: 0L
                    val secs = m.groupValues[2].toLongOrNull() ?: 0L
                    val fracStr = m.groupValues[3]
                    val fracMs = when (fracStr.length) {
                        0 -> 0L
                        1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                        2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                        else -> fracStr.take(3).toLongOrNull() ?: 0L
                    }
                    val tsMs = (mins * 60_000L + secs * 1_000L + fracMs).coerceAtLeast(0L)
                    if (lyricBody.isNotEmpty()) {
                        timedLines.add(LyricLine(timestampMs = tsMs, text = lyricBody))
                    }
                }
            } else if (!METADATA_TAG_REGEX.matches(line)) {
                rawPlainLines.add(line)
            }
        }

        return if (timedLines.isNotEmpty()) {
            val sorted = timedLines.sortedBy { it.timestampMs }
            ParsedLyrics(
                isSynced = true,
                syncedLines = sorted,
                plainLines = sorted.map { it.text },
                headerOffsetMs = headerOffsetMs
            )
        } else {
            val plain = normalized
                .lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !METADATA_TAG_REGEX.matches(it) }
                .toList()
            ParsedLyrics(
                isSynced = false,
                syncedLines = emptyList(),
                plainLines = plain
            )
        }
    }

    /**
     * Returns the active line index for the given playback position and user offset.
     * Positive [offsetMs] shifts lyrics earlier (lines appear sooner); negative shifts later.
     */
    fun findActiveLineIndex(
        lines: List<LyricLine>,
        positionMs: Long,
        offsetMs: Long
    ): Int {
        if (lines.isEmpty()) return -1
        val effectivePos = positionMs + offsetMs
        var low = 0
        var high = lines.lastIndex
        var result = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timestampMs <= effectivePos) {
                result = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return result
    }

    fun formatTimestamp(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        val minutes = safe / 60_000L
        val seconds = (safe % 60_000L) / 1_000L
        val centis = (safe % 1_000L) / 10L
        return "[%02d:%02d.%02d]".format(minutes, seconds, centis)
    }
}

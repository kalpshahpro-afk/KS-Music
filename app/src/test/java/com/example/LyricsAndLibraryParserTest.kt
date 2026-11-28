package com.example

import com.example.lyrics.LrcParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsAndLibraryParserTest {

    @Test
    fun parseLrc_handlesCentisecondsMillisecondsAndMultiTimestamps() {
        val sample = """
            [ti:Echoes in Silence]
            [offset:200]
            [00:05.50][00:15.250]Chorus line repeated
            [00:01.20]Opening verse
            [00:10.005]Bridge line
        """.trimIndent()

        val parsed = LrcParser.parse(sample)
        assertTrue(parsed.isSynced)
        assertEquals(200L, parsed.headerOffsetMs)
        assertEquals(4, parsed.syncedLines.size)

        // Verify sorted order
        assertEquals(1_200L, parsed.syncedLines[0].timestampMs)
        assertEquals("Opening verse", parsed.syncedLines[0].text)

        assertEquals(5_500L, parsed.syncedLines[1].timestampMs)
        assertEquals("Chorus line repeated", parsed.syncedLines[1].text)

        assertEquals(10_005L, parsed.syncedLines[2].timestampMs)
        assertEquals("Bridge line", parsed.syncedLines[2].text)

        assertEquals(15_250L, parsed.syncedLines[3].timestampMs)
        assertEquals("Chorus line repeated", parsed.syncedLines[3].text)
    }

    @Test
    fun findActiveLineIndex_respectsOffsetMs() {
        val parsed = LrcParser.parse(
            """
            [00:02.00]Line A
            [00:05.00]Line B
            [00:08.00]Line C
            """.trimIndent()
        )
        val lines = parsed.syncedLines

        assertEquals(-1, LrcParser.findActiveLineIndex(lines, 1_500L, 0L))
        assertEquals(0, LrcParser.findActiveLineIndex(lines, 2_500L, 0L))
        assertEquals(1, LrcParser.findActiveLineIndex(lines, 5_000L, 0L))

        // +300ms offset makes 4800ms act like 5100ms -> Line B
        assertEquals(1, LrcParser.findActiveLineIndex(lines, 4_800L, 300L))
        // -500ms offset makes 5200ms act like 4700ms -> Line A
        assertEquals(0, LrcParser.findActiveLineIndex(lines, 5_200L, -500L))
    }

    @Test
    fun parseLrc_fallsBackToPlainLinesWhenUnsynced() {
        val plain = """
            First unsynced line
            Second unsynced line
            
            Third unsynced line
        """.trimIndent()

        val parsed = LrcParser.parse(plain)
        assertFalse(parsed.isSynced)
        assertTrue(parsed.syncedLines.isEmpty())
        assertEquals(listOf("First unsynced line", "Second unsynced line", "Third unsynced line"), parsed.plainLines)
    }
}

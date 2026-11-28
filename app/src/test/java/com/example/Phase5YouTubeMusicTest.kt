package com.example

import com.example.ytmusic.FRIENDLY_YT_EXTRACTION_ERROR
import com.example.ytmusic.ResolvedAudioStream
import com.example.ytmusic.StreamUrlCache
import com.example.ytmusic.YouTubeExtractionException
import com.example.ytmusic.YouTubeMusicExtractorService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.UnknownHostException

class Phase5YouTubeMusicTest {

    @Test
    fun extractVideoId_parsesAllSupportedFormats() {
        assertEquals("dQw4w9WgXcQ", YouTubeMusicExtractorService.extractVideoId("yt://dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YouTubeMusicExtractorService.extractVideoId("yt:dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YouTubeMusicExtractorService.extractVideoId("dQw4w9WgXcQ"))
        assertEquals(
            "dQw4w9WgXcQ",
            YouTubeMusicExtractorService.extractVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RD123")
        )
        assertEquals(
            "dQw4w9WgXcQ",
            YouTubeMusicExtractorService.extractVideoId("https://music.youtube.com/watch?v=dQw4w9WgXcQ")
        )
        assertEquals(
            "dQw4w9WgXcQ",
            YouTubeMusicExtractorService.extractVideoId("https://youtu.be/dQw4w9WgXcQ?t=42")
        )
        assertNull(YouTubeMusicExtractorService.extractVideoId("https://example.com/not-youtube"))
        assertNull(YouTubeMusicExtractorService.extractVideoId(""))
    }

    @Test
    fun ytUriHelpers_identifyRemoteStreamsCleanly() {
        val uri = YouTubeMusicExtractorService.buildYtMediaUri("abcDEF123_-")
        assertEquals("yt://abcDEF123_-", uri)
        assertTrue(YouTubeMusicExtractorService.isYtUri(uri))
        assertTrue(YouTubeMusicExtractorService.isYtUri("yt:abcDEF123_-"))
        assertFalse(YouTubeMusicExtractorService.isYtUri("file:///storage/emulated/0/song.flac"))
        assertFalse(YouTubeMusicExtractorService.isYtUri("content://com.android.providers/audio/1"))
    }

    @Test
    fun streamUrlCache_respectsTtlAndInvalidation() {
        var fakeClock = 1_000_000L
        val cache = StreamUrlCache(ttlMs = 60_000L, nowProvider = { fakeClock })

        val sample = ResolvedAudioStream(
            videoId = "abcDEF123_-",
            streamUrl = "https://rr1---sn.googlevideo.com/videoplayback?expire=99999",
            mimeType = "audio/mp4",
            formatLabel = "M4A",
            fileExtension = "m4a",
            averageBitrateKbps = 128,
            resolvedAtMs = fakeClock
        )
        cache.put(sample)

        // Fresh hit
        assertNotNull(cache.get("abcDEF123_-"))
        assertEquals(sample.streamUrl, cache.get("abcDEF123_-")?.streamUrl)

        // Explicit invalidation (e.g. on 403)
        cache.invalidate("abcDEF123_-")
        assertNull(cache.get("abcDEF123_-"))

        // Re-insert and advance clock past TTL
        cache.put(sample.copy(resolvedAtMs = fakeClock))
        fakeClock += 61_000L
        assertNull(cache.get("abcDEF123_-"))
    }

    @Test
    fun friendlyErrorMapping_handlesNetworkAndExtractionBreaksGracefully() {
        assertEquals(
            FRIENDLY_YT_EXTRACTION_ERROR,
            YouTubeMusicExtractorService.mapFriendlyError(RuntimeException("Parsing failed: nsig changed"))
        )
        assertEquals(
            "Custom message",
            YouTubeMusicExtractorService.mapFriendlyError(YouTubeExtractionException("Custom message"))
        )
        assertTrue(
            YouTubeMusicExtractorService.mapFriendlyError(UnknownHostException("music.youtube.com"))
                .contains("internet", ignoreCase = true)
        )
    }
}

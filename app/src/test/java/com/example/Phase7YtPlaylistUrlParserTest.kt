package com.example

import com.example.ytmusic.YouTubePlaylistUrlParser
import com.example.ytmusic.YtPlaylistUrlParseResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase7YtPlaylistUrlParserTest {

    @Test
    fun `parses standard youtube playlist URL`() {
        val result = YouTubePlaylistUrlParser.parse(
            "https://www.youtube.com/playlist?list=PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI"
        )
        assertTrue(result is YtPlaylistUrlParseResult.Valid)
        val valid = result as YtPlaylistUrlParseResult.Valid
        assertEquals("PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI", valid.playlistId)
        assertEquals("https://www.youtube.com/playlist?list=PLFgquLnL59alCl_2TQvOiD5Vgm1hCaGSI", valid.canonicalUrl)
        assertFalse(valid.isMusicDomain)
    }

    @Test
    fun `parses music youtube playlist URL with extra query params`() {
        val result = YouTubePlaylistUrlParser.parse(
            "https://music.youtube.com/playlist?list=OLAK5uy_k_x9aB2cDeFgHiJkLmNoPqRsTuVwXyZ&si=abc123"
        )
        assertTrue(result is YtPlaylistUrlParseResult.Valid)
        val valid = result as YtPlaylistUrlParseResult.Valid
        assertEquals("OLAK5uy_k_x9aB2cDeFgHiJkLmNoPqRsTuVwXyZ", valid.playlistId)
        assertTrue(valid.isMusicDomain)
    }

    @Test
    fun `parses mobile m youtube playlist URL`() {
        val result = YouTubePlaylistUrlParser.parse(
            "https://m.youtube.com/playlist?list=PL1234567890abcdef"
        )
        assertTrue(result is YtPlaylistUrlParseResult.Valid)
        assertEquals("PL1234567890abcdef", (result as YtPlaylistUrlParseResult.Valid).playlistId)
    }

    @Test
    fun `parses watch URL with list query parameter`() {
        val result = YouTubePlaylistUrlParser.parse(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=PL9tY0BWXOZFt12345678&index=3"
        )
        assertTrue(result is YtPlaylistUrlParseResult.Valid)
        assertEquals("PL9tY0BWXOZFt12345678", (result as YtPlaylistUrlParseResult.Valid).playlistId)
    }

    @Test
    fun `parses music youtube watch URL with list query parameter`() {
        val result = YouTubePlaylistUrlParser.parse(
            "https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDCLAK5uy_kmPRjHDECIcuVwnKsx2Ng7fyNgFKWNJFs"
        )
        assertTrue(result is YtPlaylistUrlParseResult.Valid)
        val valid = result as YtPlaylistUrlParseResult.Valid
        assertEquals("RDCLAK5uy_kmPRjHDECIcuVwnKsx2Ng7fyNgFKWNJFs", valid.playlistId)
        assertTrue(valid.isMusicDomain)
    }

    @Test
    fun `parses youtu be short URL with list parameter`() {
        val result = YouTubePlaylistUrlParser.parse(
            "https://youtu.be/dQw4w9WgXcQ?list=PLabcdef1234567890&si=xyz"
        )
        assertTrue(result is YtPlaylistUrlParseResult.Valid)
        assertEquals("PLabcdef1234567890", (result as YtPlaylistUrlParseResult.Valid).playlistId)
    }

    @Test
    fun `parses music youtube browse VL playlist link`() {
        val result = YouTubePlaylistUrlParser.parse(
            "https://music.youtube.com/browse/VLPL1234567890abcd"
        )
        assertTrue(result is YtPlaylistUrlParseResult.Valid)
        assertEquals("PL1234567890abcd", (result as YtPlaylistUrlParseResult.Valid).playlistId)
    }

    @Test
    fun `extracts playlist URL embedded inside Android share intent text`() {
        val shared = "Check out this playlist on YouTube Music!\nhttps://music.youtube.com/playlist?list=PLShareIntent12345678&feature=share"
        val result = YouTubePlaylistUrlParser.parse(shared)
        assertTrue(result is YtPlaylistUrlParseResult.Valid)
        assertEquals("PLShareIntent12345678", (result as YtPlaylistUrlParseResult.Valid).playlistId)
    }

    @Test
    fun `parses URL without explicit https scheme`() {
        val result = YouTubePlaylistUrlParser.parse("youtube.com/playlist?list=PLNoScheme987654321")
        assertTrue(result is YtPlaylistUrlParseResult.Valid)
        assertEquals("PLNoScheme987654321", (result as YtPlaylistUrlParseResult.Valid).playlistId)
    }

    @Test
    fun `rejects private system playlists and auto mixes with friendly messages`() {
        val wl = YouTubePlaylistUrlParser.parse("https://www.youtube.com/playlist?list=WL")
        assertTrue(wl is YtPlaylistUrlParseResult.Invalid)
        assertTrue((wl as YtPlaylistUrlParseResult.Invalid).friendlyMessage.contains("private", ignoreCase = true))

        val ll = YouTubePlaylistUrlParser.parse("https://music.youtube.com/playlist?list=LM")
        assertTrue(ll is YtPlaylistUrlParseResult.Invalid)
        assertTrue((ll as YtPlaylistUrlParseResult.Invalid).friendlyMessage.contains("private", ignoreCase = true))

        val rd = YouTubePlaylistUrlParser.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RDdQw4w9WgXcQ")
        assertTrue(rd is YtPlaylistUrlParseResult.Invalid)
        assertTrue((rd as YtPlaylistUrlParseResult.Invalid).friendlyMessage.contains("mix", ignoreCase = true))
    }

    @Test
    fun `rejects non-playlist URLs and non-youtube domains`() {
        assertTrue(YouTubePlaylistUrlParser.parse("") is YtPlaylistUrlParseResult.Invalid)
        assertTrue(YouTubePlaylistUrlParser.parse("https://www.youtube.com/watch?v=dQw4w9WgXcQ") is YtPlaylistUrlParseResult.Invalid)
        assertTrue(YouTubePlaylistUrlParser.parse("https://youtu.be/dQw4w9WgXcQ") is YtPlaylistUrlParseResult.Invalid)
        assertTrue(YouTubePlaylistUrlParser.parse("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M") is YtPlaylistUrlParseResult.Invalid)
    }
}

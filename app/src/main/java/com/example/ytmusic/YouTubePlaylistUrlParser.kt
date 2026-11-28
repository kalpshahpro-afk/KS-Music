package com.example.ytmusic

import java.net.URLDecoder

sealed class YtPlaylistUrlParseResult {
    data class Valid(
        val playlistId: String,
        val canonicalUrl: String,
        val isMusicDomain: Boolean
    ) : YtPlaylistUrlParseResult()

    data class Invalid(val friendlyMessage: String) : YtPlaylistUrlParseResult()
}

/**
 * Parses YouTube and YouTube Music playlist URLs (pasted directly or extracted from Android ACTION_SEND text).
 * Pure Kotlin (no android.net.Uri dependency) for fast deterministic JVM testing.
 */
object YouTubePlaylistUrlParser {

    private val URL_EXTRACT_REGEX = Regex(
        """(?i)(https?://[^\s<>"'\)]+|(?:(?:www|m|music)\.)?(?:youtube\.com|youtu\.be)/[^\s<>"'\)]+)"""
    )

    private val VALID_HOSTS = setOf(
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
        "music.youtube.com",
        "youtu.be",
        "www.youtu.be"
    )

    private val PLAYLIST_ID_REGEX = Regex("^[A-Za-z0-9_-]{8,128}$")

    fun parse(rawInput: String?): YtPlaylistUrlParseResult {
        val text = rawInput?.trim().orEmpty()
        if (text.isEmpty()) {
            return YtPlaylistUrlParseResult.Invalid("Paste a YouTube or YouTube Music playlist URL.")
        }

        val extractedUrl = extractCandidateUrl(text)
            ?: return YtPlaylistUrlParseResult.Invalid("No valid YouTube playlist URL found.")

        val normalizedUrl = if (extractedUrl.startsWith("http://", ignoreCase = true) ||
            extractedUrl.startsWith("https://", ignoreCase = true)
        ) {
            extractedUrl
        } else {
            "https://$extractedUrl"
        }

        val withoutScheme = normalizedUrl.substringAfter("://")
        val authority = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val host = authority.substringBefore(':').lowercase()
        if (host !in VALID_HOSTS) {
            return YtPlaylistUrlParseResult.Invalid("Unsupported link. Use a youtube.com, music.youtube.com, or youtu.be playlist URL.")
        }

        val pathAndQuery = withoutScheme.substringAfter(authority, "")
        val pathOnly = pathAndQuery.substringBefore('?').substringBefore('#').lowercase()
        val queryPart = pathAndQuery.substringAfter('?', "").substringBefore('#')
        val params = parseQueryParams(queryPart)

        // Validate path is a supported playlist container or video-with-list URL
        val isShortDomain = host == "youtu.be" || host == "www.youtu.be"
        val isSupportedPath = when {
            isShortDomain -> pathOnly.length > 1 // youtu.be/<videoId>?list=...
            pathOnly == "/playlist" || pathOnly == "/playlist/" -> true
            pathOnly == "/watch" || pathOnly == "/watch/" -> true
            pathOnly == "/browse" || pathOnly.startsWith("/browse/") -> true
            else -> false
        }

        val rawListId = params["list"]?.trim()?.takeIf { it.isNotEmpty() }
            ?: run {
                // Handle music.youtube.com/browse/VLPL... shared links
                if (pathOnly.startsWith("/browse/vl")) {
                    val seg = pathAndQuery.substringBefore('?').substringBefore('#')
                        .substringAfter("/browse/", "")
                        .substringBefore('/')
                    if (seg.startsWith("VL", ignoreCase = true) && seg.length > 2) {
                        seg.substring(2)
                    } else null
                } else null
            }

        if (rawListId == null || !isSupportedPath) {
            return YtPlaylistUrlParseResult.Invalid(
                "This URL does not point to a YouTube playlist (missing list= parameter)."
            )
        }

        // Check known private / unsupported system playlists
        val upper = rawListId.uppercase()
        when {
            upper == "WL" -> return YtPlaylistUrlParseResult.Invalid(
                "Watch Later is a private playlist. Only public or unlisted playlists can be imported."
            )
            upper == "LL" || upper == "LM" -> return YtPlaylistUrlParseResult.Invalid(
                "Liked Music / Liked Videos is private. Only public or unlisted playlists can be imported."
            )
            upper == "HL" -> return YtPlaylistUrlParseResult.Invalid(
                "Watch History is private and cannot be imported."
            )
            upper.startsWith("RD") && !upper.startsWith("RDCLAK") -> return YtPlaylistUrlParseResult.Invalid(
                "Auto-generated YouTube mixes/radios aren't supported. Share a public or unlisted playlist instead."
            )
        }

        if (!PLAYLIST_ID_REGEX.matches(rawListId)) {
            return YtPlaylistUrlParseResult.Invalid("Invalid YouTube playlist ID.")
        }

        return YtPlaylistUrlParseResult.Valid(
            playlistId = rawListId,
            canonicalUrl = "https://www.youtube.com/playlist?list=$rawListId",
            isMusicDomain = host == "music.youtube.com"
        )
    }

    /**
     * Quick check for Android ACTION_SEND intents so we know if shared text contains a YouTube link.
     */
    fun extractCandidateUrl(text: String): String? {
        val match = URL_EXTRACT_REGEX.find(text) ?: return null
        return match.value.trimEnd('.', ',', ';', '!', '?', ')', ']')
    }

    private fun parseQueryParams(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        query.split('&').forEach { pair ->
            if (pair.isBlank()) return@forEach
            val idx = pair.indexOf('=')
            if (idx <= 0) return@forEach
            val key = decodeComponent(pair.substring(0, idx)).lowercase()
            val value = decodeComponent(pair.substring(idx + 1))
            if (key.isNotEmpty() && !result.containsKey(key)) {
                result[key] = value
            }
        }
        return result
    }

    private fun decodeComponent(raw: String): String {
        return runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
    }
}

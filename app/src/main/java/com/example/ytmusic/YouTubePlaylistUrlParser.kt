package com.example.ytmusic

/* Google Play edition: playlist import does not exist, so nothing is parsed. */

sealed class YtPlaylistUrlParseResult {
    data class Valid(
        val playlistId: String,
        val canonicalUrl: String,
        val isMusicDomain: Boolean
    ) : YtPlaylistUrlParseResult()

    data class Invalid(val friendlyMessage: String) : YtPlaylistUrlParseResult()
}

object YouTubePlaylistUrlParser {
    fun parse(rawInput: String?): YtPlaylistUrlParseResult =
        YtPlaylistUrlParseResult.Invalid("Playlist import is not available in this version of KS Music.")

    fun extractCandidateUrl(text: String): String? = null
}

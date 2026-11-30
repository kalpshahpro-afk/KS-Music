package com.example.ytmusic

import androidx.compose.runtime.Immutable
import java.io.IOException

/*
 * Google Play edition of KS Music.
 *
 * YouTube search, streaming and downloading are NOT part of this build: there is no NewPipeExtractor,
 * no extraction code and no YouTube network access. Only the tiny data types and URI helpers below
 * remain so the rest of the app (and older backups) keep compiling and loading without crashes.
 */

const val YT_URI_SCHEME = "yt"
const val FRIENDLY_YT_EXTRACTION_ERROR = "This feature is not available in this version of KS Music."

@Immutable
data class YtSongResult(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val thumbnailUrl: String? = null
)

@Immutable
data class YtAlbumResult(
    val url: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String? = null,
    val trackCount: Long = -1L
)

@Immutable
data class YtArtistResult(
    val url: String,
    val name: String,
    val subscriberCount: Long = -1L,
    val thumbnailUrl: String? = null
)

@Immutable
data class YtSearchBundle(
    val songs: List<YtSongResult> = emptyList(),
    val albums: List<YtAlbumResult> = emptyList(),
    val artists: List<YtArtistResult> = emptyList()
) {
    val isEmpty: Boolean
        get() = songs.isEmpty() && albums.isEmpty() && artists.isEmpty()
}

@Immutable
data class YtDownloadProgress(
    val videoId: String,
    val title: String,
    val artist: String,
    val progressFraction: Float,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val isQueued: Boolean = false
)

@Immutable
data class ResolvedAudioStream(
    val videoId: String,
    val streamUrl: String,
    val mimeType: String,
    val formatLabel: String,
    val fileExtension: String,
    val averageBitrateKbps: Int,
    val resolvedAtMs: Long
)

class YouTubeExtractionException(
    val friendlyMessage: String,
    cause: Throwable? = null
) : IOException(friendlyMessage, cause)

object YouTubeMusicExtractorService {

    private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")

    fun buildYtMediaUri(videoId: String): String = "$YT_URI_SCHEME://$videoId"

    fun buildYtMediaId(videoId: String): String = "$YT_URI_SCHEME:$videoId"

    fun isYtUri(uri: String?): Boolean =
        uri != null && (uri.startsWith("$YT_URI_SCHEME://") || uri.startsWith("$YT_URI_SCHEME:"))

    /** Only understands the app's own `yt:` ids (found in old backups); nothing is ever resolved online. */
    fun extractVideoId(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        val rest = when {
            trimmed.startsWith("$YT_URI_SCHEME://") -> trimmed.removePrefix("$YT_URI_SCHEME://")
            trimmed.startsWith("$YT_URI_SCHEME:") -> trimmed.removePrefix("$YT_URI_SCHEME:")
            else -> return null
        }
        return rest.substringBefore('?').substringBefore('/').takeIf { VIDEO_ID_REGEX.matches(it) }
    }

    fun mapFriendlyError(throwable: Throwable?): String =
        (throwable as? YouTubeExtractionException)?.friendlyMessage ?: FRIENDLY_YT_EXTRACTION_ERROR

    fun resolveBestAudioStreamBlocking(videoId: String): ResolvedAudioStream =
        throw YouTubeExtractionException(FRIENDLY_YT_EXTRACTION_ERROR)

    fun invalidateStream(videoId: String) = Unit
}

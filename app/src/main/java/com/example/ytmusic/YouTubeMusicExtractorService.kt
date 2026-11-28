package com.example.ytmusic

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap

const val YT_URI_SCHEME = "yt"
const val FRIENDLY_YT_EXTRACTION_ERROR = "YouTube changed something, try updating."

@Immutable
data class YtSongResult(
    val videoId: String,
    val title: String,
    val artist: String,
    val album: String = "YouTube Music",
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

data class YtPlaylistImportBatch(
    val playlistId: String,
    val canonicalUrl: String,
    val title: String,
    val songs: List<YtSongResult>,
    val nextPage: Page?,
    val totalEstimate: Long
) {
    val hasMore: Boolean
        get() = Page.isValid(nextPage)
}

/**
 * Short-lived in-memory cache for resolved YouTube audio stream URLs.
 * Kept separate with an injectable clock for deterministic JVM unit testing.
 */
class StreamUrlCache(
    private val ttlMs: Long = 15L * 60L * 1000L,
    private val nowProvider: () -> Long = { System.currentTimeMillis() }
) {
    private val entries = ConcurrentHashMap<String, ResolvedAudioStream>()

    fun get(videoId: String): ResolvedAudioStream? {
        val entry = entries[videoId] ?: return null
        val age = nowProvider() - entry.resolvedAtMs
        if (age < 0L || age > ttlMs) {
            entries.remove(videoId)
            return null
        }
        return entry
    }

    fun put(stream: ResolvedAudioStream) {
        entries[stream.videoId] = stream
    }

    fun invalidate(videoId: String) {
        entries.remove(videoId)
    }

    fun clear() {
        entries.clear()
    }
}

/**
 * Lazily initialized NewPipeExtractor bridge for opt-in experimental YouTube Music support.
 * All network operations run strictly on Dispatchers.IO (or ExoPlayer's background loader thread).
 */
object YouTubeMusicExtractorService {

    @Volatile
    private var initialized = false

    val streamCache = StreamUrlCache()

    private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
    private val WATCH_PARAM_REGEX = Regex("[?&]v=([A-Za-z0-9_-]{11})")
    private val SHORT_URL_REGEX = Regex("youtu\\.be/([A-Za-z0-9_-]{11})")
    private val SHORTS_OR_EMBED_REGEX = Regex("(?:embed|shorts)/([A-Za-z0-9_-]{11})")

    fun buildYtMediaUri(videoId: String): String = "$YT_URI_SCHEME://$videoId"

    fun buildYtMediaId(videoId: String): String = "$YT_URI_SCHEME:$videoId"

    fun isYtUri(uri: String?): Boolean =
        uri != null && (uri.startsWith("$YT_URI_SCHEME://") || uri.startsWith("$YT_URI_SCHEME:"))

    fun extractVideoId(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()

        if (trimmed.startsWith("$YT_URI_SCHEME://")) {
            val candidate = trimmed.removePrefix("$YT_URI_SCHEME://").substringBefore('?').substringBefore('/')
            if (VIDEO_ID_REGEX.matches(candidate)) return candidate
        }
        if (trimmed.startsWith("$YT_URI_SCHEME:")) {
            val candidate = trimmed.removePrefix("$YT_URI_SCHEME:").substringBefore('?').substringBefore('/')
            if (VIDEO_ID_REGEX.matches(candidate)) return candidate
        }
        if (VIDEO_ID_REGEX.matches(trimmed)) {
            return trimmed
        }

        WATCH_PARAM_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        SHORT_URL_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        SHORTS_OR_EMBED_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        return null
    }

    fun mapFriendlyError(throwable: Throwable?): String {
        if (throwable is YouTubeExtractionException) return throwable.friendlyMessage
        var current: Throwable? = throwable
        while (current != null) {
            when (current) {
                is UnknownHostException -> return "No internet connection. Check your network and try again."
                is SocketTimeoutException -> return "Connection timed out while contacting YouTube Music."
            }
            val msg = current.message.orEmpty()
            if (msg.contains("403") || msg.contains("reCaptcha", ignoreCase = true)) {
                return FRIENDLY_YT_EXTRACTION_ERROR
            }
            current = current.cause
        }
        return FRIENDLY_YT_EXTRACTION_ERROR
    }

    private fun ensureInitialized() {
        if (initialized) return
        synchronized(this) {
            if (!initialized) {
                NewPipe.init(OkHttpNewPipeDownloader.instance)
                initialized = true
            }
        }
    }

    suspend fun searchMusic(query: String): YtSearchBundle = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return@withContext YtSearchBundle()

        ensureInitialized()

        coroutineScope {
            val songsDeferred = async {
                runCatching { searchSongsInternal(cleanQuery) }
            }
            val albumsDeferred = async {
                runCatching { searchAlbumsInternal(cleanQuery) }
            }
            val artistsDeferred = async {
                runCatching { searchArtistsInternal(cleanQuery) }
            }

            val songsRes = songsDeferred.await()
            val albumsRes = albumsDeferred.await()
            val artistsRes = artistsDeferred.await()

            if (songsRes.isFailure && albumsRes.isFailure && artistsRes.isFailure) {
                val rootErr = songsRes.exceptionOrNull()
                    ?: albumsRes.exceptionOrNull()
                    ?: artistsRes.exceptionOrNull()
                throw YouTubeExtractionException(mapFriendlyError(rootErr), rootErr)
            }

            YtSearchBundle(
                songs = songsRes.getOrDefault(emptyList()),
                albums = albumsRes.getOrDefault(emptyList()),
                artists = artistsRes.getOrDefault(emptyList())
            )
        }
    }

    suspend fun fetchAlbumSongs(albumUrl: String, albumTitleFallback: String): List<YtSongResult> =
        withContext(Dispatchers.IO) {
            ensureInitialized()
            try {
                val info = PlaylistInfo.getInfo(ServiceList.YouTube, albumUrl)
                val albumName = info.name?.takeIf { it.isNotBlank() } ?: albumTitleFallback
                val fallbackThumb = info.thumbnails.maxByOrNull { it.width }?.url
                info.relatedItems.mapNotNull { item ->
                    val vid = extractVideoId(item.url) ?: return@mapNotNull null
                    YtSongResult(
                        videoId = vid,
                        title = item.name?.takeIf { it.isNotBlank() } ?: "Untitled Track",
                        artist = item.uploaderName?.takeIf { it.isNotBlank() } ?: info.uploaderName.orEmpty().ifBlank { "Unknown Artist" },
                        album = albumName,
                        durationMs = if (item.duration > 0) item.duration * 1000L else 0L,
                        thumbnailUrl = item.thumbnails.maxByOrNull { it.width }?.url ?: fallbackThumb
                    )
                }
            } catch (t: Throwable) {
                throw YouTubeExtractionException(mapFriendlyError(t), t)
            }
        }

    /**
     * Fetches up to [maxItems] deduplicated tracks from a public/unlisted YouTube or YouTube Music
     * playlist using NewPipeExtractor paging on Dispatchers.IO. Supports cooperative cancellation
     * and continuation via [continuationPage] for "Import more" beyond 500 items.
     */
    suspend fun fetchPlaylistBatch(
        playlistId: String,
        canonicalUrl: String,
        existingVideoIds: Set<String> = emptySet(),
        continuationPage: Page? = null,
        existingTitle: String? = null,
        maxItems: Int = 500,
        onProgress: (loadedInBatch: Int, totalEstimate: Long) -> Unit = { _, _ -> }
    ): YtPlaylistImportBatch = withContext(Dispatchers.IO) {
        ensureInitialized()
        val seenIds = HashSet<String>(existingVideoIds)
        val collected = ArrayList<YtSongResult>(minOf(maxItems, 128))
        var resolvedTitle = existingTitle?.takeIf { it.isNotBlank() } ?: "YouTube Playlist"
        var totalEstimate = -1L
        var currentPage: Page?

        try {
            currentCoroutineContext().ensureActive()
            if (continuationPage == null) {
                val info = PlaylistInfo.getInfo(ServiceList.YouTube, canonicalUrl)
                resolvedTitle = info.name?.takeIf { it.isNotBlank() } ?: resolvedTitle
                totalEstimate = info.streamCount
                val fallbackThumb = info.thumbnails.maxByOrNull { it.width }?.url
                val fallbackUploader = info.uploaderName.orEmpty().ifBlank { "Unknown Artist" }

                for (item in info.relatedItems) {
                    if (collected.size >= maxItems) break
                    val song = item.toYtSong(
                        albumFallback = resolvedTitle,
                        artistFallback = fallbackUploader,
                        thumbFallback = fallbackThumb
                    ) ?: continue
                    if (seenIds.add(song.videoId)) {
                        collected.add(song)
                    }
                }
                onProgress(collected.size, totalEstimate)
                currentPage = info.nextPage
            } else {
                currentPage = continuationPage
            }

            while (collected.size < maxItems && Page.isValid(currentPage)) {
                currentCoroutineContext().ensureActive()
                val more = PlaylistInfo.getMoreItems(ServiceList.YouTube, canonicalUrl, currentPage)
                val pageItems = more.items.orEmpty()
                if (pageItems.isEmpty()) {
                    currentPage = null
                    break
                }
                for (item in pageItems) {
                    if (collected.size >= maxItems) break
                    val song = item.toYtSong(
                        albumFallback = resolvedTitle,
                        artistFallback = "Unknown Artist",
                        thumbFallback = null
                    ) ?: continue
                    if (seenIds.add(song.videoId)) {
                        collected.add(song)
                    }
                }
                onProgress(collected.size, totalEstimate)
                currentPage = more.nextPage
            }

            if (continuationPage == null && collected.isEmpty()) {
                throw YouTubeExtractionException(
                    "This playlist is empty, private, or has no playable tracks."
                )
            }

            YtPlaylistImportBatch(
                playlistId = playlistId,
                canonicalUrl = canonicalUrl,
                title = resolvedTitle,
                songs = collected,
                nextPage = if (Page.isValid(currentPage)) currentPage else null,
                totalEstimate = totalEstimate
            )
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: YouTubeExtractionException) {
            throw e
        } catch (t: Throwable) {
            throw YouTubeExtractionException(mapPlaylistFriendlyError(t), t)
        }
    }

    private fun StreamInfoItem.toYtSong(
        albumFallback: String,
        artistFallback: String,
        thumbFallback: String?
    ): YtSongResult? {
        val vid = extractVideoId(url) ?: return null
        return YtSongResult(
            videoId = vid,
            title = name?.takeIf { it.isNotBlank() } ?: "Untitled Track",
            artist = uploaderName?.takeIf { it.isNotBlank() } ?: artistFallback,
            album = albumFallback.ifBlank { "YouTube Music" },
            durationMs = if (duration > 0) duration * 1000L else 0L,
            thumbnailUrl = thumbnails.maxByOrNull { it.width }?.url ?: thumbFallback
        )
    }

    fun mapPlaylistFriendlyError(throwable: Throwable?): String {
        if (throwable is YouTubeExtractionException) return throwable.friendlyMessage
        var current: Throwable? = throwable
        while (current != null) {
            when (current) {
                is UnknownHostException -> return "No internet connection. Check your network and try again."
                is SocketTimeoutException -> return "Connection timed out while loading playlist."
            }
            val msg = current.message.orEmpty().lowercase()
            when {
                msg.contains("private") || msg.contains("sign in") || msg.contains("login") ->
                    return "This playlist is private. Only public or unlisted playlists can be imported."
                msg.contains("does not exist") || msg.contains("not found") ||
                    msg.contains("deleted") || msg.contains("404") ||
                    msg.contains("playlist is not viewable") || msg.contains("unavailable") ->
                    return "This playlist is unavailable, deleted, or private."
                msg.contains("unsupported") || msg.contains("not a valid url") ->
                    return "Unsupported playlist URL. Paste a public or unlisted YouTube playlist link."
            }
            current = current.cause
        }
        return mapFriendlyError(throwable)
    }

    suspend fun fetchTrackMetadata(videoId: String): YtSongResult = withContext(Dispatchers.IO) {
        ensureInitialized()
        try {
            val info = StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
            YtSongResult(
                videoId = videoId,
                title = info.name?.takeIf { it.isNotBlank() } ?: "YouTube Track",
                artist = info.uploaderName?.takeIf { it.isNotBlank() } ?: "Unknown Artist",
                album = "YouTube Music",
                durationMs = if (info.duration > 0) info.duration * 1000L else 0L,
                thumbnailUrl = info.thumbnails.maxByOrNull { it.width }?.url
            )
        } catch (t: Throwable) {
            throw YouTubeExtractionException(mapFriendlyError(t), t)
        }
    }

    suspend fun resolveBestAudioStream(
        videoId: String,
        forceRefresh: Boolean = false
    ): ResolvedAudioStream = withContext(Dispatchers.IO) {
        resolveBestAudioStreamBlocking(videoId, forceRefresh)
    }

    /**
     * Blocking resolution called by Media3 ResolvingDataSource on ExoPlayer's background loader thread
     * (never call on main/UI or audio DSP render threads).
     */
    @Throws(IOException::class)
    fun resolveBestAudioStreamBlocking(
        videoId: String,
        forceRefresh: Boolean = false
    ): ResolvedAudioStream {
        if (!forceRefresh) {
            streamCache.get(videoId)?.let { return it }
        } else {
            streamCache.invalidate(videoId)
        }

        ensureInitialized()

        try {
            val watchUrl = "https://www.youtube.com/watch?v=$videoId"
            val info = StreamInfo.getInfo(ServiceList.YouTube, watchUrl)
            val best = selectBestAudioOnlyStream(info.audioStreams)
                ?: throw YouTubeExtractionException(FRIENDLY_YT_EXTRACTION_ERROR)

            val streamUrl = best.content?.takeIf { it.isNotBlank() }
                ?: throw YouTubeExtractionException(FRIENDLY_YT_EXTRACTION_ERROR)

            val mime = best.format?.mimeType ?: "audio/mp4"
            val (label, ext) = when {
                mime.contains("mp4", ignoreCase = true) || mime.contains("m4a", ignoreCase = true) -> "M4A" to "m4a"
                mime.contains("webm", ignoreCase = true) || mime.contains("opus", ignoreCase = true) -> "OPUS" to "webm"
                mime.contains("ogg", ignoreCase = true) -> "OGG" to "ogg"
                else -> "AAC" to "m4a"
            }

            val resolved = ResolvedAudioStream(
                videoId = videoId,
                streamUrl = streamUrl,
                mimeType = mime,
                formatLabel = label,
                fileExtension = ext,
                averageBitrateKbps = best.averageBitrate.coerceAtLeast(0),
                resolvedAtMs = System.currentTimeMillis()
            )
            streamCache.put(resolved)
            return resolved
        } catch (e: YouTubeExtractionException) {
            throw e
        } catch (t: Throwable) {
            throw YouTubeExtractionException(mapFriendlyError(t), t)
        }
    }

    fun invalidateStream(videoId: String) {
        streamCache.invalidate(videoId)
    }

    private fun selectBestAudioOnlyStream(streams: List<AudioStream>): AudioStream? {
        val progressive = streams.filter { stream ->
            stream.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && !stream.content.isNullOrBlank()
        }
        val candidates = progressive.ifEmpty {
            streams.filter { !it.content.isNullOrBlank() }
        }
        if (candidates.isEmpty()) return null

        // Prefer high-bitrate M4A/AAC or WebM/Opus streams natively supported by ExoPlayer
        return candidates.maxWithOrNull(
            compareBy<AudioStream>(
                { stream ->
                    val mime = stream.format?.mimeType.orEmpty().lowercase()
                    when {
                        mime.contains("mp4") || mime.contains("m4a") -> 2
                        mime.contains("webm") || mime.contains("opus") -> 2
                        else -> 1
                    }
                },
                { it.averageBitrate }
            )
        )
    }

    private fun searchSongsInternal(query: String): List<YtSongResult> {
        val extractor = ServiceList.YouTube.getSearchExtractor(
            query,
            listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS),
            ""
        )
        extractor.fetchPage()
        return extractor.initialPage.items
            .filterIsInstance<StreamInfoItem>()
            .mapNotNull { item ->
                val vid = extractVideoId(item.url) ?: return@mapNotNull null
                YtSongResult(
                    videoId = vid,
                    title = item.name?.takeIf { it.isNotBlank() } ?: "Untitled Track",
                    artist = item.uploaderName?.takeIf { it.isNotBlank() } ?: "Unknown Artist",
                    album = "YouTube Music",
                    durationMs = if (item.duration > 0) item.duration * 1000L else 0L,
                    thumbnailUrl = item.thumbnails.maxByOrNull { it.width }?.url
                )
            }
            .distinctBy { it.videoId }
            .take(25)
    }

    private fun searchAlbumsInternal(query: String): List<YtAlbumResult> {
        val extractor = ServiceList.YouTube.getSearchExtractor(
            query,
            listOf(YoutubeSearchQueryHandlerFactory.MUSIC_ALBUMS),
            ""
        )
        extractor.fetchPage()
        return extractor.initialPage.items
            .filterIsInstance<PlaylistInfoItem>()
            .mapNotNull { item ->
                val url = item.url?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                YtAlbumResult(
                    url = url,
                    title = item.name?.takeIf { it.isNotBlank() } ?: "Untitled Album",
                    artist = item.uploaderName?.takeIf { it.isNotBlank() } ?: "Various Artists",
                    thumbnailUrl = item.thumbnails.maxByOrNull { it.width }?.url,
                    trackCount = item.streamCount
                )
            }
            .take(15)
    }

    private fun searchArtistsInternal(query: String): List<YtArtistResult> {
        val extractor = ServiceList.YouTube.getSearchExtractor(
            query,
            listOf(YoutubeSearchQueryHandlerFactory.MUSIC_ARTISTS),
            ""
        )
        extractor.fetchPage()
        return extractor.initialPage.items
            .filterIsInstance<ChannelInfoItem>()
            .mapNotNull { item ->
                val url = item.url?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                YtArtistResult(
                    url = url,
                    name = item.name?.takeIf { it.isNotBlank() } ?: "Unknown Artist",
                    subscriberCount = item.subscriberCount,
                    thumbnailUrl = item.thumbnails.maxByOrNull { it.width }?.url
                )
            }
            .take(12)
    }
}

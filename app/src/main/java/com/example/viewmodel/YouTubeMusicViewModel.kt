package com.example.viewmodel

import android.app.Application
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.MusicRepository
import com.example.data.TrackEntity
import com.example.ytmusic.YouTubeAudioDownloadManager
import com.example.ytmusic.YouTubeMusicExtractorService
import com.example.ytmusic.YouTubePlaylistUrlParser
import com.example.ytmusic.YtAlbumResult
import com.example.ytmusic.YtArtistResult
import com.example.ytmusic.YtDownloadProgress
import com.example.ytmusic.YtPlaylistUrlParseResult
import com.example.ytmusic.YtSearchBundle
import com.example.ytmusic.YtSongResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.schabi.newpipe.extractor.Page

enum class YtSearchFilter {
    ALL,
    SONGS,
    ALBUMS,
    ARTISTS
}

@Immutable
data class YtPlaylistImportUiState(
    val isDialogOpen: Boolean = false,
    val urlInput: String = "",
    val isImporting: Boolean = false,
    val loadedInCurrentBatch: Int = 0,
    val totalEstimate: Long = -1L,
    val errorMessage: String? = null,
    val importedPlaylistId: Long? = null,
    val importedPlaylistName: String? = null,
    val totalImportedCount: Int = 0,
    val hasMore: Boolean = false,
    val remoteDownloadableCount: Int = 0
)

@Immutable
data class YouTubeMusicUiState(
    val query: String = "",
    val selectedFilter: YtSearchFilter = YtSearchFilter.ALL,
    val isLoading: Boolean = false,
    val hasSearched: Boolean = false,
    val errorMessage: String? = null,
    val results: YtSearchBundle = YtSearchBundle(),
    val activeAlbumTitle: String? = null,
    val activeAlbumArtist: String? = null,
    val isLoadingAlbum: Boolean = false,
    val albumSongs: List<YtSongResult> = emptyList(),
    val albumErrorMessage: String? = null
)

/**
 * ViewModel for the opt-in experimental YouTube Music search, browsing, playlist import,
 * and offline audio download UI (max concurrency 2).
 * Never performs any network calls unless explicitly invoked by the user while enabled.
 */
class YouTubeMusicViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = MusicRepository(application)
    private val downloadManager = YouTubeAudioDownloadManager(application)

    private val _uiState = MutableStateFlow(YouTubeMusicUiState())
    val uiState: StateFlow<YouTubeMusicUiState> = _uiState.asStateFlow()

    private val _playlistImportState = MutableStateFlow(YtPlaylistImportUiState())
    val playlistImportState: StateFlow<YtPlaylistImportUiState> = _playlistImportState.asStateFlow()

    val activeDownloads: StateFlow<Map<String, YtDownloadProgress>> = downloadManager.activeDownloads

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 6)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private var searchJob: Job? = null
    private var albumJob: Job? = null
    private var playlistImportJob: Job? = null

    private data class PlaylistContinuationState(
        val playlistId: String,
        val canonicalUrl: String,
        val title: String,
        val localPlaylistId: Long,
        val nextPage: Page?,
        val importedVideoIds: LinkedHashSet<String>,
        val importedSongs: MutableList<YtSongResult>
    )

    private var activePlaylistSession: PlaylistContinuationState? = null

    fun updateQuery(query: String) {
        _uiState.value = _uiState.value.copy(query = query)
    }

    fun selectFilter(filter: YtSearchFilter) {
        _uiState.value = _uiState.value.copy(selectedFilter = filter)
    }

    fun clearQuery() {
        searchJob?.cancel()
        _uiState.value = YouTubeMusicUiState(selectedFilter = _uiState.value.selectedFilter)
    }

    fun submitSearch(overrideQuery: String? = null) {
        val targetQuery = (overrideQuery ?: _uiState.value.query).trim()
        if (targetQuery.isEmpty()) return

        searchJob?.cancel()
        albumJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                query = targetQuery,
                isLoading = true,
                hasSearched = true,
                errorMessage = null,
                activeAlbumTitle = null,
                activeAlbumArtist = null,
                albumSongs = emptyList(),
                albumErrorMessage = null
            )

            try {
                val bundle = YouTubeMusicExtractorService.searchMusic(targetQuery)
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    results = bundle,
                    errorMessage = null
                )
            } catch (t: Throwable) {
                val friendly = YouTubeMusicExtractorService.mapFriendlyError(t)
                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    errorMessage = friendly
                )
            }
        }
    }

    fun openAlbum(album: YtAlbumResult) {
        albumJob?.cancel()
        albumJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                activeAlbumTitle = album.title,
                activeAlbumArtist = album.artist,
                isLoadingAlbum = true,
                albumSongs = emptyList(),
                albumErrorMessage = null
            )
            try {
                val songs = YouTubeMusicExtractorService.fetchAlbumSongs(album.url, album.title)
                _uiState.value = _uiState.value.copy(
                    isLoadingAlbum = false,
                    albumSongs = songs,
                    albumErrorMessage = if (songs.isEmpty()) "No playable tracks found in this album." else null
                )
            } catch (t: Throwable) {
                _uiState.value = _uiState.value.copy(
                    isLoadingAlbum = false,
                    albumErrorMessage = YouTubeMusicExtractorService.mapFriendlyError(t)
                )
            }
        }
    }

    fun closeAlbum() {
        albumJob?.cancel()
        _uiState.value = _uiState.value.copy(
            activeAlbumTitle = null,
            activeAlbumArtist = null,
            isLoadingAlbum = false,
            albumSongs = emptyList(),
            albumErrorMessage = null
        )
    }

    fun openArtist(artist: YtArtistResult) {
        _uiState.value = _uiState.value.copy(selectedFilter = YtSearchFilter.ALL)
        submitSearch(artist.name)
    }

    // --- Phase 7: YouTube / YouTube Music Playlist Import ---

    fun openPlaylistImportDialog(prefillUrl: String? = null, autoStartIfValid: Boolean = false) {
        val cleaned = prefillUrl?.trim().orEmpty()
        activePlaylistSession = null
        _playlistImportState.value = YtPlaylistImportUiState(
            isDialogOpen = true,
            urlInput = cleaned
        )
        if (autoStartIfValid && cleaned.isNotEmpty() &&
            YouTubePlaylistUrlParser.parse(cleaned) is YtPlaylistUrlParseResult.Valid
        ) {
            startPlaylistImport()
        }
    }

    fun updatePlaylistImportUrl(url: String) {
        _playlistImportState.value = _playlistImportState.value.copy(
            urlInput = url,
            errorMessage = null
        )
    }

    fun dismissPlaylistImportDialog() {
        if (_playlistImportState.value.isImporting) {
            cancelPlaylistImport()
        }
        _playlistImportState.value = _playlistImportState.value.copy(isDialogOpen = false)
    }

    fun cancelPlaylistImport() {
        playlistImportJob?.cancel()
        playlistImportJob = null
        _playlistImportState.value = _playlistImportState.value.copy(
            isImporting = false,
            errorMessage = "Playlist import cancelled."
        )
    }

    fun startPlaylistImport() {
        val rawUrl = _playlistImportState.value.urlInput
        when (val parsed = YouTubePlaylistUrlParser.parse(rawUrl)) {
            is YtPlaylistUrlParseResult.Invalid -> {
                _playlistImportState.value = _playlistImportState.value.copy(
                    errorMessage = parsed.friendlyMessage
                )
                return
            }
            is YtPlaylistUrlParseResult.Valid -> {
                playlistImportJob?.cancel()
                activePlaylistSession = null
                playlistImportJob = viewModelScope.launch {
                    _playlistImportState.value = _playlistImportState.value.copy(
                        isImporting = true,
                        loadedInCurrentBatch = 0,
                        totalEstimate = -1L,
                        errorMessage = null,
                        importedPlaylistId = null,
                        importedPlaylistName = null,
                        totalImportedCount = 0,
                        hasMore = false,
                        remoteDownloadableCount = 0
                    )
                    try {
                        val batch = YouTubeMusicExtractorService.fetchPlaylistBatch(
                            playlistId = parsed.playlistId,
                            canonicalUrl = parsed.canonicalUrl,
                            maxItems = 500,
                            onProgress = { loaded, est ->
                                _playlistImportState.value = _playlistImportState.value.copy(
                                    loadedInCurrentBatch = loaded,
                                    totalEstimate = est
                                )
                            }
                        )
                        val (localPlaylistId, tracks) = repository.importRemoteSongsIntoPlaylist(
                            playlistName = batch.title,
                            songs = batch.songs,
                            existingPlaylistId = null
                        )
                        val remoteCount = tracks.count { it.isRemote }
                        val seenIds = LinkedHashSet<String>(batch.songs.map { it.videoId })
                        activePlaylistSession = PlaylistContinuationState(
                            playlistId = batch.playlistId,
                            canonicalUrl = batch.canonicalUrl,
                            title = batch.title,
                            localPlaylistId = localPlaylistId,
                            nextPage = batch.nextPage,
                            importedVideoIds = seenIds,
                            importedSongs = batch.songs.toMutableList()
                        )
                        _playlistImportState.value = _playlistImportState.value.copy(
                            isImporting = false,
                            importedPlaylistId = localPlaylistId,
                            importedPlaylistName = batch.title,
                            totalImportedCount = tracks.size,
                            hasMore = batch.hasMore,
                            remoteDownloadableCount = remoteCount,
                            errorMessage = null
                        )
                        _snackbarEvents.tryEmit(
                            "Imported \"${batch.title}\" (${tracks.size} track${if (tracks.size == 1) "" else "s"})"
                        )
                    } catch (_: CancellationException) {
                        // Handled by cancelPlaylistImport()
                    } catch (t: Throwable) {
                        val msg = YouTubeMusicExtractorService.mapPlaylistFriendlyError(t)
                        _playlistImportState.value = _playlistImportState.value.copy(
                            isImporting = false,
                            errorMessage = msg
                        )
                    }
                }
            }
        }
    }

    fun importMorePlaylistTracks() {
        val session = activePlaylistSession ?: return
        val nextPage = session.nextPage ?: return
        playlistImportJob?.cancel()
        playlistImportJob = viewModelScope.launch {
            _playlistImportState.value = _playlistImportState.value.copy(
                isImporting = true,
                loadedInCurrentBatch = 0,
                errorMessage = null
            )
            try {
                val batch = YouTubeMusicExtractorService.fetchPlaylistBatch(
                    playlistId = session.playlistId,
                    canonicalUrl = session.canonicalUrl,
                    existingVideoIds = session.importedVideoIds,
                    continuationPage = nextPage,
                    existingTitle = session.title,
                    maxItems = 500,
                    onProgress = { loaded, est ->
                        _playlistImportState.value = _playlistImportState.value.copy(
                            loadedInCurrentBatch = loaded,
                            totalEstimate = est
                        )
                    }
                )
                val (_, newlyAdded) = repository.importRemoteSongsIntoPlaylist(
                    playlistName = session.title,
                    songs = batch.songs,
                    existingPlaylistId = session.localPlaylistId
                )
                session.importedVideoIds.addAll(batch.songs.map { it.videoId })
                session.importedSongs.addAll(batch.songs)
                activePlaylistSession = session.copy(nextPage = batch.nextPage)

                val newTotal = _playlistImportState.value.totalImportedCount + newlyAdded.size
                val newRemoteCount = _playlistImportState.value.remoteDownloadableCount + newlyAdded.count { it.isRemote }
                _playlistImportState.value = _playlistImportState.value.copy(
                    isImporting = false,
                    totalImportedCount = newTotal,
                    hasMore = batch.hasMore,
                    remoteDownloadableCount = newRemoteCount
                )
                _snackbarEvents.tryEmit(
                    "Added ${newlyAdded.size} more track${if (newlyAdded.size == 1) "" else "s"} to \"${session.title}\""
                )
            } catch (_: CancellationException) {
                // Handled by cancelPlaylistImport()
            } catch (t: Throwable) {
                _playlistImportState.value = _playlistImportState.value.copy(
                    isImporting = false,
                    errorMessage = YouTubeMusicExtractorService.mapPlaylistFriendlyError(t)
                )
            }
        }
    }

    fun downloadAllImportedPlaylistTracks(onEachDownloaded: (TrackEntity) -> Unit) {
        val songs = activePlaylistSession?.importedSongs?.toList().orEmpty()
        if (songs.isEmpty()) return
        val queued = downloadManager.enqueueBatch(
            songs = songs,
            onEachCompleted = onEachDownloaded,
            onEachError = { msg -> _snackbarEvents.tryEmit("Download failed: $msg") }
        )
        if (queued > 0) {
            _snackbarEvents.tryEmit("Queued $queued track${if (queued == 1) "" else "s"} for offline download (max 2 at a time)")
        } else {
            _snackbarEvents.tryEmit("All playlist tracks are already queued or downloading")
        }
    }

    fun downloadRemoteTracksBatch(
        tracks: List<TrackEntity>,
        onEachDownloaded: (TrackEntity) -> Unit
    ) {
        val remoteSongs = tracks.mapNotNull { t ->
            val vid = t.remoteVideoId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (!t.isRemote) return@mapNotNull null
            YtSongResult(
                videoId = vid,
                title = t.title,
                artist = t.artist,
                album = t.album,
                durationMs = t.durationMs,
                thumbnailUrl = t.thumbnailUrl
            )
        }
        if (remoteSongs.isEmpty()) {
            _snackbarEvents.tryEmit("All tracks in this playlist are already offline")
            return
        }
        val queued = downloadManager.enqueueBatch(
            songs = remoteSongs,
            onEachCompleted = onEachDownloaded,
            onEachError = { msg -> _snackbarEvents.tryEmit("Download failed: $msg") }
        )
        if (queued > 0) {
            _snackbarEvents.tryEmit("Queued $queued track${if (queued == 1) "" else "s"} for offline download (max 2 at a time)")
        } else {
            _snackbarEvents.tryEmit("Downloads already in progress")
        }
    }

    fun downloadSong(song: YtSongResult, onDownloaded: (TrackEntity) -> Unit) {
        if (downloadManager.isDownloading(song.videoId)) {
            _snackbarEvents.tryEmit("\"${song.title}\" is already downloading")
            return
        }
        _snackbarEvents.tryEmit("Queued \"${song.title}\" for offline download…")
        downloadManager.startDownload(
            song = song,
            onCompleted = { savedTrack ->
                onDownloaded(savedTrack)
            },
            onError = { friendlyMsg ->
                _snackbarEvents.tryEmit("Download failed: $friendlyMsg")
            }
        )
    }

    fun cancelDownload(videoId: String, title: String) {
        downloadManager.cancelDownload(videoId)
        _snackbarEvents.tryEmit("Cancelled download of \"$title\"")
    }

    fun resetOnDisable() {
        searchJob?.cancel()
        albumJob?.cancel()
        playlistImportJob?.cancel()
        downloadManager.cancelAll()
        activePlaylistSession = null
        YouTubeMusicExtractorService.streamCache.clear()
        _uiState.value = YouTubeMusicUiState()
        _playlistImportState.value = YtPlaylistImportUiState()
    }
}

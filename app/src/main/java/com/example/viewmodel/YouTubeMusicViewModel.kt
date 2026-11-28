package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.TrackEntity
import com.example.ytmusic.YouTubeAudioDownloadManager
import com.example.ytmusic.YouTubeMusicExtractorService
import com.example.ytmusic.YtAlbumResult
import com.example.ytmusic.YtArtistResult
import com.example.ytmusic.YtDownloadProgress
import com.example.ytmusic.YtSearchBundle
import com.example.ytmusic.YtSongResult
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class YtSearchFilter {
    ALL,
    SONGS,
    ALBUMS,
    ARTISTS
}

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
 * ViewModel for the opt-in experimental YouTube Music search, browsing, and offline audio download UI.
 * Never performs any network calls unless explicitly invoked by the user while enabled.
 */
class YouTubeMusicViewModel(application: Application) : AndroidViewModel(application) {

    private val downloadManager = YouTubeAudioDownloadManager(application)

    private val _uiState = MutableStateFlow(YouTubeMusicUiState())
    val uiState: StateFlow<YouTubeMusicUiState> = _uiState.asStateFlow()

    val activeDownloads: StateFlow<Map<String, YtDownloadProgress>> = downloadManager.activeDownloads

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 6)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private var searchJob: Job? = null
    private var albumJob: Job? = null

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

    fun downloadSong(song: YtSongResult, onDownloaded: (TrackEntity) -> Unit) {
        if (downloadManager.isDownloading(song.videoId)) {
            _snackbarEvents.tryEmit("\"${song.title}\" is already downloading")
            return
        }
        _snackbarEvents.tryEmit("Downloading \"${song.title}\" for offline playback…")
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
        YouTubeMusicExtractorService.streamCache.clear()
        _uiState.value = YouTubeMusicUiState()
    }
}

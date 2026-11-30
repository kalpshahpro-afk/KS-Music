package com.example.viewmodel

import android.app.Application
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import com.example.data.TrackEntity
import com.example.ytmusic.YtAlbumResult
import com.example.ytmusic.YtArtistResult
import com.example.ytmusic.YtDownloadProgress
import com.example.ytmusic.YtSearchBundle
import com.example.ytmusic.YtSongResult
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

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
 * Google Play edition: YouTube search, playlist import and downloads are not part of this build.
 * This placeholder keeps the app's wiring intact; every action is a no-op and nothing touches the network.
 */
class YouTubeMusicViewModel(application: Application) : AndroidViewModel(application) {

    val uiState: StateFlow<YouTubeMusicUiState> = MutableStateFlow(YouTubeMusicUiState()).asStateFlow()
    val playlistImportState: StateFlow<YtPlaylistImportUiState> =
        MutableStateFlow(YtPlaylistImportUiState()).asStateFlow()
    val activeDownloads: StateFlow<Map<String, YtDownloadProgress>> =
        MutableStateFlow<Map<String, YtDownloadProgress>>(emptyMap()).asStateFlow()
    val snackbarEvents: SharedFlow<String> = MutableSharedFlow<String>().asSharedFlow()

    fun updateQuery(query: String) = Unit
    fun selectFilter(filter: YtSearchFilter) = Unit
    fun clearQuery() = Unit
    fun submitSearch(overrideQuery: String? = null) = Unit
    fun openAlbum(album: YtAlbumResult) = Unit
    fun closeAlbum() = Unit
    fun openArtist(artist: YtArtistResult) = Unit
    fun openPlaylistImportDialog(prefillUrl: String? = null, autoStartIfValid: Boolean = false) = Unit
    fun updatePlaylistImportUrl(url: String) = Unit
    fun dismissPlaylistImportDialog() = Unit
    fun cancelPlaylistImport() = Unit
    fun startPlaylistImport() = Unit
    fun importMorePlaylistTracks() = Unit
    fun downloadAllImportedPlaylistTracks(onEachDownloaded: (TrackEntity) -> Unit) = Unit
    fun downloadRemoteTracksBatch(tracks: List<TrackEntity>, onEachDownloaded: (TrackEntity) -> Unit) = Unit
    fun downloadSong(song: YtSongResult, onDownloaded: (TrackEntity) -> Unit) = Unit
    fun cancelDownload(videoId: String, title: String) = Unit
    fun resetOnDisable() = Unit
}

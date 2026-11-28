package com.example.viewmodel

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.KsMusicDatabase
import com.example.data.LyricsEntity
import com.example.data.TrackEntity
import com.example.lyrics.LrcParser
import com.example.lyrics.LyricLine
import com.example.lyrics.LyricsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class LyricsUiState(
    val trackId: Long = -1L,
    val trackTitle: String = "",
    val trackArtist: String = "",
    val isLoading: Boolean = false,
    val isSynced: Boolean = false,
    val syncedLines: List<LyricLine> = emptyList(),
    val plainLines: List<String> = emptyList(),
    val offsetMs: Long = 0L,
    val source: String = "",
    val statusMessage: String? = null
) {
    val hasLyrics: Boolean
        get() = syncedLines.isNotEmpty() || plainLines.isNotEmpty()
}

class LyricsViewModel(application: Application) : AndroidViewModel(application) {

    private val database = KsMusicDatabase.getInstance(application)
    private val lyricsRepository = LyricsRepository(application, database.lyricsDao())

    private val _uiState = MutableStateFlow(LyricsUiState())
    val uiState: StateFlow<LyricsUiState> = _uiState.asStateFlow()

    private var activeLoadJob: Job? = null
    private var lastLoadedTrackId: Long = -1L
    private var lastLoadedOnlineFlag: Boolean = false

    fun loadForTrack(
        track: TrackEntity?,
        onlineLyricsEnabled: Boolean,
        forceRefresh: Boolean = false
    ) {
        if (track == null) {
            lastLoadedTrackId = -1L
            _uiState.value = LyricsUiState()
            return
        }
        if (!forceRefresh && track.id == lastLoadedTrackId && onlineLyricsEnabled == lastLoadedOnlineFlag && _uiState.value.hasLyrics) {
            return
        }
        lastLoadedTrackId = track.id
        lastLoadedOnlineFlag = onlineLyricsEnabled

        activeLoadJob?.cancel()
        activeLoadJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                trackId = track.id,
                trackTitle = track.title,
                trackArtist = track.artist,
                isLoading = true,
                statusMessage = null
            )

            val entity = lyricsRepository.getOrFetchLyrics(
                track = track,
                onlineLyricsEnabled = onlineLyricsEnabled,
                forceRefresh = forceRefresh
            )
            applyEntity(track, entity, onlineLyricsEnabled)
        }
    }

    fun adjustOffset(deltaMs: Long) {
        val current = _uiState.value
        if (current.trackId <= 0L || !current.hasLyrics) return
        val nextOffset = (current.offsetMs + deltaMs).coerceIn(-10_000L, 10_000L)
        _uiState.value = current.copy(offsetMs = nextOffset)
        viewModelScope.launch {
            lyricsRepository.saveOffsetMs(current.trackId, nextOffset)
        }
    }

    fun resetOffset() {
        val current = _uiState.value
        if (current.trackId <= 0L || !current.hasLyrics) return
        _uiState.value = current.copy(offsetMs = 0L)
        viewModelScope.launch {
            lyricsRepository.saveOffsetMs(current.trackId, 0L)
        }
    }

    fun importLrcFile(track: TrackEntity?, lrcUri: Uri?) {
        if (track == null || lrcUri == null) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            val entity = lyricsRepository.importManualLrc(track, lrcUri)
            applyEntity(track, entity, lastLoadedOnlineFlag)
        }
    }

    fun resolveActiveLineText(positionMs: Long): String? {
        val state = _uiState.value
        if (!state.isSynced || state.syncedLines.isEmpty()) return null
        val idx = LrcParser.findActiveLineIndex(state.syncedLines, positionMs, state.offsetMs)
        return state.syncedLines.getOrNull(idx)?.text
    }

    private suspend fun applyEntity(track: TrackEntity, entity: LyricsEntity?, onlineLyricsEnabled: Boolean) {
        if (entity == null || entity.text.isBlank()) {
            val hint = if (onlineLyricsEnabled) {
                "No embedded, sidecar .lrc, or LRCLIB lyrics found for this track."
            } else {
                "No embedded or sidecar .lrc lyrics found. Enable opt-in LRCLIB lookup in Settings or load a .lrc file."
            }
            _uiState.value = LyricsUiState(
                trackId = track.id,
                trackTitle = track.title,
                trackArtist = track.artist,
                isLoading = false,
                statusMessage = hint
            )
            return
        }

        val parsed = withContext(Dispatchers.Default) {
            LrcParser.parse(entity.text)
        }
        _uiState.value = LyricsUiState(
            trackId = track.id,
            trackTitle = track.title,
            trackArtist = track.artist,
            isLoading = false,
            isSynced = parsed.isSynced,
            syncedLines = parsed.syncedLines,
            plainLines = parsed.plainLines,
            offsetMs = entity.offsetMs,
            source = entity.source,
            statusMessage = null
        )
    }
}

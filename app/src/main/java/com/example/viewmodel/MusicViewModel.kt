package com.example.viewmodel

import android.app.Application
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.audio.KsMusicPlaybackService
import com.example.audio.PlayerVolumeController
import com.example.audio.ReplayGainEngine
import com.example.audio.ReplayGainMode
import com.example.audio.ReplayGainTags
import com.example.audio.StudioDspBridge
import com.example.backup.BackupParseResult
import com.example.backup.BackupRestoreSummary
import com.example.backup.KsMusicBackupPayload
import com.example.backup.RestoreMode
import com.example.data.DEFAULT_ARTIST_SEPARATORS
import com.example.data.MusicRepository
import com.example.data.PersistedAudioSettings
import com.example.data.PlaylistEntity
import com.example.data.TrackEntity
import com.example.ui.theme.AlbumArtLightingExtractor
import com.example.ui.theme.DynamicAccentPalette
import com.example.util.PerfTracer
import com.example.widget.KsMusicWidgetUpdater
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

enum class LibrarySortOption {
    RECENT,
    TITLE,
    ARTIST,
    DURATION,
    FORMAT
}

enum class LibraryTab {
    TRACKS,
    ALBUMS,
    ARTISTS,
    GENRES,
    FOLDERS,
    PLAYLISTS,
    YT_MUSIC
}

@Immutable
data class QuickMixCardModel(
    val id: String,
    val title: String,
    val subtitle: String,
    val badge: String,
    val tracks: List<TrackEntity>
)

@Immutable
data class LibraryGroupItem(
    val key: String,
    val title: String,
    val subtitle: String,
    val tracks: List<TrackEntity>,
    val coverTrack: TrackEntity?,
    val totalDurationMs: Long = 0L
)

@Immutable
data class UiSnackbarEvent(
    val message: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null
)

@Immutable
data class BackupUiState(
    val isBusy: Boolean = false,
    val pendingPayload: KsMusicBackupPayload? = null,
    val lastSummary: BackupRestoreSummary? = null
)

/**
 * Low-frequency playback state. High-frequency [playbackPositionMs] (~10Hz) and
 * [sleepTimerRemainingMs] (1Hz) live in dedicated StateFlows so screen roots never
 * recompose on position or countdown ticks.
 */
@Immutable
data class PlaybackUiState(
    val currentTrack: TrackEntity? = null,
    val queue: List<TrackEntity> = emptyList(),
    val currentQueueIndex: Int = 0,
    val isPlaying: Boolean = false,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_ALL,
    val isImporting: Boolean = false,
    val hasActiveSleepTimer: Boolean = false,
    val sleepTimerEndOfTrack: Boolean = false,
    val activeReplayGainDb: Float = 0f
) {
    val isSleepTimerActive: Boolean
        get() = hasActiveSleepTimer || sleepTimerEndOfTrack
}

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class MusicViewModel(application: Application) : AndroidViewModel(application) {

    val repository = MusicRepository(application)

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null

    private val volumeController = PlayerVolumeController(viewModelScope)

    private val _playbackState = MutableStateFlow(PlaybackUiState())
    val playbackState: StateFlow<PlaybackUiState> = _playbackState.asStateFlow()

    // Isolated high-frequency flows read ONLY inside leaf composables
    private val _playbackPositionMs = MutableStateFlow(0L)
    val playbackPositionMs: StateFlow<Long> = _playbackPositionMs.asStateFlow()

    private val _sleepTimerRemainingMs = MutableStateFlow<Long?>(null)
    val sleepTimerRemainingMs: StateFlow<Long?> = _sleepTimerRemainingMs.asStateFlow()

    private val _lightingPalette = MutableStateFlow(DynamicAccentPalette())
    val lightingPalette: StateFlow<DynamicAccentPalette> = _lightingPalette.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _sortOption = MutableStateFlow(LibrarySortOption.RECENT)
    val sortOption: StateFlow<LibrarySortOption> = _sortOption.asStateFlow()

    private val _selectedLibraryTab = MutableStateFlow(LibraryTab.TRACKS)
    val selectedLibraryTab: StateFlow<LibraryTab> = _selectedLibraryTab.asStateFlow()

    private val _selectedLibraryDetailFilter = MutableStateFlow<Pair<LibraryTab, String>?>(null)
    val selectedLibraryDetailFilter: StateFlow<Pair<LibraryTab, String>?> = _selectedLibraryDetailFilter.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<UiSnackbarEvent>(extraBufferCapacity = 6)
    val snackbarEvents: SharedFlow<UiSnackbarEvent> = _snackbarEvents.asSharedFlow()

    private val _backupUiState = MutableStateFlow(BackupUiState())
    val backupUiState: StateFlow<BackupUiState> = _backupUiState.asStateFlow()

    private val _isAppInForeground = MutableStateFlow(true)
    private val deferredInitStarted = AtomicBoolean(false)

    // Compiled regex cache for artist-separator splitting (avoids compiling Regex per track)
    @Volatile
    private var cachedSeparatorsKey: String = ""
    @Volatile
    private var cachedSeparatorsRegex: Regex? = null

    val appSettings: StateFlow<PersistedAudioSettings> = repository.settingsStore.settingsFlow
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            PersistedAudioSettings(
                snapshot = StudioDspBridge.currentSnapshot(),
                activePresetId = null,
                shuffleEnabled = false,
                repeatMode = Player.REPEAT_MODE_ALL,
                lastTrackId = -1L,
                queueIndex = 0,
                queuePositionMs = 0L,
                onlineLyricsEnabled = false,
                lyricsOverlayEnabled = false,
                minTrackDurationSec = 0,
                artistSeparatorsRaw = DEFAULT_ARTIST_SEPARATORS
            )
        )

    private val rawAllTracks: StateFlow<List<TrackEntity>> = repository.allTracks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allTracks: StateFlow<List<TrackEntity>> = combine(
        rawAllTracks,
        appSettings.map { it.minTrackDurationSec }.distinctUntilChanged()
    ) { tracks, minSec ->
        if (minSec <= 0) tracks
        else {
            val minMs = minSec * 1000L
            tracks.filter { it.isDemo || it.durationMs >= minMs }
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentlyPlayed: StateFlow<List<TrackEntity>> = repository.recentlyPlayed
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val mostPlayed: StateFlow<List<TrackEntity>> = repository.mostPlayedTracks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteTracks: StateFlow<List<TrackEntity>> = repository.favoriteTracks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val customPlaylists: StateFlow<List<PlaylistEntity>> = repository.allPlaylists
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlistTrackMap: StateFlow<Map<Long, List<TrackEntity>>> = combine(
        repository.allPlaylistCrossRefs,
        rawAllTracks
    ) { refs, tracks ->
        val trackById = tracks.associateBy { it.id }
        refs.groupBy { it.playlistId }
            .mapValues { (_, items) ->
                items.sortedBy { it.sortOrder }.mapNotNull { trackById[it.trackId] }
            }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    // Debounced 250ms search + background sort on Dispatchers.Default
    val filteredLibraryTracks: StateFlow<List<TrackEntity>> = combine(
        allTracks,
        _searchQuery.debounce(250L).distinctUntilChanged(),
        _sortOption
    ) { tracks, query, sort ->
        val trimmed = query.trim().lowercase()
        val filtered = if (trimmed.isEmpty()) {
            tracks
        } else {
            tracks.filter { track ->
                track.title.lowercase().contains(trimmed) ||
                    track.artist.lowercase().contains(trimmed) ||
                    track.album.lowercase().contains(trimmed) ||
                    track.genre.lowercase().contains(trimmed) ||
                    track.audioFormat.lowercase().contains(trimmed)
            }
        }
        when (sort) {
            LibrarySortOption.RECENT -> filtered.sortedWith(
                compareByDescending<TrackEntity> { it.addedAt }.thenBy { it.title.lowercase() }
            )
            LibrarySortOption.TITLE -> filtered.sortedBy { it.title.lowercase() }
            LibrarySortOption.ARTIST -> filtered.sortedWith(
                compareBy<TrackEntity> { it.artist.lowercase() }.thenBy { it.title.lowercase() }
            )
            LibrarySortOption.DURATION -> filtered.sortedByDescending { it.durationMs }
            LibrarySortOption.FORMAT -> filtered.sortedWith(
                compareBy<TrackEntity> { it.audioFormat }.thenBy { it.title.lowercase() }
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Lazy per-tab Library groupings computed ONLY for the visible tab on Dispatchers.Default & cached
    private data class GroupCacheKey(
        val tab: LibraryTab,
        val tracksIdentity: Int,
        val tracksSize: Int,
        val separatorsRaw: String
    )
    private val groupCache = ConcurrentHashMap<LibraryTab, Pair<GroupCacheKey, List<LibraryGroupItem>>>()

    val visibleLibraryGroups: StateFlow<List<LibraryGroupItem>> = _selectedLibraryTab
        .flatMapLatest { tab ->
            when (tab) {
                LibraryTab.ALBUMS,
                LibraryTab.ARTISTS,
                LibraryTab.GENRES,
                LibraryTab.FOLDERS -> combine(
                    allTracks,
                    appSettings.map { it.artistSeparatorsRaw }.distinctUntilChanged()
                ) { tracks, sepRaw ->
                    val key = GroupCacheKey(
                        tab = tab,
                        tracksIdentity = System.identityHashCode(tracks),
                        tracksSize = tracks.size,
                        separatorsRaw = if (tab == LibraryTab.ARTISTS) sepRaw else ""
                    )
                    val cached = groupCache[tab]
                    if (cached != null && cached.first == key) {
                        return@combine cached.second
                    }
                    val computed = computeLibraryGroupsForTab(tab, tracks, sepRaw)
                    groupCache[tab] = key to computed
                    computed
                }
                else -> flowOf(emptyList())
            }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeLibraryDetailTracks: StateFlow<List<TrackEntity>> = combine(
        _selectedLibraryDetailFilter,
        allTracks,
        appSettings.map { it.artistSeparatorsRaw }.distinctUntilChanged()
    ) { detail, tracks, sepRaw ->
        if (detail == null) return@combine emptyList()
        val (tab, key) = detail
        when (tab) {
            LibraryTab.ALBUMS -> tracks.filter { it.album.equals(key, ignoreCase = true) }
            LibraryTab.ARTISTS -> {
                val seps = parseSeparators(sepRaw)
                tracks.filter { track ->
                    splitArtists(track.artist, seps).any { it.equals(key, ignoreCase = true) }
                }
            }
            LibraryTab.GENRES -> tracks.filter { it.genre.equals(key, ignoreCase = true) }
            LibraryTab.FOLDERS -> tracks.filter { it.folderName.equals(key, ignoreCase = true) }
            else -> emptyList()
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Smart Mixes on Home: Random, Recently Added, Most Played, and Forgotten Favorites.
     * Computed entirely on Dispatchers.Default.
     */
    val quickMixes: StateFlow<List<QuickMixCardModel>> = combine(
        allTracks,
        recentlyPlayed,
        mostPlayed,
        favoriteTracks
    ) { tracks, _, most, favs ->
        if (tracks.isEmpty()) return@combine emptyList()
        val now = System.currentTimeMillis()
        val recentlyAdded = tracks.sortedByDescending { it.addedAt }.take(12)
        val randomMix = tracks.shuffled().take(12)
        val mostPlayedMix = most.ifEmpty { tracks.sortedByDescending { it.playCount }.take(8) }
        val forgottenFavorites = (favs.ifEmpty { tracks })
            .sortedBy { if (it.lastPlayedAt == 0L) Long.MIN_VALUE else it.lastPlayedAt }
            .take(8)
        val forgottenLabel = if (favs.isNotEmpty()) {
            val oldest = forgottenFavorites.firstOrNull()?.lastPlayedAt ?: 0L
            if (oldest > 0L && now - oldest > 3_600_000L) "Rediscover saved gems" else "Your hearted rotation"
        } else {
            "Unplayed & sleeper studio cuts"
        }

        buildList {
            add(
                QuickMixCardModel(
                    id = "mix_random",
                    title = "Random Mix",
                    subtitle = "Instant shuffled discovery",
                    badge = "SHUFFLE · ${randomMix.size}",
                    tracks = randomMix
                )
            )
            add(
                QuickMixCardModel(
                    id = "mix_recently_added",
                    title = "Recently Added",
                    subtitle = "Newest imports & studio masters",
                    badge = "NEW · ${recentlyAdded.size}",
                    tracks = recentlyAdded
                )
            )
            add(
                QuickMixCardModel(
                    id = "mix_most_played",
                    title = "Most Played",
                    subtitle = "Top spun tracks by play count",
                    badge = "TOP · ${mostPlayedMix.size}",
                    tracks = mostPlayedMix
                )
            )
            add(
                QuickMixCardModel(
                    id = "mix_forgotten_favorites",
                    title = "Forgotten Favorites",
                    subtitle = forgottenLabel,
                    badge = "GEMS · ${forgottenFavorites.size}",
                    tracks = forgottenFavorites
                )
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var activeQueueTracks: MutableList<TrackEntity> = mutableListOf()
    private var hasRestoredControllerQueue = false
    private var pendingRestoredIndex = 0
    private var pendingRestoredPositionMs = 0L
    private var lastPersistedPosWallMs = 0L
    private var lastPersistedPosValueMs = -1L

    // Phase 4 & 6: ReplayGain cache, lifecycle-aware polling & debounced persistence jobs
    private val replayGainCache = ConcurrentHashMap<Long, ReplayGainTags>()
    private var positionTickerJob: Job? = null
    private var waveformDecayJob: Job? = null
    private var seekPersistJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var sleepTimerDeadlineElapsedMs: Long = 0L
    private var isInCrossfadeOut = false

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            val cur = _playbackState.value
            if (cur.isPlaying != isPlaying) {
                _playbackState.value = cur.copy(isPlaying = isPlaying)
            }
            if (isPlaying) {
                val activeId = cur.currentTrack?.id?.toString()
                PerfTracer.markAudioStarted(activeId)
            } else {
                persistQueueSnapshotAsync()
            }
            refreshPositionTickerState()
            pushWidgetUpdate(_playbackState.value.currentTrack, isPlaying)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val controller = mediaController
            if (_playbackState.value.sleepTimerEndOfTrack && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                cancelSleepTimer(silent = true)
                controller?.pause()
                volumeController.resetImmediate(controller)
                emitSnackbar("Sleep timer finished — paused after track")
            }

            val idx = controller?.currentMediaItemIndex ?: -1
            val matched = activeQueueTracks.getOrNull(idx)
                ?: rawAllTracks.value.find { track ->
                    val mid = mediaItem?.mediaId
                    track.id.toString() == mid ||
                        (!track.remoteVideoId.isNullOrBlank() && "yt:${track.remoteVideoId}" == mid)
                }
            if (matched != null) {
                onActiveTrackChanged(matched, idx.coerceAtLeast(0))
            }

            val settings = appSettings.value
            val shouldFadeIn = settings.crossfadeDurationSec > 0 &&
                (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || !settings.crossfadeAutoAdvanceOnly)
            if (shouldFadeIn && controller != null && controller.playWhenReady) {
                isInCrossfadeOut = false
                volumeController.setCrossfadeOutGain(controller, 1f)
                val fadeInMs = (settings.crossfadeDurationSec * 500L).coerceIn(300L, 6000L)
                volumeController.rampDiscreteGain(
                    player = controller,
                    fromGain = 0.05f,
                    targetGain = 1.0f,
                    durationMs = fadeInMs
                )
            } else if (isInCrossfadeOut && controller != null) {
                isInCrossfadeOut = false
                volumeController.setCrossfadeOutGain(controller, 1f)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val controller = mediaController ?: return
            val dur = controller.duration.takeIf { it > 0 }
                ?: _playbackState.value.currentTrack?.durationMs
                ?: 0L
            if (_playbackState.value.durationMs != dur) {
                _playbackState.value = _playbackState.value.copy(durationMs = dur)
            }
            _playbackPositionMs.value = controller.currentPosition.coerceAtLeast(0L)
            if (playbackState == Player.STATE_READY && controller.isPlaying) {
                PerfTracer.markAudioStarted(_playbackState.value.currentTrack?.id?.toString())
            }
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            if (_playbackState.value.shuffleEnabled != shuffleModeEnabled) {
                _playbackState.value = _playbackState.value.copy(shuffleEnabled = shuffleModeEnabled)
                persistPlaybackPrefs()
            }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            if (_playbackState.value.repeatMode != repeatMode) {
                _playbackState.value = _playbackState.value.copy(repeatMode = repeatMode)
                persistPlaybackPrefs()
            }
        }
    }

    init {
        KsMusicPlaybackService.onPlaybackErrorMessage = { message ->
            emitSnackbar(message)
        }
    }

    /**
     * Triggered right after the first Compose frame renders so demo track synthesis,
     * Room warm-up, DataStore reads, and MediaController binding never block cold start.
     */
    fun onFirstFrameDrawn() {
        if (!deferredInitStarted.compareAndSet(false, true)) return
        PerfTracer.markLibraryLoadStart()
        initializeController()
        initializeLibraryAndRestoreQueue()
    }

    /**
     * Lifecycle hook wired from MainActivity ON_START / ON_STOP.
     * Halts UI position polling and waveform decay when backgrounded, and checkpoints position.
     */
    fun setAppForeground(inForeground: Boolean) {
        if (_isAppInForeground.value == inForeground) return
        _isAppInForeground.value = inForeground
        if (!inForeground) {
            // Checkpoint current playback position once when entering background
            val controller = mediaController
            if (controller != null && activeQueueTracks.isNotEmpty()) {
                val idx = controller.currentMediaItemIndex.coerceAtLeast(0)
                val pos = controller.currentPosition.coerceAtLeast(0L)
                _playbackPositionMs.value = pos
                persistPositionThrottled(idx, pos, force = true)
            }
        } else {
            // Immediately sync UI position when returning to foreground
            mediaController?.let { controller ->
                _playbackPositionMs.value = controller.currentPosition.coerceAtLeast(0L)
            }
        }
        refreshPositionTickerState()
    }

    private fun initializeController() {
        val app = getApplication<Application>()
        val token = SessionToken(app, ComponentName(app, KsMusicPlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        controllerFuture = future
        future.addListener(
            {
                try {
                    val controller = future.get()
                    mediaController = controller
                    controller.addListener(playerListener)
                    viewModelScope.launch {
                        val saved = withContext(Dispatchers.IO) {
                            repository.settingsStore.settingsFlow.first()
                        }
                        controller.shuffleModeEnabled = saved.shuffleEnabled
                        controller.repeatMode = when (saved.repeatMode) {
                            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ONE
                            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_OFF
                            else -> Player.REPEAT_MODE_ALL
                        }
                        controller.playbackParameters = PlaybackParameters(
                            saved.playbackSpeed.coerceIn(0.5f, 2.0f),
                            saved.playbackPitch.coerceIn(0.5f, 2.0f)
                        )
                        sendSkipSilenceCommand(controller, saved.skipSilenceEnabled)
                        _playbackState.value = _playbackState.value.copy(
                            shuffleEnabled = controller.shuffleModeEnabled,
                            repeatMode = controller.repeatMode,
                            isPlaying = controller.isPlaying
                        )
                        tryPrepareRestoredQueueIntoController(controller)
                        refreshPositionTickerState()
                    }
                } catch (_: Exception) {
                }
            },
            ContextCompat.getMainExecutor(app)
        )
    }

    private fun initializeLibraryAndRestoreQueue() {
        viewModelScope.launch {
            repository.seedDemoTracksAndStartSynthesis(viewModelScope)
            val savedPrefs = withContext(Dispatchers.IO) {
                repository.settingsStore.settingsFlow.first()
            }
            val tracks = repository.allTracks.first { it.isNotEmpty() }
            PerfTracer.markLibraryLoaded(tracks.size)
            val savedQueue = repository.loadPersistedQueue()

            val restoredQueue = if (savedQueue.isNotEmpty()) savedQueue else tracks
            val restoredIndex = if (savedQueue.isNotEmpty()) {
                savedPrefs.queueIndex.coerceIn(0, restoredQueue.lastIndex)
            } else {
                restoredQueue.indexOfFirst { it.id == savedPrefs.lastTrackId }.coerceAtLeast(0)
            }
            val restoredTrack = restoredQueue.getOrNull(restoredIndex) ?: tracks.first()
            val restoredPos = savedPrefs.queuePositionMs.coerceIn(0L, restoredTrack.durationMs)

            if (_playbackState.value.currentTrack == null) {
                activeQueueTracks = restoredQueue.toMutableList()
                pendingRestoredIndex = restoredIndex
                pendingRestoredPositionMs = restoredPos
                _playbackPositionMs.value = restoredPos
                _playbackState.value = _playbackState.value.copy(
                    currentTrack = restoredTrack,
                    queue = restoredQueue,
                    currentQueueIndex = restoredIndex,
                    durationMs = restoredTrack.durationMs,
                    isPlaying = false
                )
                extractDynamicLighting(restoredTrack)
                mediaController?.let { tryPrepareRestoredQueueIntoController(it) }
            }
        }
    }

    private suspend fun tryPrepareRestoredQueueIntoController(controller: MediaController) {
        if (hasRestoredControllerQueue || activeQueueTracks.isEmpty()) return
        if (controller.mediaItemCount > 0) {
            hasRestoredControllerQueue = true
            return
        }
        hasRestoredControllerQueue = true
        val targetTrack = activeQueueTracks.getOrNull(pendingRestoredIndex) ?: return
        repository.ensureTrackPlayable(targetTrack)
        val mediaItems = withContext(Dispatchers.IO) {
            activeQueueTracks.mapIndexed { idx, t ->
                buildMediaItem(t, includeArtworkBytes = idx == pendingRestoredIndex)
            }
        }
        controller.setMediaItems(mediaItems, pendingRestoredIndex, pendingRestoredPositionMs)
        controller.prepare()
        controller.pause() // Restore paused per spec
    }

    /**
     * Starts or stops the lifecycle-aware ~10Hz position poller.
     * - Runs at ~10Hz (100ms) ONLY while visible AND playing.
     * - Runs at a low-power 250ms background cadence ONLY if playing with crossfade or end-of-track sleep active.
     * - Completely STOPS when paused or backgrounded without active audio fades (zero idle wakeups).
     */
    private fun refreshPositionTickerState() {
        val isPlaying = _playbackState.value.isPlaying
        val isForeground = _isAppInForeground.value
        val needsBgAudioFade = isPlaying && (
            appSettings.value.crossfadeDurationSec > 0 || _playbackState.value.sleepTimerEndOfTrack
        )

        if (isPlaying && (isForeground || needsBgAudioFade)) {
            waveformDecayJob?.cancel()
            waveformDecayJob = null
            if (positionTickerJob?.isActive != true) {
                positionTickerJob = viewModelScope.launch {
                    while (isActive) {
                        val controller = mediaController
                        if (controller == null || !controller.isPlaying) break
                        val fg = _isAppInForeground.value
                        val pos = controller.currentPosition.coerceAtLeast(0L)
                        val dur = controller.duration.takeIf { it > 0L }
                            ?: _playbackState.value.currentTrack?.durationMs
                            ?: 0L

                        if (fg) {
                            _playbackPositionMs.value = pos
                            val curState = _playbackState.value
                            val cIdx = controller.currentMediaItemIndex.coerceAtLeast(0)
                            if (curState.durationMs != dur || curState.currentQueueIndex != cIdx) {
                                _playbackState.value = curState.copy(
                                    durationMs = dur,
                                    currentQueueIndex = cIdx
                                )
                            }
                        }

                        // Persist queue position at most every 5 seconds while playing
                        persistPositionThrottled(
                            controller.currentMediaItemIndex.coerceAtLeast(0),
                            pos,
                            force = false
                        )

                        // Drive crossfade-out & end-of-track sleep fade via single PlayerVolumeController
                        val remainingMs = (dur - pos).coerceAtLeast(0L)
                        val settings = appSettings.value
                        val sleepEndOfTrack = _playbackState.value.sleepTimerEndOfTrack

                        if (sleepEndOfTrack && dur > 11_000L && remainingMs <= 10_000L) {
                            val fadeFactor = (remainingMs / 10_000f).coerceIn(0.02f, 1f)
                            volumeController.setSleepFadeGain(controller, fadeFactor)
                        } else if (settings.crossfadeDurationSec > 0 &&
                            controller.hasNextMediaItem() &&
                            dur > settings.crossfadeDurationSec * 1000L + 1500L
                        ) {
                            val fadeOutMs = (settings.crossfadeDurationSec * 500L).coerceIn(300L, 6000L)
                            if (remainingMs in 1L..fadeOutMs) {
                                isInCrossfadeOut = true
                                val frac = (remainingMs.toFloat() / fadeOutMs.toFloat()).coerceIn(0.05f, 1f)
                                volumeController.setCrossfadeOutGain(controller, frac)
                            } else if (isInCrossfadeOut) {
                                isInCrossfadeOut = false
                                volumeController.setCrossfadeOutGain(controller, 1f)
                            }
                        } else if (isInCrossfadeOut) {
                            isInCrossfadeOut = false
                            volumeController.setCrossfadeOutGain(controller, 1f)
                        }

                        delay(if (fg) 100L else 250L)
                    }
                }
            }
        } else {
            positionTickerJob?.cancel()
            positionTickerJob = null
            // When paused in foreground, smoothly settle waveform bars over <= 24 ticks then STOP
            if (!isPlaying && isForeground && waveformDecayJob?.isActive != true) {
                waveformDecayJob = viewModelScope.launch {
                    repeat(24) {
                        if (!StudioDspBridge.decayWaveformWhenPaused()) return@launch
                        delay(50L)
                    }
                }
            } else if (!isForeground) {
                waveformDecayJob?.cancel()
                waveformDecayJob = null
            }
        }
    }

    private fun persistPositionThrottled(queueIndex: Int, positionMs: Long, force: Boolean) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && (now - lastPersistedPosWallMs < 5000L || kotlin.math.abs(positionMs - lastPersistedPosValueMs) < 1000L)) {
            return
        }
        lastPersistedPosWallMs = now
        lastPersistedPosValueMs = positionMs
        viewModelScope.launch(Dispatchers.IO) {
            repository.settingsStore.saveQueuePosition(queueIndex, positionMs)
        }
    }

    // --- Navigation & Library Filters ---

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun updateSortOption(option: LibrarySortOption) {
        _sortOption.value = option
    }

    fun selectLibraryTab(tab: LibraryTab) {
        _selectedLibraryTab.value = tab
        _selectedLibraryDetailFilter.value = null
    }

    fun openLibraryDetail(tab: LibraryTab, key: String) {
        _selectedLibraryTab.value = tab
        _selectedLibraryDetailFilter.value = tab to key
    }

    fun clearLibraryDetail() {
        _selectedLibraryDetailFilter.value = null
    }

    private fun parseSeparators(raw: String): List<String> {
        return raw.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf("feat.", "ft.", "&", ";", "/") }
    }

    fun splitArtists(
        artistField: String,
        separators: List<String> = appSettings.value.parsedArtistSeparators
    ): List<String> {
        if (artistField.isBlank()) return listOf("Unknown Artist")
        val key = separators.joinToString("\u0001")
        val regex = if (key == cachedSeparatorsKey && cachedSeparatorsRegex != null) {
            cachedSeparatorsRegex
        } else {
            val regexParts = separators
                .filter { it.isNotBlank() }
                .map { sep ->
                    val escaped = Regex.escape(sep)
                    if (sep.all { it.isLetter() || it == '.' }) "\\s+$escaped\\s+" else "\\s*$escaped\\s*"
                }
            if (regexParts.isEmpty()) null
            else Regex(regexParts.joinToString("|"), RegexOption.IGNORE_CASE).also {
                cachedSeparatorsKey = key
                cachedSeparatorsRegex = it
            }
        } ?: return listOf(artistField.trim())

        return artistField.split(regex)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .ifEmpty { listOf(artistField.trim()) }
    }

    private fun computeLibraryGroupsForTab(
        tab: LibraryTab,
        tracks: List<TrackEntity>,
        separatorsRaw: String
    ): List<LibraryGroupItem> {
        return when (tab) {
            LibraryTab.ALBUMS -> tracks
                .groupBy { it.album.ifBlank { "Unknown Album" } }
                .entries
                .sortedBy { it.key.lowercase() }
                .map { (album, list) ->
                    val artist = list.firstOrNull()?.artist ?: "Various Artists"
                    LibraryGroupItem(
                        key = album,
                        title = album,
                        subtitle = "$artist · ${list.size} track${if (list.size == 1) "" else "s"}",
                        tracks = list,
                        coverTrack = list.firstOrNull(),
                        totalDurationMs = list.sumOf { it.durationMs }
                    )
                }
            LibraryTab.ARTISTS -> {
                val seps = parseSeparators(separatorsRaw)
                val map = LinkedHashMap<String, MutableList<TrackEntity>>()
                for (track in tracks) {
                    for (artistName in splitArtists(track.artist, seps)) {
                        map.getOrPut(artistName) { mutableListOf() }.add(track)
                    }
                }
                map.entries
                    .sortedBy { it.key.lowercase() }
                    .map { (artist, list) ->
                        val albumCount = list.map { it.album }.distinct().size
                        LibraryGroupItem(
                            key = artist,
                            title = artist,
                            subtitle = "${list.size} track${if (list.size == 1) "" else "s"} · $albumCount album${if (albumCount == 1) "" else "s"}",
                            tracks = list,
                            coverTrack = list.firstOrNull(),
                            totalDurationMs = list.sumOf { it.durationMs }
                        )
                    }
            }
            LibraryTab.GENRES -> tracks
                .groupBy { it.genre.ifBlank { "Uncategorized" } }
                .entries
                .sortedBy { it.key.lowercase() }
                .map { (genre, list) ->
                    LibraryGroupItem(
                        key = genre,
                        title = genre,
                        subtitle = "${list.size} track${if (list.size == 1) "" else "s"}",
                        tracks = list,
                        coverTrack = list.firstOrNull(),
                        totalDurationMs = list.sumOf { it.durationMs }
                    )
                }
            LibraryTab.FOLDERS -> tracks
                .groupBy { it.folderName.ifBlank { "Local Imports" } }
                .entries
                .sortedBy { it.key.lowercase() }
                .map { (folder, list) ->
                    LibraryGroupItem(
                        key = folder,
                        title = folder,
                        subtitle = "${list.size} audio file${if (list.size == 1) "" else "s"}",
                        tracks = list,
                        coverTrack = list.firstOrNull(),
                        totalDurationMs = list.sumOf { it.durationMs }
                    )
                }
            else -> emptyList()
        }
    }

    // --- Playback & Media3 Queue APIs ---

    fun playTrack(track: TrackEntity, customQueue: List<TrackEntity>? = null) {
        PerfTracer.markTrackTap(track.id.toString(), track.title)
        viewModelScope.launch {
            val queue = (customQueue?.takeIf { it.isNotEmpty() } ?: allTracks.value.ifEmpty { listOf(track) })
            val startIndex = queue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)

            val ready = repository.ensureTrackPlayable(track)
            if (!ready) {
                emitSnackbar("Unable to open audio file.")
                return@launch
            }
            queue.filter { it.isDemo && it.id != track.id }.forEach { other ->
                launch { repository.ensureTrackPlayable(other) }
            }

            activeQueueTracks = queue.toMutableList()
            hasRestoredControllerQueue = true
            _playbackPositionMs.value = 0L
            onActiveTrackChanged(track, startIndex)

            val controller = mediaController
            if (controller != null) {
                // Only decode notification artwork bitmap for the active track so queue build is instant
                val mediaItems = withContext(Dispatchers.IO) {
                    queue.mapIndexed { idx, t ->
                        buildMediaItem(t, includeArtworkBytes = idx == startIndex)
                    }
                }
                volumeController.resetImmediate(controller)
                controller.setMediaItems(mediaItems, startIndex, 0L)
                controller.prepare()
                controller.play()
                persistQueueSnapshotAsync()
            } else {
                emitSnackbar("Connecting audio engine… tap Play again.")
            }
        }
    }

    fun playNext(track: TrackEntity) {
        viewModelScope.launch {
            val ready = repository.ensureTrackPlayable(track)
            if (!ready) {
                emitSnackbar("Unable to queue audio file.")
                return@launch
            }
            val controller = mediaController
            if (activeQueueTracks.isEmpty() || controller == null || controller.mediaItemCount == 0) {
                playTrack(track, listOf(track))
                return@launch
            }
            val insertIdx = (controller.currentMediaItemIndex + 1).coerceIn(0, activeQueueTracks.size)
            val mediaItem = withContext(Dispatchers.IO) { buildMediaItem(track, includeArtworkBytes = false) }
            controller.addMediaItem(insertIdx, mediaItem)
            activeQueueTracks.add(insertIdx, track)
            syncQueueStateFromList(controller.currentMediaItemIndex)
            persistQueueSnapshotAsync()
            emitSnackbar("Playing \"${track.title}\" next")
        }
    }

    fun addToQueue(track: TrackEntity) {
        viewModelScope.launch {
            val ready = repository.ensureTrackPlayable(track)
            if (!ready) {
                emitSnackbar("Unable to queue audio file.")
                return@launch
            }
            val controller = mediaController
            if (activeQueueTracks.isEmpty() || controller == null || controller.mediaItemCount == 0) {
                playTrack(track, listOf(track))
                return@launch
            }
            val mediaItem = withContext(Dispatchers.IO) { buildMediaItem(track, includeArtworkBytes = false) }
            controller.addMediaItem(mediaItem)
            activeQueueTracks.add(track)
            syncQueueStateFromList(controller.currentMediaItemIndex)
            persistQueueSnapshotAsync()
            emitSnackbar("Added \"${track.title}\" to queue")
        }
    }

    fun jumpToQueueIndex(index: Int) {
        val controller = mediaController ?: return
        if (index !in activeQueueTracks.indices) return
        viewModelScope.launch {
            val track = activeQueueTracks[index]
            PerfTracer.markTrackTap(track.id.toString(), track.title)
            repository.ensureTrackPlayable(track)
            volumeController.resetImmediate(controller)
            _playbackPositionMs.value = 0L
            controller.seekTo(index, 0L)
            controller.play()
            onActiveTrackChanged(track, index)
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        if (fromIndex == toIndex) return
        if (fromIndex !in activeQueueTracks.indices || toIndex !in activeQueueTracks.indices) return
        val controller = mediaController
        val moved = activeQueueTracks.removeAt(fromIndex)
        activeQueueTracks.add(toIndex, moved)
        if (controller != null && fromIndex < controller.mediaItemCount && toIndex < controller.mediaItemCount) {
            controller.moveMediaItem(fromIndex, toIndex)
        }
        val currentIdx = controller?.currentMediaItemIndex?.coerceIn(0, activeQueueTracks.lastIndex)
            ?: _playbackState.value.currentQueueIndex
        syncQueueStateFromList(currentIdx)
        persistQueueSnapshotAsync()
    }

    fun removeQueueItem(index: Int) {
        if (index !in activeQueueTracks.indices) return
        val controller = mediaController
        val removed = activeQueueTracks.removeAt(index)
        if (controller != null && index < controller.mediaItemCount) {
            controller.removeMediaItem(index)
        }
        val currentIdx = controller?.currentMediaItemIndex
            ?.coerceIn(0, (activeQueueTracks.size - 1).coerceAtLeast(0)) ?: 0
        syncQueueStateFromList(currentIdx)
        persistQueueSnapshotAsync()

        _snackbarEvents.tryEmit(
            UiSnackbarEvent(
                message = "Removed \"${removed.title}\" from queue",
                actionLabel = "Undo",
                onAction = {
                    viewModelScope.launch {
                        val restoreIdx = index.coerceIn(0, activeQueueTracks.size)
                        val item = withContext(Dispatchers.IO) { buildMediaItem(removed, includeArtworkBytes = false) }
                        activeQueueTracks.add(restoreIdx, removed)
                        mediaController?.addMediaItem(restoreIdx, item)
                        val cur = mediaController?.currentMediaItemIndex?.coerceAtLeast(0) ?: 0
                        syncQueueStateFromList(cur)
                        persistQueueSnapshotAsync()
                    }
                }
            )
        )
    }

    fun shuffleQueueKeepCurrentOnTop() {
        val controller = mediaController ?: return
        if (activeQueueTracks.size <= 1) return
        val curIdx = controller.currentMediaItemIndex.coerceIn(0, activeQueueTracks.lastIndex)

        if (curIdx > 0) {
            val current = activeQueueTracks.removeAt(curIdx)
            activeQueueTracks.add(0, current)
            controller.moveMediaItem(curIdx, 0)
        }

        val n = activeQueueTracks.size
        for (i in n - 1 downTo 2) {
            val j = (1..i).random()
            if (i != j) {
                val itemI = activeQueueTracks[i]
                val itemJ = activeQueueTracks[j]
                activeQueueTracks[i] = itemJ
                activeQueueTracks[j] = itemI
                controller.moveMediaItem(i, j)
                controller.moveMediaItem(j + 1, i)
            }
        }
        syncQueueStateFromList(0)
        persistQueueSnapshotAsync()
        emitSnackbar("Shuffled upcoming queue")
    }

    fun clearUpcomingQueue() {
        val controller = mediaController ?: return
        if (activeQueueTracks.isEmpty()) return
        val curIdx = controller.currentMediaItemIndex.coerceIn(0, activeQueueTracks.lastIndex)
        val removedSnapshot = activeQueueTracks.drop(curIdx + 1)
        if (removedSnapshot.isEmpty()) {
            emitSnackbar("No upcoming tracks to clear")
            return
        }
        val keepCount = curIdx + 1
        while (activeQueueTracks.size > keepCount) {
            activeQueueTracks.removeAt(activeQueueTracks.lastIndex)
        }
        if (controller.mediaItemCount > keepCount) {
            controller.removeMediaItems(keepCount, controller.mediaItemCount)
        }
        syncQueueStateFromList(curIdx)
        persistQueueSnapshotAsync()
        _snackbarEvents.tryEmit(
            UiSnackbarEvent(
                message = "Cleared ${removedSnapshot.size} upcoming tracks",
                actionLabel = "Undo",
                onAction = {
                    viewModelScope.launch {
                        val items = withContext(Dispatchers.IO) {
                            removedSnapshot.map { buildMediaItem(it, includeArtworkBytes = false) }
                        }
                        activeQueueTracks.addAll(removedSnapshot)
                        mediaController?.addMediaItems(items)
                        syncQueueStateFromList(mediaController?.currentMediaItemIndex ?: curIdx)
                        persistQueueSnapshotAsync()
                    }
                }
            )
        )
    }

    fun togglePlayPause() {
        val controller = mediaController
        val currentTrack = _playbackState.value.currentTrack
        if (controller == null) return

        if (controller.mediaItemCount == 0 && currentTrack != null) {
            playTrack(currentTrack, activeQueueTracks.ifEmpty { allTracks.value })
            return
        }

        if (controller.isPlaying) {
            // 150ms click-free fade-out before pausing via consolidated PlayerVolumeController
            volumeController.rampDiscreteGain(
                player = controller,
                targetGain = 0f,
                durationMs = 150L,
                onComplete = {
                    controller.pause()
                    volumeController.resetImmediate(controller)
                }
            )
        } else {
            if (controller.playbackState == Player.STATE_ENDED) {
                controller.seekTo(0L)
            }
            // 150ms click-free fade-in on resume
            volumeController.rampDiscreteGain(
                player = controller,
                fromGain = 0.02f,
                targetGain = 1f,
                durationMs = 150L
            )
            controller.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val controller = mediaController
        val clamped = positionMs.coerceIn(0L, _playbackState.value.durationMs.coerceAtLeast(1L))
        _playbackPositionMs.value = clamped
        controller?.seekTo(clamped)
        // Debounce DataStore write on seek so rapid scrubbing doesn't hammer disk
        seekPersistJob?.cancel()
        seekPersistJob = viewModelScope.launch {
            delay(500L)
            persistPositionThrottled(_playbackState.value.currentQueueIndex, clamped, force = true)
        }
    }

    fun seekByDelta(deltaMs: Long) {
        val target = (_playbackPositionMs.value + deltaMs)
            .coerceIn(0L, _playbackState.value.durationMs.coerceAtLeast(1L))
        seekTo(target)
    }

    fun skipNext() {
        val controller = mediaController ?: return
        if (controller.mediaItemCount == 0) {
            val tracks = allTracks.value
            if (tracks.isNotEmpty()) playTrack(tracks.first(), tracks)
            return
        }
        val settings = appSettings.value
        val useManualFade = settings.crossfadeDurationSec > 0 && !settings.crossfadeAutoAdvanceOnly && controller.isPlaying
        val doSkip = {
            if (controller.hasNextMediaItem()) {
                controller.seekToNextMediaItem()
            } else if (controller.mediaItemCount > 0) {
                controller.seekTo(0, 0L)
            }
            controller.play()
        }
        if (useManualFade) {
            val fadeMs = (settings.crossfadeDurationSec * 250L).coerceIn(180L, 1200L)
            volumeController.rampDiscreteGain(
                player = controller,
                targetGain = 0.05f,
                durationMs = fadeMs,
                onComplete = { doSkip() }
            )
        } else {
            volumeController.resetImmediate(controller)
            doSkip()
        }
    }

    fun skipPrevious() {
        val controller = mediaController ?: return
        if (controller.currentPosition > 3500L) {
            controller.seekTo(0L)
            _playbackPositionMs.value = 0L
            controller.play()
            return
        }
        val settings = appSettings.value
        val useManualFade = settings.crossfadeDurationSec > 0 && !settings.crossfadeAutoAdvanceOnly && controller.isPlaying
        val doPrev = {
            if (controller.hasPreviousMediaItem()) {
                controller.seekToPreviousMediaItem()
            } else if (controller.mediaItemCount > 0) {
                controller.seekTo(controller.mediaItemCount - 1, 0L)
            }
            controller.play()
        }
        if (useManualFade) {
            val fadeMs = (settings.crossfadeDurationSec * 250L).coerceIn(180L, 1200L)
            volumeController.rampDiscreteGain(
                player = controller,
                targetGain = 0.05f,
                durationMs = fadeMs,
                onComplete = { doPrev() }
            )
        } else {
            volumeController.resetImmediate(controller)
            doPrev()
        }
    }

    fun toggleShuffle() {
        val controller = mediaController ?: return
        val next = !controller.shuffleModeEnabled
        controller.shuffleModeEnabled = next
        _playbackState.value = _playbackState.value.copy(shuffleEnabled = next)
        persistPlaybackPrefs()
    }

    fun cycleRepeatMode() {
        val controller = mediaController ?: return
        val next = when (controller.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        controller.repeatMode = next
        _playbackState.value = _playbackState.value.copy(repeatMode = next)
        persistPlaybackPrefs()
    }

    // --- Favorites & Playlists ---

    fun toggleFavorite(track: TrackEntity) {
        val nextFav = !track.isFavorite
        viewModelScope.launch {
            repository.setTrackFavorite(track.id, nextFav)
            val updatedQueue = activeQueueTracks.map {
                if (it.id == track.id) it.copy(isFavorite = nextFav) else it
            }
            activeQueueTracks = updatedQueue.toMutableList()
            val cur = _playbackState.value.currentTrack
            _playbackState.value = _playbackState.value.copy(
                currentTrack = if (cur?.id == track.id) cur.copy(isFavorite = nextFav) else cur,
                queue = updatedQueue
            )
            emitSnackbar(if (nextFav) "Added to Favorites" else "Removed from Favorites")
        }
    }

    fun createPlaylist(name: String, tracks: List<TrackEntity> = emptyList()) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            repository.createPlaylist(trimmed, tracks.map { it.id })
            emitSnackbar("Created playlist \"$trimmed\"")
        }
    }

    fun saveQueueAsPlaylist(name: String) {
        createPlaylist(name, activeQueueTracks.toList())
    }

    fun renamePlaylist(playlistId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            repository.renamePlaylist(playlistId, trimmed)
            emitSnackbar("Renamed playlist to \"$trimmed\"")
        }
    }

    fun deletePlaylist(playlist: PlaylistEntity) {
        viewModelScope.launch {
            repository.deletePlaylist(playlist.id)
            emitSnackbar("Deleted playlist \"${playlist.name}\"")
        }
    }

    fun addTrackToPlaylist(playlistId: Long, track: TrackEntity) {
        viewModelScope.launch {
            val added = repository.addTrackToPlaylist(playlistId, track.id)
            emitSnackbar(if (added) "Added \"${track.title}\" to playlist" else "\"${track.title}\" is already in that playlist")
        }
    }

    fun removeTrackFromPlaylist(playlistId: Long, track: TrackEntity) {
        viewModelScope.launch {
            repository.removeTrackFromPlaylist(playlistId, track.id)
            emitSnackbar("Removed \"${track.title}\" from playlist")
        }
    }

    fun reorderPlaylistTracks(playlistId: Long, orderedTracks: List<TrackEntity>) {
        viewModelScope.launch {
            repository.reorderPlaylistTracks(playlistId, orderedTracks.map { it.id })
        }
    }

    // --- Settings Updates ---

    fun setOnlineLyricsEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.settingsStore.setOnlineLyricsEnabled(enabled) }
    }

    fun setLyricsOverlayEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.settingsStore.setLyricsOverlayEnabled(enabled) }
    }

    fun setMinTrackDurationSec(seconds: Int) {
        viewModelScope.launch { repository.settingsStore.setMinTrackDurationSec(seconds) }
    }

    fun setArtistSeparators(separatorsRaw: String) {
        viewModelScope.launch { repository.settingsStore.setArtistSeparators(separatorsRaw) }
    }

    fun setReduceEffects(enabled: Boolean) {
        viewModelScope.launch { repository.settingsStore.setReduceEffects(enabled) }
    }

    // --- Phase 5: Opt-in YouTube Music Settings & Remote Track Actions ---

    fun setYoutubeMusicEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.settingsStore.setYoutubeMusicEnabled(enabled)
            if (!enabled && _selectedLibraryTab.value == LibraryTab.YT_MUSIC) {
                _selectedLibraryTab.value = LibraryTab.TRACKS
            }
        }
    }

    fun acceptYoutubeMusicDisclaimerAndEnable() {
        viewModelScope.launch {
            repository.settingsStore.setYoutubeMusicDisclaimerAccepted(true)
            repository.settingsStore.setYoutubeMusicEnabled(true)
        }
    }

    fun playRemoteSong(song: com.example.ytmusic.YtSongResult, songList: List<com.example.ytmusic.YtSongResult>) {
        viewModelScope.launch {
            val savedTarget = repository.upsertRemoteTrack(song)
            val queueTracks = if (songList.size > 1) {
                songList.take(25).map { item ->
                    if (item.videoId == song.videoId) savedTarget else repository.upsertRemoteTrack(item)
                }
            } else {
                listOf(savedTarget)
            }
            playTrack(savedTarget, queueTracks)
        }
    }

    fun playNextRemoteSong(song: com.example.ytmusic.YtSongResult) {
        viewModelScope.launch {
            val saved = repository.upsertRemoteTrack(song)
            playNext(saved)
        }
    }

    fun addRemoteSongToQueue(song: com.example.ytmusic.YtSongResult) {
        viewModelScope.launch {
            val saved = repository.upsertRemoteTrack(song)
            addToQueue(saved)
        }
    }

    fun saveRemoteSongToLibrary(song: com.example.ytmusic.YtSongResult) {
        viewModelScope.launch {
            val saved = repository.upsertRemoteTrack(song)
            val label = if (saved.isRemote) "Saved \"${saved.title}\" to Library (YT)" else "\"${saved.title}\" is already downloaded locally"
            emitSnackbar(label)
        }
    }

    fun addRemoteSongToPlaylist(playlistId: Long, song: com.example.ytmusic.YtSongResult) {
        viewModelScope.launch {
            val saved = repository.upsertRemoteTrack(song)
            addTrackToPlaylist(playlistId, saved)
        }
    }

    fun createPlaylistWithRemoteSong(name: String, song: com.example.ytmusic.YtSongResult) {
        viewModelScope.launch {
            val saved = repository.upsertRemoteTrack(song)
            createPlaylist(name, listOf(saved))
        }
    }

    fun onRemoteTrackDownloaded(localTrack: TrackEntity) {
        viewModelScope.launch {
            repository.resolvePendingBackupEntries()
            val updatedQueue = activeQueueTracks.map { item ->
                if (item.id == localTrack.id ||
                    (!localTrack.remoteVideoId.isNullOrBlank() && item.remoteVideoId == localTrack.remoteVideoId)
                ) {
                    localTrack
                } else {
                    item
                }
            }
            activeQueueTracks = updatedQueue.toMutableList()
            val cur = _playbackState.value.currentTrack
            val updatedCurrent = if (cur != null && (cur.id == localTrack.id ||
                    (!localTrack.remoteVideoId.isNullOrBlank() && cur.remoteVideoId == localTrack.remoteVideoId))
            ) {
                localTrack
            } else {
                cur
            }
            _playbackState.value = _playbackState.value.copy(
                currentTrack = updatedCurrent,
                queue = updatedQueue
            )
            emitSnackbar("Downloaded \"${localTrack.title}\" for offline playback")
        }
    }

    // --- Phase 4: Crossfade, ReplayGain, Speed/Pitch, Skip Silence & Sleep Timer ---

    fun setCrossfadeDurationSec(seconds: Int) {
        viewModelScope.launch {
            repository.settingsStore.setCrossfadeDurationSec(seconds)
            if (seconds == 0) {
                isInCrossfadeOut = false
                mediaController?.let { volumeController.setCrossfadeOutGain(it, 1f) }
            }
            refreshPositionTickerState()
        }
    }

    fun setCrossfadeAutoAdvanceOnly(autoOnly: Boolean) {
        viewModelScope.launch {
            repository.settingsStore.setCrossfadeAutoAdvanceOnly(autoOnly)
        }
    }

    fun setReplayGainMode(mode: ReplayGainMode) {
        viewModelScope.launch {
            repository.settingsStore.setReplayGainMode(mode)
            _playbackState.value.currentTrack?.let { applyReplayGainForTrack(it, mode) }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        val pitch = appSettings.value.playbackPitch.coerceIn(0.5f, 2.0f)
        mediaController?.playbackParameters = PlaybackParameters(clamped, pitch)
        viewModelScope.launch {
            repository.settingsStore.setPlaybackSpeedPitch(clamped, pitch)
        }
    }

    fun setPlaybackPitch(pitch: Float) {
        val clamped = pitch.coerceIn(0.5f, 2.0f)
        val speed = appSettings.value.playbackSpeed.coerceIn(0.5f, 2.0f)
        mediaController?.playbackParameters = PlaybackParameters(speed, clamped)
        viewModelScope.launch {
            repository.settingsStore.setPlaybackSpeedPitch(speed, clamped)
        }
    }

    fun resetSpeedAndPitch() {
        mediaController?.playbackParameters = PlaybackParameters(1.0f, 1.0f)
        viewModelScope.launch {
            repository.settingsStore.setPlaybackSpeedPitch(1.0f, 1.0f)
        }
        emitSnackbar("Reset playback speed & pitch to 1.0x")
    }

    fun setSkipSilenceEnabled(enabled: Boolean) {
        mediaController?.let { sendSkipSilenceCommand(it, enabled) }
        viewModelScope.launch {
            repository.settingsStore.setSkipSilenceEnabled(enabled)
        }
    }

    private fun sendSkipSilenceCommand(controller: MediaController, enabled: Boolean) {
        val args = Bundle().apply {
            putBoolean(KsMusicPlaybackService.EXTRA_SKIP_SILENCE_ENABLED, enabled)
        }
        runCatching {
            controller.sendCustomCommand(KsMusicPlaybackService.CMD_SET_SKIP_SILENCE, args)
        }
    }

    fun startSleepTimerMinutes(minutes: Int) {
        val safeMinutes = minutes.coerceIn(1, 180)
        sleepTimerJob?.cancel()
        val durationMs = safeMinutes * 60_000L
        sleepTimerDeadlineElapsedMs = System.currentTimeMillis() + durationMs
        _sleepTimerRemainingMs.value = durationMs
        _playbackState.value = _playbackState.value.copy(
            hasActiveSleepTimer = true,
            sleepTimerEndOfTrack = false
        )
        launchSleepTimerCountdown()
        emitSnackbar("Sleep timer set for $safeMinutes min")
    }

    fun startSleepTimerEndOfTrack() {
        sleepTimerJob?.cancel()
        _sleepTimerRemainingMs.value = null
        _playbackState.value = _playbackState.value.copy(
            hasActiveSleepTimer = false,
            sleepTimerEndOfTrack = true
        )
        refreshPositionTickerState()
        emitSnackbar("Sleep timer: pausing at end of current track")
    }

    fun extendSleepTimer(extraMinutes: Int = 10) {
        if (_playbackState.value.sleepTimerEndOfTrack) {
            startSleepTimerMinutes(extraMinutes)
            return
        }
        val currentRemaining = _sleepTimerRemainingMs.value ?: return
        val nextRemaining = currentRemaining + extraMinutes * 60_000L
        sleepTimerDeadlineElapsedMs = System.currentTimeMillis() + nextRemaining
        _sleepTimerRemainingMs.value = nextRemaining
        mediaController?.let { volumeController.setSleepFadeGain(it, 1f) }
        emitSnackbar("Extended sleep timer by +$extraMinutes min")
    }

    fun cancelSleepTimer(silent: Boolean = false) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        _sleepTimerRemainingMs.value = null
        _playbackState.value = _playbackState.value.copy(
            hasActiveSleepTimer = false,
            sleepTimerEndOfTrack = false
        )
        mediaController?.let { volumeController.setSleepFadeGain(it, 1f) }
        refreshPositionTickerState()
        if (!silent) {
            emitSnackbar("Sleep timer cancelled")
        }
    }

    private fun launchSleepTimerCountdown() {
        sleepTimerJob?.cancel()
        sleepTimerJob = viewModelScope.launch {
            while (isActive) {
                val remaining = (sleepTimerDeadlineElapsedMs - System.currentTimeMillis()).coerceAtLeast(0L)
                val fg = _isAppInForeground.value

                if (fg || remaining <= 10_000L) {
                    _sleepTimerRemainingMs.value = remaining
                }

                if (remaining <= 0L) {
                    val controller = mediaController
                    controller?.pause()
                    volumeController.resetImmediate(controller)
                    _sleepTimerRemainingMs.value = null
                    _playbackState.value = _playbackState.value.copy(
                        hasActiveSleepTimer = false,
                        sleepTimerEndOfTrack = false
                    )
                    emitSnackbar("Sleep timer finished — playback paused")
                    break
                }

                if (remaining <= 10_000L) {
                    mediaController?.let { ctrl ->
                        if (ctrl.isPlaying) {
                            val fadeFactor = (remaining / 10_000f).coerceIn(0.02f, 1f)
                            volumeController.setSleepFadeGain(ctrl, fadeFactor)
                        }
                    }
                    delay(200L)
                } else if (fg) {
                    // 1Hz UI countdown while app is visible
                    delay(1000L)
                } else {
                    // While backgrounded with >10s left, sleep directly until the 10s fade window
                    delay((remaining - 10_000L).coerceAtMost(30_000L).coerceAtLeast(1000L))
                }
            }
        }
    }

    private fun applyReplayGainForTrack(track: TrackEntity, mode: ReplayGainMode = appSettings.value.replayGainMode) {
        if (track.isRemote || com.example.ytmusic.YouTubeMusicExtractorService.isYtUri(track.contentUri)) {
            StudioDspBridge.publishReplayGainDb(0f)
            if (_playbackState.value.activeReplayGainDb != 0f) {
                _playbackState.value = _playbackState.value.copy(activeReplayGainDb = 0f)
            }
            return
        }
        viewModelScope.launch {
            if (mode == ReplayGainMode.OFF) {
                StudioDspBridge.publishReplayGainDb(0f)
                if (_playbackState.value.activeReplayGainDb != 0f) {
                    _playbackState.value = _playbackState.value.copy(activeReplayGainDb = 0f)
                }
                return@launch
            }
            val tags = replayGainCache[track.id] ?: withContext(Dispatchers.IO) {
                ReplayGainEngine.extractFromUri(getApplication(), track.contentUri)
            }.also { replayGainCache[track.id] = it }

            val gainDb = tags.resolveGainDb(mode)
            StudioDspBridge.publishReplayGainDb(gainDb)
            if (_playbackState.value.activeReplayGainDb != gainDb) {
                _playbackState.value = _playbackState.value.copy(activeReplayGainDb = gainDb)
            }
        }
    }

    // --- SAF Import & Delete ---

    fun importFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _playbackState.value = _playbackState.value.copy(isImporting = true)
            val report = repository.importAudioFiles(uris)
            _playbackState.value = _playbackState.value.copy(isImporting = false)
            emitImportSnackbar(report.addedCount, report.duplicateCount, report.skippedUnsupported)
        }
    }

    fun importFolder(treeUri: Uri?) {
        if (treeUri == null) return
        viewModelScope.launch {
            _playbackState.value = _playbackState.value.copy(isImporting = true)
            val report = repository.importAudioFolder(treeUri)
            _playbackState.value = _playbackState.value.copy(isImporting = false)
            emitImportSnackbar(report.addedCount, report.duplicateCount, report.skippedUnsupported)
        }
    }

    fun deleteImportedTrack(track: TrackEntity) {
        if (track.isDemo) return
        viewModelScope.launch {
            repository.deleteImportedTrack(track.id)
            emitSnackbar("Removed \"${track.title}\" from library")
        }
    }

    // --- Phase 7: Backup & Restore (SAF JSON) ---

    fun exportBackupToUri(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            _backupUiState.value = _backupUiState.value.copy(isBusy = true)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val json = repository.backupManager.exportBackupJson()
                    val app = getApplication<Application>()
                    val out = app.contentResolver.openOutputStream(uri, "wt")
                        ?: app.contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("Could not open destination file")
                    out.use { stream ->
                        stream.write(json.toByteArray(Charsets.UTF_8))
                        stream.flush()
                    }
                }
            }
            _backupUiState.value = _backupUiState.value.copy(isBusy = false)
            if (result.isSuccess) {
                emitSnackbar("Backup exported successfully")
            } else {
                emitSnackbar("Could not export backup file. Check storage access and try again.")
            }
        }
    }

    fun loadBackupFromUri(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            _backupUiState.value = _backupUiState.value.copy(isBusy = true)
            val parseResult = withContext(Dispatchers.IO) {
                val raw = runCatching {
                    getApplication<Application>().contentResolver.openInputStream(uri)
                        ?.bufferedReader(Charsets.UTF_8)
                        ?.use { it.readText() }
                }.getOrNull()
                if (raw == null) {
                    BackupParseResult.Invalid("Could not read the selected backup file.")
                } else {
                    repository.backupManager.validateBackupJson(raw)
                }
            }
            when (parseResult) {
                is BackupParseResult.Valid -> {
                    _backupUiState.value = _backupUiState.value.copy(
                        isBusy = false,
                        pendingPayload = parseResult.payload
                    )
                }
                is BackupParseResult.Invalid -> {
                    _backupUiState.value = _backupUiState.value.copy(
                        isBusy = false,
                        pendingPayload = null
                    )
                    emitSnackbar(parseResult.friendlyMessage)
                }
            }
        }
    }

    fun dismissPendingBackupImport() {
        _backupUiState.value = _backupUiState.value.copy(pendingPayload = null)
    }

    fun dismissBackupSummary() {
        _backupUiState.value = _backupUiState.value.copy(lastSummary = null)
    }

    fun confirmRestoreBackup(mode: RestoreMode, onRestored: () -> Unit = {}) {
        val payload = _backupUiState.value.pendingPayload ?: return
        viewModelScope.launch {
            _backupUiState.value = _backupUiState.value.copy(
                isBusy = true,
                pendingPayload = null
            )
            val result = runCatching {
                repository.backupManager.restoreBackup(payload, mode)
            }
            if (result.isSuccess) {
                val summary = result.getOrThrow()
                // Sync active MediaController with restored playback preferences
                val restoredPrefs = withContext(Dispatchers.IO) {
                    repository.settingsStore.settingsFlow.first()
                }
                mediaController?.let { ctrl ->
                    ctrl.shuffleModeEnabled = restoredPrefs.shuffleEnabled
                    ctrl.repeatMode = when (restoredPrefs.repeatMode) {
                        Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ONE
                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_OFF
                        else -> Player.REPEAT_MODE_ALL
                    }
                    ctrl.playbackParameters = PlaybackParameters(
                        restoredPrefs.playbackSpeed.coerceIn(0.5f, 2.0f),
                        restoredPrefs.playbackPitch.coerceIn(0.5f, 2.0f)
                    )
                    sendSkipSilenceCommand(ctrl, restoredPrefs.skipSilenceEnabled)
                }
                _playbackState.value.currentTrack?.let { current ->
                    applyReplayGainForTrack(current, restoredPrefs.replayGainMode)
                }
                onRestored()
                _backupUiState.value = _backupUiState.value.copy(
                    isBusy = false,
                    lastSummary = summary
                )
                emitSnackbar(summary.formatSummaryMessage())
            } else {
                _backupUiState.value = _backupUiState.value.copy(isBusy = false)
                emitSnackbar("Restore failed — your library was left unchanged.")
            }
        }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        viewModelScope.launch { repository.settingsStore.setAutoCheckUpdates(enabled) }
    }

    private fun emitSnackbar(message: String) {
        _snackbarEvents.tryEmit(UiSnackbarEvent(message = message))
    }

    private fun emitImportSnackbar(added: Int, duplicates: Int, skipped: Int) {
        val message = buildString {
            when {
                added > 0 && duplicates > 0 ->
                    append("Added $added track${if (added == 1) "" else "s"} ($duplicates already in library)")
                added > 0 ->
                    append("Imported $added track${if (added == 1) "" else "s"}")
                duplicates > 0 ->
                    append("All $duplicates selected track${if (duplicates == 1) "" else "s"} already in library")
                else ->
                    append("No supported audio files found")
            }
            if (skipped > 0) append(" · $skipped unreadable")
        }
        emitSnackbar(message)
    }

    private fun syncQueueStateFromList(currentIdx: Int) {
        val safeIdx = currentIdx.coerceIn(0, (activeQueueTracks.size - 1).coerceAtLeast(0))
        _playbackState.value = _playbackState.value.copy(
            queue = activeQueueTracks.toList(),
            currentQueueIndex = safeIdx,
            currentTrack = activeQueueTracks.getOrNull(safeIdx)
        )
    }

    private fun persistQueueSnapshotAsync() {
        val snapshot = activeQueueTracks.toList()
        val idx = _playbackState.value.currentQueueIndex
        val pos = _playbackPositionMs.value
        lastPersistedPosWallMs = android.os.SystemClock.elapsedRealtime()
        lastPersistedPosValueMs = pos
        viewModelScope.launch(Dispatchers.IO) {
            repository.persistQueue(snapshot, idx, pos)
        }
    }

    private fun onActiveTrackChanged(track: TrackEntity, queueIndex: Int) {
        _playbackState.value = _playbackState.value.copy(
            currentTrack = track,
            queue = activeQueueTracks.toList(),
            currentQueueIndex = queueIndex.coerceAtLeast(0),
            durationMs = track.durationMs
        )
        viewModelScope.launch(Dispatchers.IO) {
            repository.markTrackPlayed(track.id)
            persistPlaybackPrefs()
        }
        applyReplayGainForTrack(track)
        extractDynamicLighting(track)
        pushWidgetUpdate(track, _playbackState.value.isPlaying)
    }

    private fun extractDynamicLighting(track: TrackEntity) {
        viewModelScope.launch {
            val palette = AlbumArtLightingExtractor.extractPaletteForTrack(getApplication(), track)
            if (_lightingPalette.value != palette) {
                _lightingPalette.value = palette
                pushWidgetUpdate(track, _playbackState.value.isPlaying, palette.specularHighlight.toArgb())
            }
        }
    }

    private fun pushWidgetUpdate(
        track: TrackEntity?,
        isPlaying: Boolean,
        accentArgb: Int = _lightingPalette.value.specularHighlight.toArgb()
    ) {
        KsMusicWidgetUpdater.updateFromTrack(
            context = getApplication(),
            track = track,
            isPlaying = isPlaying,
            accentArgb = accentArgb
        )
    }

    private fun persistPlaybackPrefs() {
        val state = _playbackState.value
        val pos = _playbackPositionMs.value
        viewModelScope.launch(Dispatchers.IO) {
            repository.settingsStore.savePlaybackPreferences(
                shuffle = state.shuffleEnabled,
                repeatMode = state.repeatMode,
                lastTrackId = state.currentTrack?.id ?: -1L,
                queueIndex = state.currentQueueIndex,
                queuePositionMs = pos
            )
        }
    }

    private fun buildMediaItem(track: TrackEntity, includeArtworkBytes: Boolean): MediaItem {
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)

        if (includeArtworkBytes) {
            loadArtworkBytesForNotification(track)?.let { bytes ->
                metadataBuilder.setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            }
        } else if (!track.thumbnailUrl.isNullOrBlank()) {
            metadataBuilder.setArtworkUri(Uri.parse(track.thumbnailUrl))
        }

        val stableMediaId = if (track.isRemote && !track.remoteVideoId.isNullOrBlank()) {
            com.example.ytmusic.YouTubeMusicExtractorService.buildYtMediaId(track.remoteVideoId)
        } else {
            track.id.toString()
        }

        return MediaItem.Builder()
            .setMediaId(stableMediaId)
            .setUri(Uri.parse(track.contentUri))
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }

    private fun loadArtworkBytesForNotification(track: TrackEntity): ByteArray? {
        return try {
            val app = getApplication<Application>()
            val resId = AlbumArtLightingExtractor.resolveDrawableResId(track.artworkResName)
            val bmp = when {
                resId != null -> {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                    BitmapFactory.decodeResource(app.resources, resId, opts)
                }
                !track.artworkPath.isNullOrBlank() -> {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                    BitmapFactory.decodeFile(track.artworkPath, opts)
                }
                else -> null
            } ?: return null

            val baos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 82, baos)
            bmp.recycle()
            baos.toByteArray()
        } catch (_: Exception) {
            null
        }
    }

    override fun onCleared() {
        positionTickerJob?.cancel()
        waveformDecayJob?.cancel()
        sleepTimerJob?.cancel()
        seekPersistJob?.cancel()
        volumeController.cancelRamp()
        KsMusicPlaybackService.onPlaybackErrorMessage = null
        mediaController?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        mediaController = null
        super.onCleared()
    }
}

package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.TrackEntity
import com.example.ui.components.KsRoutes
import com.example.ui.components.PlaybackOptionsBottomSheet
import com.example.ui.components.SleepTimerBottomSheet
import com.example.ui.components.StudioAmbientBackground
import com.example.ui.components.StudioBottomNavBar
import com.example.ui.components.StudioMiniPlayer
import com.example.ui.components.StudioNavigationRail
import com.example.ui.components.StudioWaveformClockDriver
import com.example.ui.components.TrackActionsBottomSheet
import com.example.ui.components.UpNextBottomSheet
import com.example.ui.screens.EqualizerScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.LyricsScreen
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.KsMusicTheme
import com.example.util.PerfTracer
import com.example.viewmodel.EqualizerViewModel
import com.example.viewmodel.LibraryTab
import com.example.viewmodel.LyricsViewModel
import com.example.viewmodel.MusicViewModel
import com.example.viewmodel.UiSnackbarEvent
import com.example.viewmodel.YouTubeMusicViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        PerfTracer.markActivityCreate()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            KsMusicAppRoot()
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun KsMusicAppRoot(
    musicViewModel: MusicViewModel = viewModel(),
    equalizerViewModel: EqualizerViewModel = viewModel(),
    lyricsViewModel: LyricsViewModel = viewModel(),
    youTubeMusicViewModel: YouTubeMusicViewModel = viewModel()
) {
    val context = LocalContext.current
    val lightingPalette by musicViewModel.lightingPalette.collectAsStateWithLifecycle()
    val playbackState by musicViewModel.playbackState.collectAsStateWithLifecycle()
    val appSettings by musicViewModel.appSettings.collectAsStateWithLifecycle()
    val allTracks by musicViewModel.allTracks.collectAsStateWithLifecycle()
    val recentlyPlayed by musicViewModel.recentlyPlayed.collectAsStateWithLifecycle()
    val mostPlayed by musicViewModel.mostPlayed.collectAsStateWithLifecycle()
    val filteredLibrary by musicViewModel.filteredLibraryTracks.collectAsStateWithLifecycle()
    val favoriteTracks by musicViewModel.favoriteTracks.collectAsStateWithLifecycle()
    val quickMixes by musicViewModel.quickMixes.collectAsStateWithLifecycle()
    val searchQuery by musicViewModel.searchQuery.collectAsStateWithLifecycle()
    val sortOption by musicViewModel.sortOption.collectAsStateWithLifecycle()
    val selectedLibraryTab by musicViewModel.selectedLibraryTab.collectAsStateWithLifecycle()
    val libraryDetailFilter by musicViewModel.selectedLibraryDetailFilter.collectAsStateWithLifecycle()
    val visibleLibraryGroups by musicViewModel.visibleLibraryGroups.collectAsStateWithLifecycle()
    val activeLibraryDetailTracks by musicViewModel.activeLibraryDetailTracks.collectAsStateWithLifecycle()
    val customPlaylists by musicViewModel.customPlaylists.collectAsStateWithLifecycle()
    val playlistTrackMap by musicViewModel.playlistTrackMap.collectAsStateWithLifecycle()

    val eqState by equalizerViewModel.uiState.collectAsStateWithLifecycle()
    val customPresets by equalizerViewModel.customPresets.collectAsStateWithLifecycle()
    val activeOutput by equalizerViewModel.activeOutput.collectAsStateWithLifecycle()
    val outputProfiles by equalizerViewModel.outputProfiles.collectAsStateWithLifecycle()
    val lyricsState by lyricsViewModel.uiState.collectAsStateWithLifecycle()
    val ytUiState by youTubeMusicViewModel.uiState.collectAsStateWithLifecycle()
    val ytActiveDownloads by youTubeMusicViewModel.activeDownloads.collectAsStateWithLifecycle()

    // Track UI foreground state so position polling & waveform animation stop completely in background
    var isAppForeground by remember { mutableStateOf(true) }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        isAppForeground = true
        musicViewModel.setAppForeground(true)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        isAppForeground = false
        musicViewModel.setAppForeground(false)
    }

    // Single shared ~30fps waveform clock driving all LiveWaveformCanvas draw phases without recomposing UI
    StudioWaveformClockDriver(
        isPlaying = playbackState.isPlaying,
        isForeground = isAppForeground,
        reduceEffects = appSettings.reduceEffects
    )

    // Defer non-critical startup work (demo seeding, queue restore, AudioDeviceCallback, DataStore hydrate)
    // until after the very first frame is drawn.
    LaunchedEffect(Unit) {
        withFrameNanos { }
        PerfTracer.markFirstFrame()
        musicViewModel.onFirstFrameDrawn()
        equalizerViewModel.onFirstFrameDrawn()
    }

    // Automatically resolve/cache lyrics whenever the active track or online lookup opt-in changes
    LaunchedEffect(playbackState.currentTrack?.id, appSettings.onlineLyricsEnabled) {
        lyricsViewModel.loadForTrack(
            track = playbackState.currentTrack,
            onlineLyricsEnabled = appSettings.onlineLyricsEnabled
        )
    }

    val snackbarHostState = remember { SnackbarHostState() }

    // Clean back-stack state inside SharedTransitionLayout so Mini-Player <-> Now Playing
    // supports shared elements AND live PredictiveBackHandler preview
    var currentRoute by remember { mutableStateOf(KsRoutes.HOME) }
    var previousNonPlayerRoute by remember { mutableStateOf(KsRoutes.HOME) }
    var previousRouteBeforeOverlay by remember { mutableStateOf(KsRoutes.HOME) }
    var backPreviewProgress by remember { mutableFloatStateOf(0f) }

    var showUpNextSheet by remember { mutableStateOf(false) }
    var showPlaybackOptionsSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var contextMenuTrack by remember { mutableStateOf<TrackEntity?>(null) }

    fun navigateTo(route: String) {
        if (currentRoute != KsRoutes.NOW_PLAYING && route == KsRoutes.NOW_PLAYING) {
            previousNonPlayerRoute = currentRoute
        }
        if (route == KsRoutes.SETTINGS || route == KsRoutes.LYRICS) {
            if (currentRoute != route) {
                previousRouteBeforeOverlay = currentRoute
            }
        }
        currentRoute = route
    }

    fun collapseNowPlaying() {
        currentRoute = previousNonPlayerRoute.takeIf { it != KsRoutes.NOW_PLAYING } ?: KsRoutes.HOME
    }

    val canHandleBack = currentRoute != KsRoutes.HOME ||
        (currentRoute == KsRoutes.LIBRARY && libraryDetailFilter != null)

    // Predictive Back gesture preview for sub-screens and library detail drill-down
    PredictiveBackHandler(enabled = canHandleBack) { progressFlow ->
        try {
            progressFlow.collect { backEvent ->
                backPreviewProgress = backEvent.progress
            }
            backPreviewProgress = 0f
            when {
                currentRoute == KsRoutes.LIBRARY && libraryDetailFilter != null -> {
                    musicViewModel.clearLibraryDetail()
                }
                currentRoute == KsRoutes.NOW_PLAYING -> {
                    collapseNowPlaying()
                }
                currentRoute == KsRoutes.LYRICS -> {
                    currentRoute = KsRoutes.NOW_PLAYING
                }
                currentRoute == KsRoutes.SETTINGS -> {
                    currentRoute = previousRouteBeforeOverlay.takeIf { it != KsRoutes.SETTINGS } ?: KsRoutes.HOME
                }
                else -> {
                    currentRoute = KsRoutes.HOME
                }
            }
        } catch (_: CancellationException) {
            backPreviewProgress = 0f
        }
    }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { }
    )
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val importFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        musicViewModel.importFiles(uris)
    }

    val importFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        musicViewModel.importFolder(treeUri)
    }

    val importLrcLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        lyricsViewModel.importLrcFile(playbackState.currentTrack, uri)
    }

    val importAutoEqLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        equalizerViewModel.importAutoEqFile(uri)
    }

    LaunchedEffect(musicViewModel, equalizerViewModel, youTubeMusicViewModel) {
        val eqEvents = equalizerViewModel.snackbarEvents.map { UiSnackbarEvent(it) }
        val ytEvents = youTubeMusicViewModel.snackbarEvents.map { UiSnackbarEvent(it) }
        merge(musicViewModel.snackbarEvents, eqEvents, ytEvents).collect { event ->
            val result = snackbarHostState.showSnackbar(
                message = event.message,
                actionLabel = event.actionLabel,
                duration = if (event.actionLabel != null) SnackbarDuration.Short else SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                event.onAction?.invoke()
            }
        }
    }

    val showMiniPlayer = currentRoute != KsRoutes.NOW_PLAYING && playbackState.currentTrack != null

    KsMusicTheme(
        lightingPalette = lightingPalette,
        reduceEffects = appSettings.reduceEffects
    ) {
        StudioAmbientBackground {
            SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val isWideLayout = maxWidth >= 680.dp
                    val bottomPadding = when {
                        isWideLayout && showMiniPlayer -> 112.dp
                        isWideLayout -> 32.dp
                        showMiniPlayer -> 182.dp
                        else -> 112.dp
                    }

                    Row(modifier = Modifier.fillMaxSize()) {
                        if (isWideLayout) {
                            StudioNavigationRail(
                                currentRoute = currentRoute,
                                onSelectRoute = ::navigateTo
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .graphicsLayer {
                                    // Live predictive back preview transformation
                                    if (backPreviewProgress > 0f) {
                                        val p = backPreviewProgress.coerceIn(0f, 1f)
                                        scaleX = 1f - p * 0.08f
                                        scaleY = 1f - p * 0.08f
                                        translationY = p * 56f
                                        alpha = 1f - p * 0.16f
                                    }
                                }
                        ) {
                            AnimatedContent(
                                targetState = currentRoute,
                                transitionSpec = {
                                    fadeIn(animationSpec = spring(stiffness = 380f)) togetherWith
                                        fadeOut(animationSpec = spring(stiffness = 380f))
                                },
                                label = "mainRouteTransition",
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(
                                        if (isWideLayout) Modifier
                                            .widthIn(max = 820.dp)
                                            .align(Alignment.TopCenter)
                                        else Modifier
                                    )
                            ) { route ->
                                val animScope = this
                                Box(modifier = Modifier.fillMaxSize()) {
                                    when (route) {
                                        KsRoutes.HOME -> {
                                            HomeScreen(
                                                playbackState = playbackState,
                                                allTracks = allTracks,
                                                recentlyPlayed = recentlyPlayed,
                                                mostPlayed = mostPlayed,
                                                quickMixes = quickMixes,
                                                eqEnabled = eqState.snapshot.eqEnabled,
                                                activePresetName = eqState.activePresetName,
                                                onPlayTrack = { track, queue ->
                                                    musicViewModel.playTrack(track, queue)
                                                },
                                                onTrackLongPress = { contextMenuTrack = it },
                                                onTogglePlayPause = musicViewModel::togglePlayPause,
                                                onOpenNowPlaying = { navigateTo(KsRoutes.NOW_PLAYING) },
                                                onOpenEqualizer = { navigateTo(KsRoutes.EQUALIZER) },
                                                onOpenSettings = { navigateTo(KsRoutes.SETTINGS) },
                                                bottomContentPadding = bottomPadding
                                            )
                                        }
                                        KsRoutes.LIBRARY -> {
                                            LibraryScreen(
                                                allTracks = allTracks,
                                                filteredTracks = filteredLibrary,
                                                visibleGroups = visibleLibraryGroups,
                                                detailTracks = activeLibraryDetailTracks,
                                                favoriteTracks = favoriteTracks,
                                                playlists = customPlaylists,
                                                playlistTrackMap = playlistTrackMap,
                                                selectedTab = selectedLibraryTab,
                                                detailFilter = libraryDetailFilter,
                                                currentTrackId = playbackState.currentTrack?.id,
                                                isPlaying = playbackState.isPlaying,
                                                isImporting = playbackState.isImporting,
                                                searchQuery = searchQuery,
                                                sortOption = sortOption,
                                                onSelectTab = musicViewModel::selectLibraryTab,
                                                onOpenDetail = musicViewModel::openLibraryDetail,
                                                onClearDetail = musicViewModel::clearLibraryDetail,
                                                onSearchQueryChange = musicViewModel::updateSearchQuery,
                                                onSortOptionChange = musicViewModel::updateSortOption,
                                                onImportFilesClick = {
                                                    importFilesLauncher.launch(arrayOf("audio/*"))
                                                },
                                                onImportFolderClick = {
                                                    importFolderLauncher.launch(null)
                                                },
                                                onPlayTrack = { track, queue ->
                                                    musicViewModel.playTrack(track, queue)
                                                },
                                                onTrackLongPress = { contextMenuTrack = it },
                                                onToggleFavorite = musicViewModel::toggleFavorite,
                                                onCreatePlaylist = { name -> musicViewModel.createPlaylist(name) },
                                                onRenamePlaylist = musicViewModel::renamePlaylist,
                                                onDeletePlaylist = musicViewModel::deletePlaylist,
                                                onReorderPlaylistTracks = musicViewModel::reorderPlaylistTracks,
                                                onRemoveTrackFromPlaylist = musicViewModel::removeTrackFromPlaylist,
                                                onOpenSettings = { navigateTo(KsRoutes.SETTINGS) },
                                                youtubeMusicEnabled = appSettings.youtubeMusicEnabled,
                                                ytUiState = ytUiState,
                                                ytActiveDownloads = ytActiveDownloads,
                                                onYtQueryChange = youTubeMusicViewModel::updateQuery,
                                                onYtSubmitSearch = { youTubeMusicViewModel.submitSearch() },
                                                onYtClearQuery = youTubeMusicViewModel::clearQuery,
                                                onYtSelectFilter = youTubeMusicViewModel::selectFilter,
                                                onYtPlaySong = musicViewModel::playRemoteSong,
                                                onYtPlayNextSong = musicViewModel::playNextRemoteSong,
                                                onYtAddSongToQueue = musicViewModel::addRemoteSongToQueue,
                                                onYtSaveSongToLibrary = musicViewModel::saveRemoteSongToLibrary,
                                                onYtAddSongToPlaylist = musicViewModel::addRemoteSongToPlaylist,
                                                onYtCreatePlaylistWithSong = musicViewModel::createPlaylistWithRemoteSong,
                                                onYtDownloadSong = { song ->
                                                    youTubeMusicViewModel.downloadSong(song) { localTrack ->
                                                        musicViewModel.onRemoteTrackDownloaded(localTrack)
                                                    }
                                                },
                                                onYtCancelDownload = youTubeMusicViewModel::cancelDownload,
                                                onYtOpenAlbum = youTubeMusicViewModel::openAlbum,
                                                onYtCloseAlbum = youTubeMusicViewModel::closeAlbum,
                                                onYtOpenArtist = youTubeMusicViewModel::openArtist,
                                                bottomContentPadding = bottomPadding
                                            )
                                        }
                                        KsRoutes.NOW_PLAYING -> {
                                            val hasActiveOptions = remember(
                                                appSettings.playbackSpeed,
                                                appSettings.playbackPitch,
                                                appSettings.skipSilenceEnabled,
                                                appSettings.crossfadeDurationSec,
                                                appSettings.replayGainMode
                                            ) {
                                                kotlin.math.abs(appSettings.playbackSpeed - 1f) > 0.01f ||
                                                    kotlin.math.abs(appSettings.playbackPitch - 1f) > 0.01f ||
                                                    appSettings.skipSilenceEnabled ||
                                                    appSettings.crossfadeDurationSec > 0 ||
                                                    appSettings.replayGainMode != com.example.audio.ReplayGainMode.OFF
                                            }
                                            NowPlayingScreen(
                                                playbackState = playbackState,
                                                positionMsFlow = musicViewModel.playbackPositionMs,
                                                sleepTimerRemainingMsFlow = musicViewModel.sleepTimerRemainingMs,
                                                lyricsState = lyricsState,
                                                eqEnabled = eqState.snapshot.eqEnabled,
                                                activePresetName = eqState.activePresetName,
                                                lyricsOverlayEnabled = appSettings.lyricsOverlayEnabled,
                                                hasActivePlaybackOptions = hasActiveOptions,
                                                onTogglePlayPause = musicViewModel::togglePlayPause,
                                                onSkipNext = musicViewModel::skipNext,
                                                onSkipPrevious = musicViewModel::skipPrevious,
                                                onSeekTo = musicViewModel::seekTo,
                                                onSeekByDelta = musicViewModel::seekByDelta,
                                                onToggleShuffle = musicViewModel::toggleShuffle,
                                                onCycleRepeat = musicViewModel::cycleRepeatMode,
                                                onToggleFavorite = {
                                                    playbackState.currentTrack?.let(musicViewModel::toggleFavorite)
                                                },
                                                onOpenEqualizer = { navigateTo(KsRoutes.EQUALIZER) },
                                                onOpenQueue = { showUpNextSheet = true },
                                                onOpenLyrics = { navigateTo(KsRoutes.LYRICS) },
                                                onOpenSleepTimer = { showSleepTimerSheet = true },
                                                onOpenPlaybackOptions = { showPlaybackOptionsSheet = true },
                                                onCollapseToMiniPlayer = ::collapseNowPlaying,
                                                sharedTransitionScope = this@SharedTransitionLayout,
                                                animatedVisibilityScope = animScope,
                                                bottomContentPadding = bottomPadding
                                            )
                                        }
                                        KsRoutes.LYRICS -> {
                                            LyricsScreen(
                                                lyricsState = lyricsState,
                                                positionMsFlow = musicViewModel.playbackPositionMs,
                                                lyricsOverlayEnabled = appSettings.lyricsOverlayEnabled,
                                                onlineLyricsEnabled = appSettings.onlineLyricsEnabled,
                                                onBack = { navigateTo(KsRoutes.NOW_PLAYING) },
                                                onSeekTo = musicViewModel::seekTo,
                                                onAdjustOffset = lyricsViewModel::adjustOffset,
                                                onResetOffset = lyricsViewModel::resetOffset,
                                                onToggleOverlay = musicViewModel::setLyricsOverlayEnabled,
                                                onRefresh = {
                                                    lyricsViewModel.loadForTrack(
                                                        track = playbackState.currentTrack,
                                                        onlineLyricsEnabled = appSettings.onlineLyricsEnabled,
                                                        forceRefresh = true
                                                    )
                                                },
                                                onImportLrcClick = {
                                                    importLrcLauncher.launch(arrayOf("text/*", "application/octet-stream", "*/*"))
                                                },
                                                onOpenSettings = { navigateTo(KsRoutes.SETTINGS) },
                                                bottomContentPadding = bottomPadding
                                            )
                                        }
                                        KsRoutes.EQUALIZER -> {
                                            EqualizerScreen(
                                                uiState = eqState,
                                                builtInPresets = equalizerViewModel.builtInPresets,
                                                customPresets = customPresets,
                                                activeOutput = activeOutput,
                                                outputProfiles = outputProfiles,
                                                onToggleEqEnabled = equalizerViewModel::setEqEnabled,
                                                onModeChange = equalizerViewModel::setMode,
                                                onToggleDrawCurveMode = equalizerViewModel::setDrawCurveMode,
                                                onSelectBand = equalizerViewModel::selectBand,
                                                onBandGainChange = equalizerViewModel::updateBandGain,
                                                onBandResetGain = equalizerViewModel::resetBandGain,
                                                onUpdateBandParametric = equalizerViewModel::updateBandParametric,
                                                onResetCenters = equalizerViewModel::resetBandCentersToIso,
                                                onFlatten = equalizerViewModel::flattenBands,
                                                onBassBoostChange = equalizerViewModel::updateBassBoost,
                                                onTrebleChange = equalizerViewModel::updateTreble,
                                                onPreAmpDbChange = equalizerViewModel::updatePreAmpDb,
                                                onStereoWidthChange = equalizerViewModel::updateStereoWidth,
                                                onApplyBuiltInPreset = equalizerViewModel::applyBuiltInPreset,
                                                onApplyCustomPreset = equalizerViewModel::applyCustomPreset,
                                                onSaveCustomPreset = equalizerViewModel::saveCustomPreset,
                                                onRenameCustomPreset = equalizerViewModel::renameCustomPreset,
                                                onDeleteCustomPreset = equalizerViewModel::deleteCustomPreset,
                                                onImportAutoEqClick = {
                                                    importAutoEqLauncher.launch(arrayOf("text/plain", "text/*", "*/*"))
                                                },
                                                onLinkOutputPreset = equalizerViewModel::linkPresetToOutput,
                                                onUnlinkOutputProfile = equalizerViewModel::unlinkOutputProfile,
                                                bottomContentPadding = bottomPadding
                                            )
                                        }
                                        KsRoutes.SETTINGS -> {
                                            SettingsScreen(
                                                settings = appSettings,
                                                activeReplayGainDb = playbackState.activeReplayGainDb,
                                                activeOutput = activeOutput,
                                                outputProfiles = outputProfiles,
                                                builtInPresets = equalizerViewModel.builtInPresets,
                                                customPresets = customPresets,
                                                onBack = {
                                                    currentRoute = previousRouteBeforeOverlay
                                                        .takeIf { it != KsRoutes.SETTINGS } ?: KsRoutes.HOME
                                                },
                                                onSetCrossfadeDurationSec = musicViewModel::setCrossfadeDurationSec,
                                                onSetCrossfadeAutoAdvanceOnly = musicViewModel::setCrossfadeAutoAdvanceOnly,
                                                onSetReplayGainMode = musicViewModel::setReplayGainMode,
                                                onLinkOutputPreset = equalizerViewModel::linkPresetToOutput,
                                                onUnlinkOutputProfile = equalizerViewModel::unlinkOutputProfile,
                                                onSetOnlineLyricsEnabled = musicViewModel::setOnlineLyricsEnabled,
                                                onSetLyricsOverlayEnabled = musicViewModel::setLyricsOverlayEnabled,
                                                onSetMinTrackDurationSec = musicViewModel::setMinTrackDurationSec,
                                                onSetArtistSeparators = musicViewModel::setArtistSeparators,
                                                onSetYoutubeMusicEnabled = { enabled ->
                                                    musicViewModel.setYoutubeMusicEnabled(enabled)
                                                    if (!enabled) youTubeMusicViewModel.resetOnDisable()
                                                },
                                                onAcceptYoutubeMusicDisclaimerAndEnable = musicViewModel::acceptYoutubeMusicDisclaimerAndEnable,
                                                onSetReduceEffects = musicViewModel::setReduceEffects,
                                                bottomContentPadding = bottomPadding
                                            )
                                        }
                                        else -> {
                                            HomeScreen(
                                                playbackState = playbackState,
                                                allTracks = allTracks,
                                                recentlyPlayed = recentlyPlayed,
                                                mostPlayed = mostPlayed,
                                                quickMixes = quickMixes,
                                                eqEnabled = eqState.snapshot.eqEnabled,
                                                activePresetName = eqState.activePresetName,
                                                onPlayTrack = { track, queue ->
                                                    musicViewModel.playTrack(track, queue)
                                                },
                                                onTrackLongPress = { contextMenuTrack = it },
                                                onTogglePlayPause = musicViewModel::togglePlayPause,
                                                onOpenNowPlaying = { navigateTo(KsRoutes.NOW_PLAYING) },
                                                onOpenEqualizer = { navigateTo(KsRoutes.EQUALIZER) },
                                                onOpenSettings = { navigateTo(KsRoutes.SETTINGS) },
                                                bottomContentPadding = bottomPadding
                                            )
                                        }
                                    }

                                    // Docked Mini-Player inside same AnimatedVisibilityScope for SharedTransitionLayout
                                    if (route != KsRoutes.NOW_PLAYING && playbackState.currentTrack != null) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .fillMaxWidth()
                                                .padding(bottom = if (isWideLayout) 22.dp else 94.dp)
                                        ) {
                                            StudioMiniPlayer(
                                                track = playbackState.currentTrack!!,
                                                isPlaying = playbackState.isPlaying,
                                                onOpenNowPlaying = { navigateTo(KsRoutes.NOW_PLAYING) },
                                                onOpenQueue = { showUpNextSheet = true },
                                                onTogglePlayPause = musicViewModel::togglePlayPause,
                                                onSkipNext = musicViewModel::skipNext,
                                                sharedTransitionScope = this@SharedTransitionLayout,
                                                animatedVisibilityScope = animScope
                                            )
                                        }
                                    }
                                }
                            }

                            // Docked Bottom Nav + Snackbar Host
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .then(if (isWideLayout) Modifier.widthIn(max = 680.dp) else Modifier),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                SnackbarHost(
                                    hostState = snackbarHostState,
                                    modifier = Modifier.padding(
                                        horizontal = 16.dp,
                                        vertical = if (showMiniPlayer) 78.dp else 6.dp
                                    )
                                )
                                if (!isWideLayout) {
                                    StudioBottomNavBar(
                                        currentRoute = currentRoute,
                                        onSelectRoute = ::navigateTo
                                    )
                                } else {
                                    Spacer(modifier = Modifier.navigationBarsPadding())
                                }
                            }
                        }
                    }
                }
            }

            if (showUpNextSheet) {
                UpNextBottomSheet(
                    queue = playbackState.queue,
                    currentIndex = playbackState.currentQueueIndex,
                    isPlaying = playbackState.isPlaying,
                    onDismiss = { showUpNextSheet = false },
                    onJumpToIndex = { idx -> musicViewModel.jumpToQueueIndex(idx) },
                    onMoveItem = { from, to -> musicViewModel.moveQueueItem(from, to) },
                    onRemoveItem = { idx -> musicViewModel.removeQueueItem(idx) },
                    onShuffleKeepCurrent = musicViewModel::shuffleQueueKeepCurrentOnTop,
                    onClearQueue = musicViewModel::clearUpcomingQueue,
                    onSaveQueueAsPlaylist = { name -> musicViewModel.saveQueueAsPlaylist(name) }
                )
            }

            if (showPlaybackOptionsSheet) {
                PlaybackOptionsBottomSheet(
                    settings = appSettings,
                    activeReplayGainDb = playbackState.activeReplayGainDb,
                    onDismiss = { showPlaybackOptionsSheet = false },
                    onSetSpeed = musicViewModel::setPlaybackSpeed,
                    onSetPitch = musicViewModel::setPlaybackPitch,
                    onResetSpeedPitch = musicViewModel::resetSpeedAndPitch,
                    onSetSkipSilence = musicViewModel::setSkipSilenceEnabled,
                    onSetCrossfadeSec = musicViewModel::setCrossfadeDurationSec,
                    onSetCrossfadeAutoOnly = musicViewModel::setCrossfadeAutoAdvanceOnly,
                    onSetReplayGainMode = musicViewModel::setReplayGainMode
                )
            }

            if (showSleepTimerSheet) {
                val sleepRemainingMs by musicViewModel.sleepTimerRemainingMs.collectAsStateWithLifecycle()
                SleepTimerBottomSheet(
                    remainingMs = sleepRemainingMs,
                    endOfTrackActive = playbackState.sleepTimerEndOfTrack,
                    onDismiss = { showSleepTimerSheet = false },
                    onStartMinutes = musicViewModel::startSleepTimerMinutes,
                    onStartEndOfTrack = musicViewModel::startSleepTimerEndOfTrack,
                    onExtendTenMin = { musicViewModel.extendSleepTimer(10) },
                    onCancel = { musicViewModel.cancelSleepTimer() }
                )
            }

            contextMenuTrack?.let { selectedTrack ->
                TrackActionsBottomSheet(
                    track = selectedTrack,
                    playlists = customPlaylists,
                    onDismiss = { contextMenuTrack = null },
                    onPlayNext = musicViewModel::playNext,
                    onAddToQueue = musicViewModel::addToQueue,
                    onToggleFavorite = musicViewModel::toggleFavorite,
                    onAddToPlaylist = { pid, t -> musicViewModel.addTrackToPlaylist(pid, t) },
                    onCreatePlaylistWithTrack = { name, t -> musicViewModel.createPlaylist(name, listOf(t)) },
                    onGoToArtist = { artist ->
                        val primaryArtist = musicViewModel.splitArtists(artist).firstOrNull() ?: artist
                        musicViewModel.openLibraryDetail(LibraryTab.ARTISTS, primaryArtist)
                        navigateTo(KsRoutes.LIBRARY)
                    },
                    onGoToAlbum = { album ->
                        musicViewModel.openLibraryDetail(LibraryTab.ALBUMS, album)
                        navigateTo(KsRoutes.LIBRARY)
                    },
                    onDeleteImported = musicViewModel::deleteImportedTrack
                )
            }
        }
    }
}

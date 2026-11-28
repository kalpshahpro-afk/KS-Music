package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.PlaylistEntity
import com.example.data.TrackEntity
import com.example.ui.components.CompactStudioPill
import com.example.ui.components.GlassBloomCorner
import com.example.ui.components.GlassmorphicCard
import com.example.ui.components.TrackArtworkImage
import com.example.ui.components.YouTubeMusicTabContent
import com.example.ui.components.formatTimeMs
import com.example.ui.theme.ElevatedGlassSurface
import com.example.ui.theme.LocalStudioLighting
import com.example.ui.theme.LuminousWhite
import com.example.ui.theme.MutedInk
import com.example.ui.theme.SecondaryInk
import com.example.ui.theme.StudioMonoReadoutStyle
import com.example.viewmodel.LibraryGroupItem
import com.example.viewmodel.LibrarySortOption
import com.example.viewmodel.LibraryTab
import com.example.viewmodel.YouTubeMusicUiState
import com.example.viewmodel.YtSearchFilter
import com.example.ytmusic.YtAlbumResult
import com.example.ytmusic.YtArtistResult
import com.example.ytmusic.YtDownloadProgress
import com.example.ytmusic.YtSongResult

private const val FAVORITES_PLAYLIST_KEY = "__FAVORITES__"

@Composable
fun LibraryScreen(
    allTracks: List<TrackEntity>,
    filteredTracks: List<TrackEntity>,
    visibleGroups: List<LibraryGroupItem>,
    detailTracks: List<TrackEntity>,
    favoriteTracks: List<TrackEntity>,
    playlists: List<PlaylistEntity>,
    playlistTrackMap: Map<Long, List<TrackEntity>>,
    selectedTab: LibraryTab,
    detailFilter: Pair<LibraryTab, String>?,
    currentTrackId: Long?,
    isPlaying: Boolean,
    isImporting: Boolean,
    searchQuery: String,
    sortOption: LibrarySortOption,
    onSelectTab: (LibraryTab) -> Unit,
    onOpenDetail: (LibraryTab, String) -> Unit,
    onClearDetail: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSortOptionChange: (LibrarySortOption) -> Unit,
    onImportFilesClick: () -> Unit,
    onImportFolderClick: () -> Unit,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onTrackLongPress: (TrackEntity) -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onRenamePlaylist: (Long, String) -> Unit,
    onDeletePlaylist: (PlaylistEntity) -> Unit,
    onReorderPlaylistTracks: (Long, List<TrackEntity>) -> Unit,
    onRemoveTrackFromPlaylist: (Long, TrackEntity) -> Unit,
    onOpenSettings: () -> Unit,
    // Phase 5: Opt-in experimental YouTube Music
    youtubeMusicEnabled: Boolean = false,
    ytUiState: YouTubeMusicUiState = YouTubeMusicUiState(),
    ytActiveDownloads: Map<String, YtDownloadProgress> = emptyMap(),
    onYtQueryChange: (String) -> Unit = {},
    onYtSubmitSearch: () -> Unit = {},
    onYtClearQuery: () -> Unit = {},
    onYtSelectFilter: (YtSearchFilter) -> Unit = {},
    onYtPlaySong: (YtSongResult, List<YtSongResult>) -> Unit = { _, _ -> },
    onYtPlayNextSong: (YtSongResult) -> Unit = {},
    onYtAddSongToQueue: (YtSongResult) -> Unit = {},
    onYtSaveSongToLibrary: (YtSongResult) -> Unit = {},
    onYtAddSongToPlaylist: (Long, YtSongResult) -> Unit = { _, _ -> },
    onYtCreatePlaylistWithSong: (String, YtSongResult) -> Unit = { _, _ -> },
    onYtDownloadSong: (YtSongResult) -> Unit = {},
    onYtCancelDownload: (String, String) -> Unit = { _, _ -> },
    onYtOpenAlbum: (YtAlbumResult) -> Unit = {},
    onYtCloseAlbum: () -> Unit = {},
    onYtOpenArtist: (YtArtistResult) -> Unit = {},
    onOpenYtPlaylistImport: () -> Unit = {},
    onDownloadAllPlaylistRemote: (List<TrackEntity>) -> Unit = {},
    hasAvailableAppUpdate: Boolean = false,
    onOpenAppUpdate: () -> Unit = {},
    bottomContentPadding: Dp,
    modifier: Modifier = Modifier
) {
    val lighting = LocalStudioLighting.current
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }
    var renameTargetPlaylist by remember { mutableStateOf<PlaylistEntity?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(top = 12.dp)
            .testTag("library_screen")
    ) {
        // If drilled into an Album / Artist / Genre / Folder / Playlist detail, show it directly
        if (detailFilter != null) {
            val (tab, key) = detailFilter
            when (tab) {
                LibraryTab.ALBUMS -> {
                    LibraryCollectionDetailView(
                        title = key,
                        subtitle = "ALBUM · ${detailTracks.size} TRACK${if (detailTracks.size == 1) "" else "S"}",
                        tracks = detailTracks,
                        currentTrackId = currentTrackId,
                        isPlaying = isPlaying,
                        reorderable = false,
                        onBack = onClearDetail,
                        onPlayTrack = onPlayTrack,
                        onTrackLongPress = onTrackLongPress,
                        onToggleFavorite = onToggleFavorite,
                        bottomContentPadding = bottomContentPadding
                    )
                }
                LibraryTab.ARTISTS -> {
                    LibraryCollectionDetailView(
                        title = key,
                        subtitle = "ARTIST · ${detailTracks.size} TRACK${if (detailTracks.size == 1) "" else "S"}",
                        tracks = detailTracks,
                        currentTrackId = currentTrackId,
                        isPlaying = isPlaying,
                        reorderable = false,
                        onBack = onClearDetail,
                        onPlayTrack = onPlayTrack,
                        onTrackLongPress = onTrackLongPress,
                        onToggleFavorite = onToggleFavorite,
                        bottomContentPadding = bottomContentPadding
                    )
                }
                LibraryTab.GENRES -> {
                    LibraryCollectionDetailView(
                        title = key,
                        subtitle = "GENRE · ${detailTracks.size} TRACK${if (detailTracks.size == 1) "" else "S"}",
                        tracks = detailTracks,
                        currentTrackId = currentTrackId,
                        isPlaying = isPlaying,
                        reorderable = false,
                        onBack = onClearDetail,
                        onPlayTrack = onPlayTrack,
                        onTrackLongPress = onTrackLongPress,
                        onToggleFavorite = onToggleFavorite,
                        bottomContentPadding = bottomContentPadding
                    )
                }
                LibraryTab.FOLDERS -> {
                    LibraryCollectionDetailView(
                        title = key,
                        subtitle = "FOLDER · ${detailTracks.size} TRACK${if (detailTracks.size == 1) "" else "S"}",
                        tracks = detailTracks,
                        currentTrackId = currentTrackId,
                        isPlaying = isPlaying,
                        reorderable = false,
                        onBack = onClearDetail,
                        onPlayTrack = onPlayTrack,
                        onTrackLongPress = onTrackLongPress,
                        onToggleFavorite = onToggleFavorite,
                        bottomContentPadding = bottomContentPadding
                    )
                }
                LibraryTab.PLAYLISTS -> {
                    if (key == FAVORITES_PLAYLIST_KEY) {
                        LibraryCollectionDetailView(
                            title = "Favorites",
                            subtitle = "BUILT-IN PLAYLIST · ${favoriteTracks.size} HEARTED",
                            tracks = favoriteTracks,
                            currentTrackId = currentTrackId,
                            isPlaying = isPlaying,
                            reorderable = false,
                            onBack = onClearDetail,
                            onPlayTrack = onPlayTrack,
                            onTrackLongPress = onTrackLongPress,
                            onToggleFavorite = onToggleFavorite,
                            bottomContentPadding = bottomContentPadding
                        )
                    } else {
                        val playlistId = key.toLongOrNull()
                        val playlist = playlists.find { it.id == playlistId }
                        val items = playlistId?.let { playlistTrackMap[it] }.orEmpty()
                        LibraryCollectionDetailView(
                            title = playlist?.name ?: "Playlist",
                            subtitle = "PLAYLIST · ${items.size} TRACK${if (items.size == 1) "" else "S"} · DRAG TO REORDER",
                            tracks = items,
                            currentTrackId = currentTrackId,
                            isPlaying = isPlaying,
                            reorderable = playlistId != null,
                            onBack = onClearDetail,
                            onPlayTrack = onPlayTrack,
                            onTrackLongPress = onTrackLongPress,
                            onToggleFavorite = onToggleFavorite,
                            onReorderTracks = playlistId?.let { pid ->
                                { reordered -> onReorderPlaylistTracks(pid, reordered) }
                            },
                            onRemoveTrackFromCollection = playlistId?.let { pid ->
                                { track -> onRemoveTrackFromPlaylist(pid, track) }
                            },
                            onDownloadAllRemote = if (youtubeMusicEnabled) {
                                { onDownloadAllPlaylistRemote(items) }
                            } else null,
                            bottomContentPadding = bottomContentPadding
                        )
                    }
                }
                LibraryTab.TRACKS, LibraryTab.YT_MUSIC -> {
                    onClearDetail()
                }
            }
            return
        }

        // Top Header + Settings Button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = stringResource(R.string.library_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = LuminousWhite
                )
                Text(
                    text = "${allTracks.size} TRACK${if (allTracks.size == 1) "" else "S"} · OFFLINE STUDIO LIBRARY",
                    style = StudioMonoReadoutStyle,
                    color = SecondaryInk
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isImporting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = lighting.specularHighlight
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("library_settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Settings",
                        tint = SecondaryInk,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Horizontal Library Tabs (+ opt-in YT Music tab when enabled)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val tabItems = buildList {
                add(LibraryTab.TRACKS to "Tracks")
                add(LibraryTab.ALBUMS to "Albums")
                add(LibraryTab.ARTISTS to "Artists")
                add(LibraryTab.GENRES to "Genres")
                add(LibraryTab.FOLDERS to "Folders")
                add(LibraryTab.PLAYLISTS to "Playlists")
                if (youtubeMusicEnabled) {
                    add(LibraryTab.YT_MUSIC to "YT Music")
                }
            }
            tabItems.forEach { (tab, label) ->
                CompactStudioPill(
                    text = label,
                    active = selectedTab == tab,
                    onClick = { onSelectTab(tab) },
                    testTag = "library_tab_${tab.name.lowercase()}"
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Active Tab Body
        when (selectedTab) {
            LibraryTab.TRACKS -> {
                TracksTabBody(
                    tracks = filteredTracks,
                    currentTrackId = currentTrackId,
                    isPlaying = isPlaying,
                    searchQuery = searchQuery,
                    sortOption = sortOption,
                    onSearchQueryChange = onSearchQueryChange,
                    onSortOptionChange = onSortOptionChange,
                    onImportFilesClick = onImportFilesClick,
                    onImportFolderClick = onImportFolderClick,
                    onPlayTrack = { track -> onPlayTrack(track, filteredTracks) },
                    onTrackLongPress = onTrackLongPress,
                    onToggleFavorite = onToggleFavorite,
                    bottomContentPadding = bottomContentPadding
                )
            }

            LibraryTab.ALBUMS -> {
                GroupedCollectionList(
                    entries = visibleGroups,
                    fallbackIcon = Icons.Rounded.Album,
                    emptyText = "No albums found.",
                    onClickGroup = { key -> onOpenDetail(LibraryTab.ALBUMS, key) },
                    bottomContentPadding = bottomContentPadding
                )
            }

            LibraryTab.ARTISTS -> {
                GroupedCollectionList(
                    entries = visibleGroups,
                    fallbackIcon = Icons.Rounded.Person,
                    emptyText = "No artists found.",
                    onClickGroup = { key -> onOpenDetail(LibraryTab.ARTISTS, key) },
                    bottomContentPadding = bottomContentPadding
                )
            }

            LibraryTab.GENRES -> {
                GroupedCollectionList(
                    entries = visibleGroups,
                    fallbackIcon = Icons.Rounded.MusicNote,
                    emptyText = "No genres tagged yet.",
                    onClickGroup = { key -> onOpenDetail(LibraryTab.GENRES, key) },
                    bottomContentPadding = bottomContentPadding
                )
            }

            LibraryTab.FOLDERS -> {
                GroupedCollectionList(
                    entries = visibleGroups,
                    fallbackIcon = Icons.Rounded.Folder,
                    emptyText = "Import a folder to browse by directory.",
                    onClickGroup = { key -> onOpenDetail(LibraryTab.FOLDERS, key) },
                    bottomContentPadding = bottomContentPadding
                )
            }

            LibraryTab.PLAYLISTS -> {
                PlaylistsTabBody(
                    favoriteTracks = favoriteTracks,
                    playlists = playlists,
                    playlistTrackMap = playlistTrackMap,
                    youtubeMusicEnabled = youtubeMusicEnabled,
                    onOpenFavorites = { onOpenDetail(LibraryTab.PLAYLISTS, FAVORITES_PLAYLIST_KEY) },
                    onOpenPlaylist = { pid -> onOpenDetail(LibraryTab.PLAYLISTS, pid.toString()) },
                    onCreateClick = { showCreatePlaylistDialog = true },
                    onImportYtPlaylistClick = onOpenYtPlaylistImport,
                    onRenameClick = { renameTargetPlaylist = it },
                    onDeleteClick = onDeletePlaylist,
                    bottomContentPadding = bottomContentPadding
                )
            }

            LibraryTab.YT_MUSIC -> {
                val downloadedIds = remember(allTracks) {
                    allTracks
                        .filter { !it.isRemote && !it.remoteVideoId.isNullOrBlank() }
                        .mapNotNull { it.remoteVideoId }
                        .toSet()
                }
                YouTubeMusicTabContent(
                    uiState = ytUiState,
                    activeDownloads = ytActiveDownloads,
                    localDownloadedVideoIds = downloadedIds,
                    playlists = playlists,
                    onQueryChange = onYtQueryChange,
                    onSubmitSearch = onYtSubmitSearch,
                    onClearQuery = onYtClearQuery,
                    onSelectFilter = onYtSelectFilter,
                    onPlaySong = onYtPlaySong,
                    onPlayNextSong = onYtPlayNextSong,
                    onAddSongToQueue = onYtAddSongToQueue,
                    onSaveSongToLibrary = onYtSaveSongToLibrary,
                    onAddSongToPlaylist = onYtAddSongToPlaylist,
                    onCreatePlaylistWithSong = onYtCreatePlaylistWithSong,
                    onDownloadSong = onYtDownloadSong,
                    onCancelDownload = onYtCancelDownload,
                    onOpenAlbum = onYtOpenAlbum,
                    onCloseAlbum = onYtCloseAlbum,
                    onOpenArtist = onYtOpenArtist,
                    onOpenPlaylistImport = onOpenYtPlaylistImport,
                    hasAvailableAppUpdate = hasAvailableAppUpdate,
                    onOpenAppUpdate = onOpenAppUpdate,
                    bottomContentPadding = bottomContentPadding
                )
            }
        }
    }

    if (showCreatePlaylistDialog) {
        PlaylistNameDialog(
            title = "New Playlist",
            confirmLabel = "Create",
            initialValue = "",
            onDismiss = { showCreatePlaylistDialog = false },
            onConfirm = onCreatePlaylist
        )
    }

    renameTargetPlaylist?.let { target ->
        PlaylistNameDialog(
            title = "Rename Playlist",
            confirmLabel = "Save",
            initialValue = target.name,
            onDismiss = { renameTargetPlaylist = null },
            onConfirm = { newName -> onRenamePlaylist(target.id, newName) }
        )
    }
}

@Composable
private fun TracksTabBody(
    tracks: List<TrackEntity>,
    currentTrackId: Long?,
    isPlaying: Boolean,
    searchQuery: String,
    sortOption: LibrarySortOption,
    onSearchQueryChange: (String) -> Unit,
    onSortOptionChange: (LibrarySortOption) -> Unit,
    onImportFilesClick: () -> Unit,
    onImportFolderClick: () -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onTrackLongPress: (TrackEntity) -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    bottomContentPadding: Dp
) {
    val lighting = LocalStudioLighting.current
    Column(modifier = Modifier.fillMaxSize()) {
        // SAF Zero-Permission Import Action Buttons
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ImportActionButton(
                icon = Icons.Rounded.Add,
                label = stringResource(R.string.library_import_files),
                onClick = onImportFilesClick,
                emphasized = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("import_files_button")
            )
            ImportActionButton(
                icon = Icons.Rounded.CreateNewFolder,
                label = stringResource(R.string.library_import_folder),
                onClick = onImportFolderClick,
                emphasized = false,
                modifier = Modifier
                    .weight(1f)
                    .testTag("import_folder_button")
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Search Bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(ElevatedGlassSurface.copy(alpha = 0.78f))
                .border(1.dp, lighting.specularHighlight.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 11.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = SecondaryInk,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = stringResource(R.string.library_search_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MutedInk
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = LuminousWhite),
                        cursorBrush = SolidColor(lighting.specularHighlight),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("library_search_input")
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = { onSearchQueryChange("") },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.cd_clear_search),
                            tint = SecondaryInk,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Sort Option Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val sorts = listOf(
                LibrarySortOption.RECENT to R.string.sort_recent,
                LibrarySortOption.TITLE to R.string.sort_title,
                LibrarySortOption.ARTIST to R.string.sort_artist,
                LibrarySortOption.DURATION to R.string.sort_duration,
                LibrarySortOption.FORMAT to R.string.sort_format
            )
            sorts.forEach { (option, labelRes) ->
                CompactStudioPill(
                    text = stringResource(labelRes),
                    active = sortOption == option,
                    onClick = { onSortOptionChange(option) },
                    testTag = "sort_chip_${option.name.lowercase()}"
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (tracks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.LibraryMusic,
                        contentDescription = null,
                        tint = lighting.primaryGlow.copy(alpha = 0.65f),
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = if (searchQuery.isNotBlank()) {
                            stringResource(R.string.library_empty_search)
                        } else {
                            stringResource(R.string.library_empty_state)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = SecondaryInk
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 4.dp,
                    bottom = bottomContentPadding
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(
                    items = tracks,
                    key = { it.id },
                    contentType = { "library_track_row" }
                ) { track ->
                    val isCurrent = track.id == currentTrackId
                    LibraryTrackRow(
                        track = track,
                        isCurrent = isCurrent,
                        isPlaying = isCurrent && isPlaying,
                        onClick = { onPlayTrack(track) },
                        onLongClick = { onTrackLongPress(track) },
                        onToggleFavorite = { onToggleFavorite(track) },
                        modifier = Modifier.animateItem()
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupedCollectionList(
    entries: List<LibraryGroupItem>,
    fallbackIcon: ImageVector,
    emptyText: String,
    onClickGroup: (String) -> Unit,
    bottomContentPadding: Dp
) {
    val lighting = LocalStudioLighting.current
    if (entries.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(text = emptyText, style = MaterialTheme.typography.bodyMedium, color = SecondaryInk)
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = 4.dp,
            bottom = bottomContentPadding
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(
            items = entries,
            key = { it.key },
            contentType = { "library_group_row" }
        ) { item ->
            GlassmorphicCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateItem()
                    .testTag("library_group_${item.key}"),
                cornerRadius = 18.dp,
                bloomCorner = GlassBloomCorner.BOTTOM_RIGHT,
                bloomIntensity = 0.55f,
                lightweight = true,
                onClick = { onClickGroup(item.key) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (item.coverTrack != null) {
                        TrackArtworkImage(
                            track = item.coverTrack,
                            modifier = Modifier.size(50.dp),
                            cornerRadius = 12.dp
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(lighting.primaryGlow.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = fallbackIcon,
                                contentDescription = null,
                                tint = lighting.specularHighlight,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = LuminousWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = item.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = SecondaryInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = formatTimeMs(item.totalDurationMs),
                        style = StudioMonoReadoutStyle,
                        color = MutedInk
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaylistsTabBody(
    favoriteTracks: List<TrackEntity>,
    playlists: List<PlaylistEntity>,
    playlistTrackMap: Map<Long, List<TrackEntity>>,
    youtubeMusicEnabled: Boolean,
    onOpenFavorites: () -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onCreateClick: () -> Unit,
    onImportYtPlaylistClick: () -> Unit,
    onRenameClick: (PlaylistEntity) -> Unit,
    onDeleteClick: (PlaylistEntity) -> Unit,
    bottomContentPadding: Dp
) {
    val lighting = LocalStudioLighting.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = 4.dp,
            bottom = bottomContentPadding
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Create New Playlist (+ Import YT Playlist when YT Music is enabled)
        item(key = "create_playlist_btn", contentType = "playlist_action") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ImportActionButton(
                    icon = Icons.Rounded.Add,
                    label = "Create Playlist",
                    onClick = onCreateClick,
                    emphasized = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("create_playlist_button")
                )
                if (youtubeMusicEnabled) {
                    ImportActionButton(
                        icon = Icons.Rounded.PlaylistAdd,
                        label = "Import YT",
                        onClick = onImportYtPlaylistClick,
                        emphasized = false,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("import_yt_playlist_button")
                    )
                }
            }
        }

        // Built-in Favorites Playlist
        item(key = "builtin_favorites", contentType = "playlist_favorites") {
            GlassmorphicCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateItem()
                    .testTag("favorites_playlist_card"),
                cornerRadius = 18.dp,
                bloomCorner = GlassBloomCorner.TOP_RIGHT,
                bloomIntensity = 0.85f,
                lightweight = true,
                onClick = onOpenFavorites
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(lighting.primaryGlow.copy(alpha = 0.28f))
                            .border(1.dp, lighting.specularHighlight.copy(alpha = 0.55f), RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = "Favorites",
                            tint = lighting.specularHighlight,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Favorites",
                            style = MaterialTheme.typography.titleMedium,
                            color = LuminousWhite
                        )
                        Text(
                            text = "Built-in · ${favoriteTracks.size} hearted track${if (favoriteTracks.size == 1) "" else "s"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = SecondaryInk
                        )
                    }
                }
            }
        }

        // User-created Playlists
        items(
            items = playlists,
            key = { it.id },
            contentType = { "playlist_row" }
        ) { playlist ->
            val tracks = playlistTrackMap[playlist.id].orEmpty()
            GlassmorphicCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateItem()
                    .testTag("playlist_card_${playlist.id}"),
                cornerRadius = 18.dp,
                bloomCorner = GlassBloomCorner.BOTTOM_RIGHT,
                bloomIntensity = 0.55f,
                lightweight = true,
                onClick = { onOpenPlaylist(playlist.id) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val cover = tracks.firstOrNull()
                    if (cover != null) {
                        TrackArtworkImage(
                            track = cover,
                            modifier = Modifier.size(48.dp),
                            cornerRadius = 12.dp
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0x1CFFFFFF)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlaylistPlay,
                                contentDescription = null,
                                tint = lighting.specularHighlight,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = playlist.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = LuminousWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${tracks.size} track${if (tracks.size == 1) "" else "s"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = SecondaryInk
                        )
                    }
                    IconButton(
                        onClick = { onRenameClick(playlist) },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Rename ${playlist.name}",
                            tint = SecondaryInk,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(
                        onClick = { onDeleteClick(playlist) },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Delete ${playlist.name}",
                            tint = MutedInk,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    emphasized: Boolean,
    modifier: Modifier = Modifier
) {
    val lighting = LocalStudioLighting.current
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(shape)
            .background(
                if (emphasized) lighting.primaryGlow.copy(alpha = 0.24f)
                else ElevatedGlassSurface.copy(alpha = 0.72f)
            )
            .border(
                width = 1.dp,
                color = if (emphasized) lighting.specularHighlight.copy(alpha = 0.55f)
                else Color(0x28FFFFFF),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (emphasized) LuminousWhite else lighting.specularHighlight,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = LuminousWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

package com.example.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.example.data.PlaylistEntity
import com.example.data.TrackEntity
import com.example.ui.theme.DangerRose
import com.example.ui.theme.ElevatedGlassSurface
import com.example.ui.theme.LocalStudioLighting
import com.example.ui.theme.LuminousWhite
import com.example.ui.theme.MidnightSlate
import com.example.ui.theme.MutedInk
import com.example.ui.theme.SecondaryInk
import com.example.ui.theme.StudioMonoReadoutStyle
import com.example.viewmodel.YouTubeMusicUiState
import com.example.viewmodel.YtSearchFilter
import com.example.ytmusic.YtAlbumResult
import com.example.ytmusic.YtArtistResult
import com.example.ytmusic.YtDownloadProgress
import com.example.ytmusic.YtSongResult
import kotlin.math.roundToInt

/**
 * Studio-styled "YT Music" tab body rendered inside LibraryScreen when the experimental
 * YouTube Music opt-in setting is enabled.
 */
@Composable
fun YouTubeMusicTabContent(
    uiState: YouTubeMusicUiState,
    activeDownloads: Map<String, YtDownloadProgress>,
    localDownloadedVideoIds: Set<String>,
    playlists: List<PlaylistEntity>,
    onQueryChange: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    onClearQuery: () -> Unit,
    onSelectFilter: (YtSearchFilter) -> Unit,
    onPlaySong: (YtSongResult, List<YtSongResult>) -> Unit,
    onPlayNextSong: (YtSongResult) -> Unit,
    onAddSongToQueue: (YtSongResult) -> Unit,
    onSaveSongToLibrary: (YtSongResult) -> Unit,
    onAddSongToPlaylist: (Long, YtSongResult) -> Unit,
    onCreatePlaylistWithSong: (String, YtSongResult) -> Unit,
    onDownloadSong: (YtSongResult) -> Unit,
    onCancelDownload: (String, String) -> Unit,
    onOpenAlbum: (YtAlbumResult) -> Unit,
    onCloseAlbum: () -> Unit,
    onOpenArtist: (YtArtistResult) -> Unit,
    onOpenPlaylistImport: () -> Unit = {},
    hasAvailableAppUpdate: Boolean = false,
    onOpenAppUpdate: () -> Unit = {},
    bottomContentPadding: Dp,
    modifier: Modifier = Modifier
) {
    val lighting = LocalStudioLighting.current
    val keyboard = LocalSoftwareKeyboardController.current
    var actionTargetSong by remember { mutableStateOf<YtSongResult?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("yt_music_tab_content")
    ) {
        // Active in-app (notification-free) download progress card
        if (activeDownloads.isNotEmpty()) {
            ActiveDownloadsBanner(
                downloads = activeDownloads.values.toList(),
                onCancel = onCancelDownload,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
        }

        // Album drill-down mode if an album was tapped
        if (uiState.activeAlbumTitle != null) {
            YtAlbumDetailContent(
                title = uiState.activeAlbumTitle,
                artist = uiState.activeAlbumArtist ?: "YouTube Music",
                isLoading = uiState.isLoadingAlbum,
                errorMessage = uiState.albumErrorMessage,
                songs = uiState.albumSongs,
                activeDownloads = activeDownloads,
                localDownloadedVideoIds = localDownloadedVideoIds,
                onBack = onCloseAlbum,
                onPlaySong = { song -> onPlaySong(song, uiState.albumSongs) },
                onSongLongPress = { song -> actionTargetSong = song },
                bottomContentPadding = bottomContentPadding
            )
        } else {
            // Search Input Glass Bar
            GlassmorphicCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                cornerRadius = 16.dp,
                bloomCorner = GlassBloomCorner.TOP_RIGHT,
                bloomIntensity = 0.50f
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = lighting.specularHighlight,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Box(modifier = Modifier.weight(1f)) {
                        if (uiState.query.isEmpty()) {
                            Text(
                                text = "Search YouTube Music songs, albums, artists…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MutedInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = uiState.query,
                            onValueChange = onQueryChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = LuminousWhite),
                            cursorBrush = SolidColor(lighting.specularHighlight),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    keyboard?.hide()
                                    onSubmitSearch()
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("yt_search_input")
                        )
                    }
                    if (uiState.query.isNotEmpty()) {
                        IconButton(
                            onClick = onClearQuery,
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear search",
                                tint = SecondaryInk,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(lighting.primaryGlow.copy(alpha = 0.28f))
                                .border(
                                    1.dp,
                                    lighting.specularHighlight.copy(alpha = 0.55f),
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable {
                                    keyboard?.hide()
                                    onSubmitSearch()
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("yt_search_submit_btn")
                        ) {
                            Text(
                                text = "Go",
                                style = StudioMonoReadoutStyle,
                                color = LuminousWhite
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Result Category Filter Pills (All / Songs / Albums / Artists) + Import Playlist URL
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(
                    YtSearchFilter.ALL to "All",
                    YtSearchFilter.SONGS to "Songs",
                    YtSearchFilter.ALBUMS to "Albums",
                    YtSearchFilter.ARTISTS to "Artists"
                ).forEach { (filter, label) ->
                    CompactStudioPill(
                        text = label,
                        active = uiState.selectedFilter == filter,
                        onClick = { onSelectFilter(filter) },
                        testTag = "yt_filter_${filter.name.lowercase()}"
                    )
                }
                CompactStudioPill(
                    text = "+ Playlist URL",
                    active = false,
                    onClick = onOpenPlaylistImport,
                    testTag = "yt_import_playlist_pill"
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // States: Loading, Error, Empty, Results
            when {
                uiState.isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                color = lighting.specularHighlight,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(34.dp)
                            )
                            Text(
                                text = "Searching YouTube Music…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SecondaryInk
                            )
                        }
                    }
                }

                uiState.errorMessage != null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        GlassmorphicCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 20.dp,
                            bloomCorner = GlassBloomCorner.TOP_RIGHT,
                            bloomIntensity = 0.6f
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(22.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CloudOff,
                                    contentDescription = null,
                                    tint = DangerRose,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = uiState.errorMessage,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = LuminousWhite,
                                    textAlign = TextAlign.Center
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(lighting.primaryGlow.copy(alpha = 0.24f))
                                            .border(
                                                1.dp,
                                                lighting.specularHighlight.copy(alpha = 0.50f),
                                                RoundedCornerShape(12.dp)
                                            )
                                            .clickable(onClick = onSubmitSearch)
                                            .padding(horizontal = 16.dp, vertical = 9.dp)
                                            .testTag("yt_retry_button"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = "Retry",
                                            tint = lighting.specularHighlight,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Try Again",
                                            style = StudioMonoReadoutStyle,
                                            color = LuminousWhite
                                        )
                                    }

                                    if (hasAvailableAppUpdate &&
                                        uiState.errorMessage == com.example.ytmusic.FRIENDLY_YT_EXTRACTION_ERROR
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(lighting.specularHighlight.copy(alpha = 0.22f))
                                                .border(
                                                    1.dp,
                                                    lighting.specularHighlight.copy(alpha = 0.75f),
                                                    RoundedCornerShape(12.dp)
                                                )
                                                .clickable(onClick = onOpenAppUpdate)
                                                .padding(horizontal = 14.dp, vertical = 9.dp)
                                                .testTag("yt_error_update_app_btn"),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "Update app",
                                                style = StudioMonoReadoutStyle,
                                                color = LuminousWhite
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                !uiState.hasSearched -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = lighting.specularHighlight.copy(alpha = 0.72f),
                                modifier = Modifier.size(44.dp)
                            )
                            Text(
                                text = "YouTube Music (Experimental)",
                                style = MaterialTheme.typography.titleMedium,
                                color = LuminousWhite,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "Search songs, albums, or artists. Tap to stream through the 12-band DSP, or long-press any song to queue, save, or download offline.",
                                style = MaterialTheme.typography.bodySmall,
                                color = SecondaryInk,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                uiState.results.isEmpty -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No results found for \"${uiState.query}\".",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SecondaryInk,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                else -> {
                    val showSongs = uiState.selectedFilter == YtSearchFilter.ALL ||
                        uiState.selectedFilter == YtSearchFilter.SONGS
                    val showAlbums = uiState.selectedFilter == YtSearchFilter.ALL ||
                        uiState.selectedFilter == YtSearchFilter.ALBUMS
                    val showArtists = uiState.selectedFilter == YtSearchFilter.ALL ||
                        uiState.selectedFilter == YtSearchFilter.ARTISTS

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
                        if (showSongs && uiState.results.songs.isNotEmpty()) {
                            item(key = "header_songs", contentType = "yt_section_header") {
                                Text(
                                    text = "SONGS (${uiState.results.songs.size})",
                                    style = StudioMonoReadoutStyle,
                                    color = lighting.specularHighlight,
                                    modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                                )
                            }
                            items(
                                items = if (uiState.selectedFilter == YtSearchFilter.ALL) {
                                    uiState.results.songs.take(12)
                                } else {
                                    uiState.results.songs
                                },
                                key = { "yt_song_${it.videoId}" },
                                contentType = { "yt_song_row" }
                            ) { song ->
                                YtSongRow(
                                    song = song,
                                    downloadProgress = activeDownloads[song.videoId],
                                    isDownloadedLocally = song.videoId in localDownloadedVideoIds,
                                    onClick = { onPlaySong(song, uiState.results.songs) },
                                    onLongClick = { actionTargetSong = song },
                                    onMoreClick = { actionTargetSong = song }
                                )
                            }
                        }

                        if (showAlbums && uiState.results.albums.isNotEmpty()) {
                            item(key = "header_albums", contentType = "yt_section_header") {
                                Text(
                                    text = "ALBUMS (${uiState.results.albums.size})",
                                    style = StudioMonoReadoutStyle,
                                    color = lighting.specularHighlight,
                                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                                )
                            }
                            items(
                                items = if (uiState.selectedFilter == YtSearchFilter.ALL) {
                                    uiState.results.albums.take(6)
                                } else {
                                    uiState.results.albums
                                },
                                key = { "yt_album_${it.url}" },
                                contentType = { "yt_album_row" }
                            ) { album ->
                                YtAlbumRow(
                                    album = album,
                                    onClick = { onOpenAlbum(album) }
                                )
                            }
                        }

                        if (showArtists && uiState.results.artists.isNotEmpty()) {
                            item(key = "header_artists", contentType = "yt_section_header") {
                                Text(
                                    text = "ARTISTS (${uiState.results.artists.size})",
                                    style = StudioMonoReadoutStyle,
                                    color = lighting.specularHighlight,
                                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                                )
                            }
                            items(
                                items = if (uiState.selectedFilter == YtSearchFilter.ALL) {
                                    uiState.results.artists.take(5)
                                } else {
                                    uiState.results.artists
                                },
                                key = { "yt_artist_${it.url}" },
                                contentType = { "yt_artist_row" }
                            ) { artist ->
                                YtArtistRow(
                                    artist = artist,
                                    onClick = { onOpenArtist(artist) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    actionTargetSong?.let { target ->
        val isDownloading = activeDownloads.containsKey(target.videoId)
        val isDownloaded = target.videoId in localDownloadedVideoIds
        YtSongActionsBottomSheet(
            song = target,
            playlists = playlists,
            isDownloading = isDownloading,
            isDownloadedLocally = isDownloaded,
            onDismiss = { actionTargetSong = null },
            onPlayNext = { onPlayNextSong(target) },
            onAddToQueue = { onAddSongToQueue(target) },
            onAddToPlaylist = { pid -> onAddSongToPlaylist(pid, target) },
            onCreatePlaylistWithSong = { name -> onCreatePlaylistWithSong(name, target) },
            onSaveToLibrary = { onSaveSongToLibrary(target) },
            onDownloadOrCancel = {
                if (isDownloading) {
                    onCancelDownload(target.videoId, target.title)
                } else {
                    onDownloadSong(target)
                }
            }
        )
    }
}

@Composable
private fun ActiveDownloadsBanner(
    downloads: List<YtDownloadProgress>,
    onCancel: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val lighting = LocalStudioLighting.current
    GlassmorphicCard(
        modifier = modifier.testTag("yt_downloads_banner"),
        cornerRadius = 16.dp,
        bloomCorner = GlassBloomCorner.TOP_LEFT,
        bloomIntensity = 0.7f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "OFFLINE DOWNLOADS (${downloads.size})",
                style = StudioMonoReadoutStyle,
                color = lighting.specularHighlight
            )
            downloads.forEach { item ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = LuminousWhite,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val statusText = when {
                                item.isQueued -> "Queued (max 2 concurrent)…"
                                item.progressFraction >= 0f -> {
                                    val pct = (item.progressFraction * 100f).roundToInt()
                                    val mbDone = item.bytesDownloaded / (1024f * 1024f)
                                    val mbTotal = item.totalBytes / (1024f * 1024f)
                                    "$pct% · %.1f / %.1f MB".format(mbDone, mbTotal)
                                }
                                else -> "Preparing audio stream…"
                            }
                            Text(
                                text = statusText,
                                style = StudioMonoReadoutStyle,
                                color = SecondaryInk
                            )
                        }
                        IconButton(
                            onClick = { onCancel(item.videoId, item.title) },
                            modifier = Modifier
                                .size(34.dp)
                                .testTag("yt_cancel_dl_${item.videoId}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Cancel download",
                                tint = DangerRose,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    if (item.progressFraction >= 0f) {
                        LinearProgressIndicator(
                            progress = { item.progressFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = lighting.specularHighlight,
                            trackColor = Color(0x28FFFFFF)
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = lighting.specularHighlight,
                            trackColor = Color(0x28FFFFFF)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun YtAlbumDetailContent(
    title: String,
    artist: String,
    isLoading: Boolean,
    errorMessage: String?,
    songs: List<YtSongResult>,
    activeDownloads: Map<String, YtDownloadProgress>,
    localDownloadedVideoIds: Set<String>,
    onBack: () -> Unit,
    onPlaySong: (YtSongResult) -> Unit,
    onSongLongPress: (YtSongResult) -> Unit,
    bottomContentPadding: Dp
) {
    val lighting = LocalStudioLighting.current
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(44.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back to search",
                    tint = LuminousWhite
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = LuminousWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "YT ALBUM · $artist",
                    style = StudioMonoReadoutStyle,
                    color = SecondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        when {
            isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = lighting.specularHighlight)
                }
            }
            errorMessage != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = SecondaryInk,
                        textAlign = TextAlign.Center
                    )
                }
            }
            else -> {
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
                        items = songs,
                        key = { "album_song_${it.videoId}" },
                        contentType = { "yt_album_song_row" }
                    ) { song ->
                        YtSongRow(
                            song = song,
                            downloadProgress = activeDownloads[song.videoId],
                            isDownloadedLocally = song.videoId in localDownloadedVideoIds,
                            onClick = { onPlaySong(song) },
                            onLongClick = { onSongLongPress(song) },
                            onMoreClick = { onSongLongPress(song) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun YtSongRow(
    song: YtSongResult,
    downloadProgress: YtDownloadProgress?,
    isDownloadedLocally: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    val lighting = LocalStudioLighting.current
    val context = LocalContext.current
    val thumbRequest = remember(song.thumbnailUrl) {
        song.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(128, 128)
                .precision(Precision.INEXACT)
                .allowHardware(true)
                .crossfade(120)
                .build()
        }
    }
    GlassmorphicCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("yt_song_row_${song.videoId}"),
        cornerRadius = 18.dp,
        bloomCorner = GlassBloomCorner.BOTTOM_RIGHT,
        bloomIntensity = 0.45f,
        lightweight = true,
        onClick = onClick,
        onLongClick = onLongClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(ElevatedGlassSurface),
                contentAlignment = Alignment.Center
            ) {
                if (thumbRequest != null) {
                    AsyncImage(
                        model = thumbRequest,
                        contentDescription = song.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = lighting.specularHighlight,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = LuminousWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = song.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Column(horizontalAlignment = Alignment.End) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (downloadProgress != null) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = lighting.specularHighlight
                        )
                    } else if (isDownloadedLocally) {
                        Icon(
                            imageVector = Icons.Rounded.DownloadDone,
                            contentDescription = "Downloaded offline",
                            tint = lighting.specularHighlight,
                            modifier = Modifier.size(15.dp)
                        )
                    } else {
                        YtRemoteBadge()
                    }
                }
                if (song.durationMs > 0L) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = formatTimeMs(song.durationMs),
                        style = StudioMonoReadoutStyle,
                        color = MutedInk
                    )
                }
            }
            IconButton(
                onClick = onMoreClick,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Song options",
                    tint = SecondaryInk,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun YtAlbumRow(
    album: YtAlbumResult,
    onClick: () -> Unit
) {
    val lighting = LocalStudioLighting.current
    val context = LocalContext.current
    val thumbRequest = remember(album.thumbnailUrl) {
        album.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(128, 128)
                .precision(Precision.INEXACT)
                .allowHardware(true)
                .crossfade(120)
                .build()
        }
    }
    GlassmorphicCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
        bloomCorner = GlassBloomCorner.TOP_RIGHT,
        bloomIntensity = 0.40f,
        lightweight = true,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(ElevatedGlassSurface),
                contentAlignment = Alignment.Center
            ) {
                if (thumbRequest != null) {
                    AsyncImage(
                        model = thumbRequest,
                        contentDescription = album.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Album,
                        contentDescription = null,
                        tint = lighting.specularHighlight
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = album.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = LuminousWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val tracksLabel = if (album.trackCount > 0L) " · ${album.trackCount} tracks" else ""
                Text(
                    text = "${album.artist}$tracksLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            YtRemoteBadge()
        }
    }
}

@Composable
private fun YtArtistRow(
    artist: YtArtistResult,
    onClick: () -> Unit
) {
    val lighting = LocalStudioLighting.current
    val context = LocalContext.current
    val thumbRequest = remember(artist.thumbnailUrl) {
        artist.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .size(128, 128)
                .precision(Precision.INEXACT)
                .allowHardware(true)
                .crossfade(120)
                .build()
        }
    }
    GlassmorphicCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
        bloomCorner = GlassBloomCorner.TOP_LEFT,
        bloomIntensity = 0.40f,
        lightweight = true,
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(ElevatedGlassSurface),
                contentAlignment = Alignment.Center
            ) {
                if (thumbRequest != null) {
                    AsyncImage(
                        model = thumbRequest,
                        contentDescription = artist.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Person,
                        contentDescription = null,
                        tint = lighting.specularHighlight
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = artist.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = LuminousWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Tap to explore songs & albums",
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryInk
                )
            }
            YtRemoteBadge()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YtSongActionsBottomSheet(
    song: YtSongResult,
    playlists: List<PlaylistEntity>,
    isDownloading: Boolean,
    isDownloadedLocally: Boolean,
    onDismiss: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: (Long) -> Unit,
    onCreatePlaylistWithSong: (String) -> Unit,
    onSaveToLibrary: () -> Unit,
    onDownloadOrCancel: () -> Unit
) {
    val lighting = LocalStudioLighting.current
    var showPlaylistPicker by remember { mutableStateOf(false) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MidnightSlate,
        contentColor = LuminousWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .testTag("yt_song_actions_sheet"),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(ElevatedGlassSurface),
                    contentAlignment = Alignment.Center
                ) {
                    val sheetThumbUrl = song.thumbnailUrl
                    if (!sheetThumbUrl.isNullOrBlank()) {
                        val sheetContext = LocalContext.current
                        val sheetRequest = remember(sheetThumbUrl) {
                            ImageRequest.Builder(sheetContext)
                                .data(sheetThumbUrl)
                                .size(128, 128)
                                .precision(Precision.INEXACT)
                                .allowHardware(true)
                                .crossfade(120)
                                .build()
                        }
                        AsyncImage(
                            model = sheetRequest,
                            contentDescription = song.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = lighting.specularHighlight
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = song.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = LuminousWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        YtRemoteBadge()
                    }
                    Text(
                        text = song.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            HorizontalDivider(color = Color(0x22FFFFFF))
            Spacer(modifier = Modifier.height(4.dp))

            if (!showPlaylistPicker) {
                YtActionRow(
                    icon = Icons.Rounded.PlaylistPlay,
                    label = "Play Next",
                    onClick = {
                        onPlayNext()
                        onDismiss()
                    },
                    testTag = "yt_action_play_next"
                )
                YtActionRow(
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    label = "Add to Queue",
                    onClick = {
                        onAddToQueue()
                        onDismiss()
                    },
                    testTag = "yt_action_add_queue"
                )
                YtActionRow(
                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    label = "Add to Playlist",
                    onClick = { showPlaylistPicker = true },
                    testTag = "yt_action_add_playlist"
                )
                YtActionRow(
                    icon = Icons.Rounded.BookmarkAdd,
                    label = "Save to Library (metadata only)",
                    onClick = {
                        onSaveToLibrary()
                        onDismiss()
                    },
                    testTag = "yt_action_save_library"
                )
                YtActionRow(
                    icon = when {
                        isDownloading -> Icons.Rounded.Close
                        isDownloadedLocally -> Icons.Rounded.DownloadDone
                        else -> Icons.Rounded.CloudDownload
                    },
                    label = when {
                        isDownloading -> "Cancel Download"
                        isDownloadedLocally -> "Already Downloaded Offline"
                        else -> "Download for Offline (Audio Only)"
                    },
                    tint = if (isDownloading) DangerRose else lighting.specularHighlight,
                    enabled = !isDownloadedLocally,
                    onClick = {
                        onDownloadOrCancel()
                        onDismiss()
                    },
                    testTag = "yt_action_download"
                )
            } else {
                Text(
                    text = "ADD TO PLAYLIST",
                    style = StudioMonoReadoutStyle,
                    color = lighting.specularHighlight,
                    modifier = Modifier.padding(vertical = 6.dp)
                )
                YtActionRow(
                    icon = Icons.Rounded.Add,
                    label = "New Playlist…",
                    onClick = { showNewPlaylistDialog = true },
                    testTag = "yt_action_new_playlist"
                )
                playlists.forEach { playlist ->
                    YtActionRow(
                        icon = Icons.Rounded.PlaylistPlay,
                        label = playlist.name,
                        onClick = {
                            onAddToPlaylist(playlist.id)
                            onDismiss()
                        },
                        testTag = "yt_action_playlist_${playlist.id}"
                    )
                }
            }
        }
    }

    if (showNewPlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showNewPlaylistDialog = false },
            containerColor = MidnightSlate,
            titleContentColor = LuminousWhite,
            title = { Text("New Playlist") },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    singleLine = true,
                    label = { Text("Playlist name") }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (newPlaylistName.isNotBlank()) {
                            onCreatePlaylistWithSong(newPlaylistName.trim())
                            showNewPlaylistDialog = false
                            onDismiss()
                        }
                    }
                ) {
                    Text("Create", color = lighting.specularHighlight)
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewPlaylistDialog = false }) {
                    Text("Cancel", color = SecondaryInk)
                }
            }
        )
    }
}

@Composable
private fun YtActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    testTag: String,
    tint: Color = LocalStudioLighting.current.specularHighlight,
    enabled: Boolean = true
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) tint else MutedInk,
            modifier = Modifier.size(21.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = if (enabled) LuminousWhite else MutedInk
        )
    }
}

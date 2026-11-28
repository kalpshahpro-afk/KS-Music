package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.TrackEntity
import com.example.ui.components.AudioFormatBadge
import com.example.ui.components.GlassBloomCorner
import com.example.ui.components.GlassmorphicCard
import com.example.ui.components.LiveWaveformCanvas
import com.example.ui.components.LuminousPlayButton
import com.example.ui.components.TrackArtworkImage
import com.example.ui.components.YtRemoteBadge
import com.example.ui.components.formatTimeMs
import com.example.ui.theme.LocalStudioLighting
import com.example.ui.theme.LuminousWhite
import com.example.ui.theme.MutedInk
import com.example.ui.theme.SecondaryInk
import com.example.ui.theme.StudioMonoReadoutStyle
import com.example.viewmodel.PlaybackUiState
import com.example.viewmodel.QuickMixCardModel

@Composable
fun HomeScreen(
    playbackState: PlaybackUiState,
    allTracks: List<TrackEntity>,
    recentlyPlayed: List<TrackEntity>,
    mostPlayed: List<TrackEntity>,
    quickMixes: List<QuickMixCardModel>,
    eqEnabled: Boolean,
    activePresetName: String,
    onPlayTrack: (TrackEntity, List<TrackEntity>?) -> Unit,
    onTrackLongPress: (TrackEntity) -> Unit,
    onTogglePlayPause: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSettings: () -> Unit,
    bottomContentPadding: Dp,
    modifier: Modifier = Modifier
) {
    val lighting = LocalStudioLighting.current
    val heroTrack = playbackState.currentTrack ?: allTracks.firstOrNull()
    val featuredAlbums = remember(allTracks) { allTracks.distinctBy { it.album }.take(8) }
    val recentList = remember(recentlyPlayed, allTracks) {
        if (recentlyPlayed.isNotEmpty()) recentlyPlayed else allTracks.take(4)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .testTag("home_screen_list"),
        contentPadding = PaddingValues(top = 14.dp, bottom = bottomContentPadding),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Brand Header + DSP Status Pill + Settings Button
        item(key = "header", contentType = "home_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineMedium,
                        color = LuminousWhite
                    )
                    Text(
                        text = stringResource(R.string.home_subtitle),
                        style = StudioMonoReadoutStyle,
                        color = lighting.specularHighlight.copy(alpha = 0.72f)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (eqEnabled) lighting.primaryGlow.copy(alpha = 0.20f)
                                else Color(0x1CFFFFFF)
                            )
                            .border(
                                width = 1.dp,
                                color = if (eqEnabled) lighting.specularHighlight.copy(alpha = 0.50f)
                                else Color(0x28FFFFFF),
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable(onClick = onOpenEqualizer)
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .testTag("home_dsp_status_pill"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Equalizer,
                            contentDescription = stringResource(R.string.cd_open_equalizer),
                            tint = if (eqEnabled) lighting.specularHighlight else MutedInk,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (eqEnabled) activePresetName else "BYPASS",
                            style = StudioMonoReadoutStyle,
                            color = if (eqEnabled) LuminousWhite else SecondaryInk
                        )
                    }

                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color(0x1CFFFFFF))
                            .border(1.dp, Color(0x28FFFFFF), CircleShape)
                            .testTag("home_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            tint = LuminousWhite.copy(alpha = 0.88f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Hero Active Studio Glass Card
        if (heroTrack != null) {
            item(key = "hero_session", contentType = "home_hero") {
                val trackIndexLabel = remember(allTracks, heroTrack.id) {
                    allTracks.indexOfFirst { it.id == heroTrack.id }
                        .let { if (it >= 0) "Track %02d".format(it + 1) else "Studio Master" }
                }

                GlassmorphicCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .testTag("home_hero_track_card"),
                    cornerRadius = 26.dp,
                    bloomCorner = GlassBloomCorner.BOTTOM_RIGHT,
                    bloomIntensity = 1.15f,
                    onClick = onOpenNowPlaying,
                    onLongClick = { onTrackLongPress(heroTrack) }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TrackArtworkImage(
                                track = heroTrack,
                                modifier = Modifier.size(64.dp),
                                cornerRadius = 16.dp,
                                decodeSizePx = 144
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = trackIndexLabel,
                                        style = StudioMonoReadoutStyle,
                                        color = SecondaryInk
                                    )
                                    if (heroTrack.isRemote) {
                                        YtRemoteBadge()
                                    } else {
                                        AudioFormatBadge(format = heroTrack.audioFormat)
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = heroTrack.title,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = LuminousWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${heroTrack.artist} · ${heroTrack.album}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = SecondaryInk,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            LiveWaveformCanvas(
                                isPlaying = playbackState.isPlaying,
                                barCount = 26,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            LuminousPlayButton(
                                isPlaying = playbackState.isPlaying,
                                onClick = {
                                    if (playbackState.currentTrack?.id == heroTrack.id) {
                                        onTogglePlayPause()
                                    } else {
                                        onPlayTrack(heroTrack, allTracks)
                                    }
                                },
                                size = 54.dp,
                                iconSize = 26.dp,
                                testTag = "home_hero_play_button"
                            )
                        }
                    }
                }
            }
        }

        // Smart Mixes Carousel (Random, Recently Added, Most Played, Forgotten Favorites)
        if (quickMixes.isNotEmpty()) {
            item(key = "smart_mixes_section", contentType = "home_carousel") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Smart Mixes",
                        style = MaterialTheme.typography.titleLarge,
                        color = LuminousWhite,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(
                            items = quickMixes,
                            key = { it.id },
                            contentType = { "quick_mix_card" }
                        ) { mix ->
                            QuickMixCard(
                                mix = mix,
                                onClick = {
                                    mix.tracks.firstOrNull()?.let { first ->
                                        onPlayTrack(first, mix.tracks)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        // Featured Albums Horizontal Glass Cards
        if (featuredAlbums.isNotEmpty()) {
            item(key = "featured_albums_section", contentType = "home_carousel") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.home_featured_header),
                        style = MaterialTheme.typography.titleLarge,
                        color = LuminousWhite,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(
                            items = featuredAlbums,
                            key = { "album_${it.id}" },
                            contentType = { "featured_album_card" }
                        ) { track ->
                            val isActive = playbackState.currentTrack?.id == track.id
                            FeaturedAlbumCard(
                                track = track,
                                isActive = isActive,
                                onClick = { onPlayTrack(track, allTracks) },
                                onLongClick = { onTrackLongPress(track) }
                            )
                        }
                    }
                }
            }
        }

        // Most Played Stats Row (when play history exists)
        if (mostPlayed.isNotEmpty()) {
            item(key = "most_played_header", contentType = "home_section_header") {
                Text(
                    text = "Most Played",
                    style = MaterialTheme.typography.titleLarge,
                    color = LuminousWhite,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }
            items(
                items = mostPlayed.take(4),
                key = { "most_${it.id}" },
                contentType = { "home_track_row" }
            ) { track ->
                val isCurrent = playbackState.currentTrack?.id == track.id
                RecentTrackRow(
                    track = track,
                    isCurrent = isCurrent,
                    isPlaying = isCurrent && playbackState.isPlaying,
                    statLabel = "${track.playCount} plays",
                    onClick = { onPlayTrack(track, mostPlayed) },
                    onLongClick = { onTrackLongPress(track) },
                    modifier = Modifier
                        .animateItem()
                        .padding(horizontal = 20.dp)
                )
            }
        }

        // Recently Played List
        if (recentList.isNotEmpty()) {
            item(key = "recently_played_header", contentType = "home_section_header") {
                Text(
                    text = stringResource(R.string.home_recently_played_header),
                    style = MaterialTheme.typography.titleLarge,
                    color = LuminousWhite,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }

            items(
                items = recentList,
                key = { "recent_${it.id}" },
                contentType = { "home_track_row" }
            ) { track ->
                val isCurrent = playbackState.currentTrack?.id == track.id
                RecentTrackRow(
                    track = track,
                    isCurrent = isCurrent,
                    isPlaying = isCurrent && playbackState.isPlaying,
                    statLabel = null,
                    onClick = { onPlayTrack(track, recentList) },
                    onLongClick = { onTrackLongPress(track) },
                    modifier = Modifier
                        .animateItem()
                        .padding(horizontal = 20.dp)
                )
            }
        }
    }
}

@Composable
private fun QuickMixCard(
    mix: QuickMixCardModel,
    onClick: () -> Unit
) {
    val lighting = LocalStudioLighting.current
    GlassmorphicCard(
        modifier = Modifier
            .width(196.dp)
            .testTag("quick_mix_${mix.id}"),
        cornerRadius = 20.dp,
        bloomCorner = GlassBloomCorner.TOP_RIGHT,
        bloomIntensity = 0.90f,
        lightweight = true,
        onClick = onClick
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(lighting.primaryGlow.copy(alpha = 0.22f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = mix.badge,
                        style = StudioMonoReadoutStyle,
                        color = lighting.specularHighlight
                    )
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(0x28FFFFFF)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(R.string.cd_play),
                        tint = LuminousWhite,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Text(
                text = mix.title,
                style = MaterialTheme.typography.titleMedium,
                color = LuminousWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = mix.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun FeaturedAlbumCard(
    track: TrackEntity,
    isActive: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val lighting = LocalStudioLighting.current
    GlassmorphicCard(
        modifier = Modifier
            .width(156.dp)
            .testTag("featured_album_${track.id}"),
        cornerRadius = 20.dp,
        bloomCorner = GlassBloomCorner.BOTTOM_RIGHT,
        bloomIntensity = if (isActive) 1.2f else 0.72f,
        lightweight = !isActive,
        onClick = onClick,
        onLongClick = onLongClick
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp)
        ) {
            Box {
                TrackArtworkImage(
                    track = track,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(136.dp),
                    cornerRadius = 14.dp,
                    decodeSizePx = 320
                )
                if (track.isRemote) {
                    YtRemoteBadge(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    )
                } else {
                    AudioFormatBadge(
                        format = track.audioFormat,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = track.album,
                style = MaterialTheme.typography.titleMedium,
                color = if (isActive) lighting.specularHighlight else LuminousWhite,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artist,
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RecentTrackRow(
    track: TrackEntity,
    isCurrent: Boolean,
    isPlaying: Boolean,
    statLabel: String?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lighting = LocalStudioLighting.current
    GlassmorphicCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("recent_track_${track.id}"),
        cornerRadius = 18.dp,
        bloomCorner = GlassBloomCorner.BOTTOM_RIGHT,
        bloomIntensity = if (isCurrent) 1.05f else 0.45f,
        lightweight = !isCurrent,
        onClick = onClick,
        onLongClick = onLongClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TrackArtworkImage(
                track = track,
                modifier = Modifier.size(48.dp),
                cornerRadius = 12.dp
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isCurrent) lighting.specularHighlight else LuminousWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (statLabel != null) "${track.artist} · $statLabel" else track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (isPlaying) {
                LiveWaveformCanvas(
                    isPlaying = true,
                    barCount = 8,
                    modifier = Modifier
                        .width(26.dp)
                        .height(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            if (track.isRemote) {
                YtRemoteBadge()
            } else {
                AudioFormatBadge(format = track.audioFormat)
            }
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = formatTimeMs(track.durationMs),
                style = StudioMonoReadoutStyle,
                color = MutedInk
            )
        }
    }
}

package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.example.data.TrackEntity
import com.example.ui.components.AudioFormatBadge
import com.example.ui.components.GlassBloomCorner
import com.example.ui.components.GlassmorphicCard
import com.example.ui.components.LiveWaveformCanvas
import com.example.ui.components.TrackArtworkImage
import com.example.ui.components.YtRemoteBadge
import com.example.ui.components.formatTimeMs
import com.example.ui.theme.LocalStudioLighting
import com.example.ui.theme.LuminousWhite
import com.example.ui.theme.MutedInk
import com.example.ui.theme.SecondaryInk
import com.example.ui.theme.StudioMonoReadoutStyle

@Composable
internal fun LibraryCollectionDetailView(
    title: String,
    subtitle: String,
    tracks: List<TrackEntity>,
    currentTrackId: Long?,
    isPlaying: Boolean,
    reorderable: Boolean,
    onBack: () -> Unit,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onTrackLongPress: (TrackEntity) -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    onReorderTracks: ((List<TrackEntity>) -> Unit)? = null,
    onRemoveTrackFromCollection: ((TrackEntity) -> Unit)? = null,
    onDownloadAllRemote: (() -> Unit)? = null,
    bottomContentPadding: Dp
) {
    val lighting = LocalStudioLighting.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val rowHeightPx = with(density) { 78.dp.toPx() }

    val latestTracks by rememberUpdatedState(tracks)
    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("library_detail_view")
    ) {
        // Detail Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("library_detail_back")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back to Library",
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
                    text = subtitle,
                    style = StudioMonoReadoutStyle,
                    color = SecondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (tracks.isNotEmpty()) {
                if (onDownloadAllRemote != null && tracks.any { it.isRemote && !it.remoteVideoId.isNullOrBlank() }) {
                    IconButton(
                        onClick = onDownloadAllRemote,
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("library_detail_download_all_yt")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = "Download all YouTube tracks",
                            tint = lighting.specularHighlight,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
                IconButton(
                    onClick = {
                        val shuffled = tracks.shuffled()
                        onPlayTrack(shuffled.first(), shuffled)
                    },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = "Shuffle collection",
                        tint = SecondaryInk,
                        modifier = Modifier.size(21.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(lighting.primaryGlow.copy(alpha = 0.26f))
                        .border(1.dp, lighting.specularHighlight.copy(alpha = 0.65f), CircleShape)
                        .clickable { onPlayTrack(tracks.first(), tracks) }
                        .testTag("library_detail_play_all"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play all",
                        tint = LuminousWhite,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
            }
        }

        if (tracks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No tracks in this collection yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SecondaryInk
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 8.dp,
                    bottom = bottomContentPadding
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(
                    items = tracks,
                    key = { _, t -> t.id },
                    contentType = { _, _ -> "library_detail_track" }
                ) { index, track ->
                    val isCurrent = track.id == currentTrackId
                    val isDragging = draggingIndex == index

                    Box(
                        modifier = Modifier
                            .animateItem()
                            .zIndex(if (isDragging) 6f else 0f)
                            .graphicsLayer {
                                if (isDragging) {
                                    translationY = dragOffsetY
                                    scaleX = 1.02f
                                    scaleY = 1.02f
                                }
                            }
                    ) {
                        LibraryTrackRow(
                            track = track,
                            isCurrent = isCurrent,
                            isPlaying = isCurrent && isPlaying,
                            onClick = { onPlayTrack(track, tracks) },
                            onLongClick = { onTrackLongPress(track) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            trailingRemove = onRemoveTrackFromCollection?.let { removeFn ->
                                { removeFn(track) }
                            },
                            leadingDragHandle = if (reorderable && onReorderTracks != null) {
                                {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .pointerInput(track.id) {
                                                detectDragGestures(
                                                    onDragStart = {
                                                        draggingIndex = index
                                                        dragOffsetY = 0f
                                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    },
                                                    onDrag = { change, dragAmount ->
                                                        change.consume()
                                                        dragOffsetY += dragAmount.y
                                                        val currentIdx = draggingIndex
                                                        val curList = latestTracks
                                                        if (currentIdx in curList.indices) {
                                                            if (dragOffsetY > rowHeightPx * 0.65f && currentIdx < curList.lastIndex) {
                                                                val mutable = curList.toMutableList()
                                                                val moved = mutable.removeAt(currentIdx)
                                                                mutable.add(currentIdx + 1, moved)
                                                                onReorderTracks(mutable)
                                                                draggingIndex = currentIdx + 1
                                                                dragOffsetY -= rowHeightPx
                                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            } else if (dragOffsetY < -rowHeightPx * 0.65f && currentIdx > 0) {
                                                                val mutable = curList.toMutableList()
                                                                val moved = mutable.removeAt(currentIdx)
                                                                mutable.add(currentIdx - 1, moved)
                                                                onReorderTracks(mutable)
                                                                draggingIndex = currentIdx - 1
                                                                dragOffsetY += rowHeightPx
                                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                            }
                                                        }
                                                    },
                                                    onDragEnd = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        draggingIndex = -1
                                                        dragOffsetY = 0f
                                                    },
                                                    onDragCancel = {
                                                        draggingIndex = -1
                                                        dragOffsetY = 0f
                                                    }
                                                )
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DragHandle,
                                            contentDescription = "Reorder track",
                                            tint = if (isDragging) lighting.specularHighlight else MutedInk,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            } else null
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun LibraryTrackRow(
    track: TrackEntity,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    trailingRemove: (() -> Unit)? = null,
    leadingDragHandle: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val lighting = LocalStudioLighting.current
    GlassmorphicCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("library_track_${track.id}"),
        cornerRadius = 18.dp,
        bloomCorner = GlassBloomCorner.BOTTOM_RIGHT,
        bloomIntensity = if (isCurrent) 1.05f else 0.40f,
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
            if (leadingDragHandle != null) {
                leadingDragHandle()
                Spacer(modifier = Modifier.width(4.dp))
            }

            TrackArtworkImage(
                track = track,
                modifier = Modifier.size(50.dp),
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
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${track.artist} · ${track.album}",
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            if (isPlaying) {
                LiveWaveformCanvas(
                    isPlaying = true,
                    barCount = 8,
                    modifier = Modifier
                        .width(22.dp)
                        .height(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            Column(horizontalAlignment = Alignment.End) {
                if (track.isRemote) {
                    YtRemoteBadge()
                } else {
                    AudioFormatBadge(format = track.audioFormat)
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = formatTimeMs(track.durationMs),
                    style = StudioMonoReadoutStyle,
                    color = MutedInk
                )
            }
            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    imageVector = if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = "Favorite ${track.title}",
                    tint = if (track.isFavorite) lighting.specularHighlight else MutedInk,
                    modifier = Modifier.size(18.dp)
                )
            }
            if (trailingRemove != null) {
                IconButton(
                    onClick = trailingRemove,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Remove ${track.title}",
                        tint = MutedInk,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun PlaylistNameDialog(
    title: String,
    confirmLabel: String,
    initialValue: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf(initialValue) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF0E1420),
        titleContentColor = LuminousWhite,
        textContentColor = SecondaryInk,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                placeholder = { Text("Playlist name") }
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty()) {
                        onConfirm(trimmed)
                        onDismiss()
                    }
                }
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberSwipeToDismissBoxState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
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

/**
 * "Up Next" Bottom Sheet showing the active track pinned on top followed by upcoming tracks
 * with drag-handle reordering, swipe-to-remove (with Undo snackbar), Shuffle Keep-Current,
 * Save Queue as Playlist, and Clear Queue.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpNextBottomSheet(
    queue: List<TrackEntity>,
    currentIndex: Int,
    isPlaying: Boolean,
    onDismiss: () -> Unit,
    onJumpToIndex: (Int) -> Unit,
    onMoveItem: (fromIndex: Int, toIndex: Int) -> Unit,
    onRemoveItem: (index: Int) -> Unit,
    onShuffleKeepCurrent: () -> Unit,
    onClearQueue: () -> Unit,
    onSaveQueueAsPlaylist: (String) -> Unit
) {
    val lighting = LocalStudioLighting.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val itemHeightPx = with(density) { 68.dp.toPx() }
    var showSaveDialog by remember { mutableStateOf(false) }

    val safeCurrentIdx = currentIndex.coerceIn(0, (queue.size - 1).coerceAtLeast(0))
    val currentTrack = queue.getOrNull(safeCurrentIdx)
    val upcomingEntries = remember(queue, safeCurrentIdx) {
        if (queue.isEmpty()) emptyList()
        else queue.mapIndexed { idx, t -> idx to t }.filter { it.first > safeCurrentIdx }
    }

    var draggedQueueIdx by remember { mutableIntStateOf(-1) }
    var dragAccumulatedY by remember { mutableFloatStateOf(0f) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MidnightSlate,
        contentColor = LuminousWhite
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp)
                .testTag("up_next_bottom_sheet")
        ) {
            // Header + Queue Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Up Next",
                        style = MaterialTheme.typography.headlineSmall,
                        color = LuminousWhite
                    )
                    Text(
                        text = "${queue.size} IN QUEUE · ${upcomingEntries.size} UPCOMING",
                        style = StudioMonoReadoutStyle,
                        color = SecondaryInk
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QueueMiniActionChip(
                        icon = Icons.Rounded.Shuffle,
                        label = "Shuffle",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onShuffleKeepCurrent()
                        },
                        testTag = "queue_shuffle_button"
                    )
                    QueueMiniActionChip(
                        icon = Icons.Rounded.Save,
                        label = "Save",
                        onClick = { showSaveDialog = true },
                        testTag = "queue_save_playlist_button"
                    )
                    QueueMiniActionChip(
                        icon = Icons.Rounded.ClearAll,
                        label = "Clear",
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onClearQueue()
                        },
                        testTag = "queue_clear_button"
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (currentTrack != null) {
                Text(
                    text = "NOW PLAYING",
                    style = StudioMonoReadoutStyle,
                    color = lighting.specularHighlight
                )
                Spacer(modifier = Modifier.height(6.dp))
                GlassmorphicCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    bloomCorner = GlassBloomCorner.BOTTOM_RIGHT,
                    bloomIntensity = 1.0f,
                    lightweight = true
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TrackArtworkImage(
                            track = currentTrack,
                            modifier = Modifier.size(44.dp),
                            cornerRadius = 10.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = currentTrack.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = lighting.specularHighlight,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (currentTrack.isRemote) {
                                    YtRemoteBadge()
                                }
                            }
                            Text(
                                text = currentTrack.artist,
                                style = MaterialTheme.typography.bodySmall,
                                color = SecondaryInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        LiveWaveformCanvas(
                            isPlaying = isPlaying,
                            barCount = 10,
                            modifier = Modifier
                                .width(34.dp)
                                .height(20.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "UPCOMING · DRAG HANDLE TO REORDER, SWIPE TO REMOVE",
                style = StudioMonoReadoutStyle,
                color = SecondaryInk
            )
            Spacer(modifier = Modifier.height(8.dp))

            if (upcomingEntries.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No upcoming tracks in queue. Long-press any track to add it.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MutedInk
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(
                        items = upcomingEntries,
                        key = { _, (qIdx, track) -> "${track.id}_$qIdx" },
                        contentType = { _, _ -> "queue_upcoming_item" }
                    ) { _, (queueIdx, track) ->
                        val isDragging = draggedQueueIdx == queueIdx
                        val latestQueueIdx by rememberUpdatedState(queueIdx)
                        val dismissState = rememberSwipeToDismissBoxState(
                            confirmValueChange = { value ->
                                if (value == SwipeToDismissBoxValue.EndToStart ||
                                    value == SwipeToDismissBoxValue.StartToEnd
                                ) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onRemoveItem(latestQueueIdx)
                                    true
                                } else {
                                    false
                                }
                            }
                        )

                        SwipeToDismissBox(
                            state = dismissState,
                            modifier = Modifier
                                .animateItem()
                                .zIndex(if (isDragging) 4f else 0f)
                                .graphicsLayer {
                                    if (isDragging) {
                                        translationY = dragAccumulatedY
                                        scaleX = 1.02f
                                        scaleY = 1.02f
                                    }
                                },
                            backgroundContent = {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(60.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(DangerRose.copy(alpha = 0.24f))
                                        .padding(horizontal = 18.dp),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "Remove from queue",
                                        tint = DangerRose
                                    )
                                }
                            },
                            content = {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (isDragging) lighting.primaryGlow.copy(alpha = 0.25f)
                                            else ElevatedGlassSurface.copy(alpha = 0.80f)
                                        )
                                        .border(
                                            1.dp,
                                            if (isDragging) lighting.specularHighlight.copy(alpha = 0.65f)
                                            else Color(0x1FFFFFFF),
                                            RoundedCornerShape(14.dp)
                                        )
                                        .clickable { onJumpToIndex(queueIdx) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp)
                                        .testTag("queue_item_$queueIdx"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TrackArtworkImage(
                                        track = track,
                                        modifier = Modifier.size(40.dp),
                                        cornerRadius = 9.dp
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = track.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                color = LuminousWhite,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (track.isRemote) {
                                                YtRemoteBadge()
                                            }
                                        }
                                        Text(
                                            text = track.artist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = SecondaryInk,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = formatTimeMs(track.durationMs),
                                        style = StudioMonoReadoutStyle,
                                        color = MutedInk
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .pointerInput(queue.size) {
                                                detectVerticalDragGestures(
                                                    onDragStart = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                        draggedQueueIdx = latestQueueIdx
                                                        dragAccumulatedY = 0f
                                                    },
                                                    onVerticalDrag = { change, dragAmount ->
                                                        change.consume()
                                                        dragAccumulatedY += dragAmount
                                                        val steps = (dragAccumulatedY / itemHeightPx).toInt()
                                                        if (steps != 0 && draggedQueueIdx >= 0) {
                                                            val target = (draggedQueueIdx + steps)
                                                                .coerceIn(safeCurrentIdx + 1, queue.lastIndex)
                                                            if (target != draggedQueueIdx) {
                                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                                onMoveItem(draggedQueueIdx, target)
                                                                draggedQueueIdx = target
                                                                dragAccumulatedY = 0f
                                                            }
                                                        }
                                                    },
                                                    onDragEnd = {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        draggedQueueIdx = -1
                                                        dragAccumulatedY = 0f
                                                    },
                                                    onDragCancel = {
                                                        draggedQueueIdx = -1
                                                        dragAccumulatedY = 0f
                                                    }
                                                )
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DragHandle,
                                            contentDescription = "Reorder ${track.title}",
                                            tint = SecondaryInk
                                        )
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    if (showSaveDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = MidnightSlate,
            title = { Text("Save Queue as Playlist", color = LuminousWhite) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("Playlist Name") },
                    placeholder = { Text("e.g., Midnight Session") }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = name.trim().isNotEmpty() && queue.isNotEmpty(),
                    onClick = {
                        onSaveQueueAsPlaylist(name.trim())
                        showSaveDialog = false
                    }
                ) {
                    Text("Save", color = lighting.specularHighlight)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) {
                    Text("Cancel", color = SecondaryInk)
                }
            }
        )
    }
}

@Composable
private fun QueueMiniActionChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    testTag: String
) {
    val lighting = LocalStudioLighting.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(ElevatedGlassSurface.copy(alpha = 0.85f))
            .border(1.dp, lighting.specularHighlight.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 7.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = lighting.specularHighlight,
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = label,
            style = StudioMonoReadoutStyle,
            color = LuminousWhite
        )
    }
}

/**
 * Long-press track context menu usable from anywhere in the app:
 * Play Next, Add to Queue, Add to Playlist, Toggle Favorite, Go to Artist, Go to Album.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackActionsBottomSheet(
    track: TrackEntity,
    playlists: List<PlaylistEntity>,
    onDismiss: () -> Unit,
    onPlayNext: (TrackEntity) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    onAddToPlaylist: (playlistId: Long, track: TrackEntity) -> Unit,
    onCreatePlaylistWithTrack: (name: String, track: TrackEntity) -> Unit,
    onGoToArtist: (String) -> Unit,
    onGoToAlbum: (String) -> Unit,
    onDeleteImported: ((TrackEntity) -> Unit)? = null
) {
    val lighting = LocalStudioLighting.current
    var showPlaylistPicker by remember { mutableStateOf(false) }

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
                .testTag("track_actions_sheet")
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TrackArtworkImage(
                    track = track,
                    modifier = Modifier.size(52.dp),
                    cornerRadius = 12.dp
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = LuminousWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${track.artist} · ${track.album}",
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                AudioFormatBadge(format = track.audioFormat)
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = Color(0x22FFFFFF))
            Spacer(modifier = Modifier.height(6.dp))

            SheetActionRow(
                icon = Icons.Rounded.PlaylistPlay,
                title = "Play Next",
                onClick = {
                    onPlayNext(track)
                    onDismiss()
                },
                testTag = "action_play_next"
            )
            SheetActionRow(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                title = "Add to Queue",
                onClick = {
                    onAddToQueue(track)
                    onDismiss()
                },
                testTag = "action_add_to_queue"
            )
            SheetActionRow(
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                title = "Add to Playlist",
                onClick = { showPlaylistPicker = true },
                testTag = "action_add_to_playlist"
            )
            SheetActionRow(
                icon = if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                title = if (track.isFavorite) "Remove from Favorites" else "Add to Favorites",
                tint = if (track.isFavorite) lighting.specularHighlight else LuminousWhite,
                onClick = {
                    onToggleFavorite(track)
                    onDismiss()
                },
                testTag = "action_toggle_favorite"
            )
            SheetActionRow(
                icon = Icons.Rounded.Person,
                title = "Go to Artist",
                subtitle = track.artist,
                onClick = {
                    onGoToArtist(track.artist)
                    onDismiss()
                },
                testTag = "action_go_to_artist"
            )
            SheetActionRow(
                icon = Icons.Rounded.Album,
                title = "Go to Album",
                subtitle = track.album,
                onClick = {
                    onGoToAlbum(track.album)
                    onDismiss()
                },
                testTag = "action_go_to_album"
            )
            if (!track.isDemo && onDeleteImported != null) {
                SheetActionRow(
                    icon = Icons.Rounded.DeleteOutline,
                    title = "Remove from Library",
                    tint = DangerRose,
                    onClick = {
                        onDeleteImported(track)
                        onDismiss()
                    },
                    testTag = "action_remove_imported"
                )
            }
        }
    }

    if (showPlaylistPicker) {
        AddToPlaylistDialog(
            track = track,
            playlists = playlists,
            onDismiss = { showPlaylistPicker = false },
            onSelectPlaylist = { playlistId ->
                onAddToPlaylist(playlistId, track)
                showPlaylistPicker = false
                onDismiss()
            },
            onCreateNew = { newName ->
                onCreatePlaylistWithTrack(newName, track)
                showPlaylistPicker = false
                onDismiss()
            }
        )
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    tint: Color = LuminousWhite,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = tint,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = tint
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun AddToPlaylistDialog(
    track: TrackEntity,
    playlists: List<PlaylistEntity>,
    onDismiss: () -> Unit,
    onSelectPlaylist: (Long) -> Unit,
    onCreateNew: (String) -> Unit
) {
    val lighting = LocalStudioLighting.current
    var creatingNew by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MidnightSlate,
        title = {
            Text(
                text = if (creatingNew) "New Playlist" else "Add to Playlist",
                color = LuminousWhite
            )
        },
        text = {
            if (creatingNew) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    singleLine = true,
                    label = { Text("Playlist Name") },
                    placeholder = { Text("e.g., Studio Reference") }
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(lighting.primaryGlow.copy(alpha = 0.20f))
                            .clickable { creatingNew = true }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Create new playlist",
                            tint = lighting.specularHighlight,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Create New Playlist", color = LuminousWhite)
                    }
                    if (playlists.isEmpty()) {
                        Text(
                            text = "No custom playlists yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MutedInk,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    } else {
                        playlists.forEach { playlist ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onSelectPlaylist(playlist.id) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = playlist.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = LuminousWhite,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (creatingNew) {
                TextButton(
                    enabled = newName.trim().isNotEmpty(),
                    onClick = { onCreateNew(newName.trim()) }
                ) {
                    Text("Create & Add", color = lighting.specularHighlight)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { if (creatingNew) creatingNew = false else onDismiss() }) {
                Text(if (creatingNew) "Back" else "Close", color = SecondaryInk)
            }
        }
    )
}

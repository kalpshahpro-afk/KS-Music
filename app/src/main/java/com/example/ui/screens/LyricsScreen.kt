package com.example.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.lyrics.LrcParser
import com.example.lyrics.LyricLine
import com.example.ui.components.GlassBloomCorner
import com.example.ui.components.GlassmorphicCard
import com.example.ui.theme.ElevatedGlassSurface
import com.example.ui.theme.LocalReduceEffects
import com.example.ui.theme.LocalStudioLighting
import com.example.ui.theme.LuminousWhite
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SecondaryInk
import com.example.ui.theme.StudioMonoReadoutStyle
import com.example.viewmodel.LyricsUiState
import kotlinx.coroutines.flow.StateFlow

@Composable
fun LyricsScreen(
    lyricsState: LyricsUiState,
    positionMsFlow: StateFlow<Long>,
    lyricsOverlayEnabled: Boolean,
    onlineLyricsEnabled: Boolean,
    onBack: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onAdjustOffset: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onToggleOverlay: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onImportLrcClick: () -> Unit,
    onOpenSettings: () -> Unit,
    bottomContentPadding: Dp,
    modifier: Modifier = Modifier
) {
    val lighting = LocalStudioLighting.current
    val haptic = LocalHapticFeedback.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(top = 10.dp)
            .testTag("lyrics_screen")
    ) {
        // Top Header (never recomposes on position ticks)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("lyrics_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = LuminousWhite
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = lyricsState.trackTitle.ifBlank { "Lyrics" },
                    style = MaterialTheme.typography.titleLarge,
                    color = LuminousWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = lyricsState.trackArtist.ifBlank { "No track selected" },
                        style = MaterialTheme.typography.bodySmall,
                        color = SecondaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (lyricsState.source.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(lighting.primaryGlow.copy(alpha = 0.22f))
                                .border(1.dp, lighting.specularHighlight.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = lyricsState.source.uppercase(),
                                style = StudioMonoReadoutStyle,
                                color = lighting.specularHighlight
                            )
                        }
                    }
                }
            }

            IconButton(
                onClick = onImportLrcClick,
                modifier = Modifier
                    .size(44.dp)
                    .testTag("lyrics_import_lrc_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.FileOpen,
                    contentDescription = "Load local .lrc file",
                    tint = SecondaryInk,
                    modifier = Modifier.size(21.dp)
                )
            }
            IconButton(
                onClick = onRefresh,
                modifier = Modifier
                    .size(44.dp)
                    .testTag("lyrics_refresh_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Refresh lyrics",
                    tint = SecondaryInk,
                    modifier = Modifier.size(21.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Control Strip (never recomposes on position ticks)
        GlassmorphicCard(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            cornerRadius = 18.dp,
            bloomCorner = GlassBloomCorner.TOP_RIGHT,
            bloomIntensity = 0.55f,
            lightweight = true
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Subtitles,
                            contentDescription = null,
                            tint = lighting.specularHighlight,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Now Playing Overlay",
                            style = MaterialTheme.typography.titleSmall,
                            color = LuminousWhite
                        )
                    }
                    Switch(
                        checked = lyricsOverlayEnabled,
                        onCheckedChange = onToggleOverlay,
                        modifier = Modifier.testTag("lyrics_overlay_toggle"),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = ObsidianCanvas,
                            checkedTrackColor = lighting.specularHighlight,
                            uncheckedThumbColor = SecondaryInk,
                            uncheckedTrackColor = ElevatedGlassSurface
                        )
                    )
                }

                if (lyricsState.isSynced) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "SYNC OFFSET",
                            style = StudioMonoReadoutStyle,
                            color = SecondaryInk
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OffsetStepButton(
                                icon = Icons.Rounded.Remove,
                                label = "-100ms",
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onAdjustOffset(-100L)
                                },
                                testTag = "lyrics_offset_minus"
                            )

                            val offsetText = if (lyricsState.offsetMs >= 0L) {
                                "+${lyricsState.offsetMs}ms"
                            } else {
                                "${lyricsState.offsetMs}ms"
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0x1CFFFFFF))
                                    .clickable(onClick = onResetOffset)
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("lyrics_offset_readout")
                            ) {
                                Text(
                                    text = offsetText,
                                    style = StudioMonoReadoutStyle,
                                    color = if (lyricsState.offsetMs != 0L) lighting.specularHighlight else LuminousWhite
                                )
                            }

                            OffsetStepButton(
                                icon = Icons.Rounded.Add,
                                label = "+100ms",
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onAdjustOffset(100L)
                                },
                                testTag = "lyrics_offset_plus"
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Main Lyrics Content Area
        when {
            lyricsState.isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            color = lighting.specularHighlight,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Searching lyrics…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SecondaryInk
                        )
                    }
                }
            }

            lyricsState.isSynced && lyricsState.syncedLines.isNotEmpty() -> {
                SyncedLyricsListSection(
                    trackId = lyricsState.trackId,
                    syncedLines = lyricsState.syncedLines,
                    offsetMs = lyricsState.offsetMs,
                    positionMsFlow = positionMsFlow,
                    onSeekTo = onSeekTo,
                    bottomContentPadding = bottomContentPadding,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            }

            lyricsState.plainLines.isNotEmpty() -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .testTag("lyrics_plain_list"),
                    contentPadding = PaddingValues(
                        start = 24.dp,
                        end = 24.dp,
                        top = 14.dp,
                        bottom = bottomContentPadding + 36.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "plain_header", contentType = "lyrics_header") {
                        Text(
                            text = "UNSYNCED LYRICS",
                            style = StudioMonoReadoutStyle,
                            color = lighting.specularHighlight
                        )
                    }
                    itemsIndexed(
                        items = lyricsState.plainLines,
                        key = { idx, _ -> "plain_$idx" },
                        contentType = { _, _ -> "plain_lyric_line" }
                    ) { _, line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.titleMedium,
                            color = LuminousWhite.copy(alpha = 0.90f)
                        )
                    }
                }
            }

            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lyrics,
                            contentDescription = null,
                            tint = lighting.primaryGlow.copy(alpha = 0.72f),
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = lyricsState.statusMessage
                                ?: "No lyrics found for this track.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SecondaryInk,
                            textAlign = TextAlign.Center
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            ActionChipPill(
                                icon = Icons.Rounded.FileOpen,
                                label = "Load .lrc File",
                                onClick = onImportLrcClick,
                                testTag = "lyrics_empty_load_lrc"
                            )
                            if (!onlineLyricsEnabled) {
                                ActionChipPill(
                                    icon = Icons.Rounded.Settings,
                                    label = "LRCLIB Settings",
                                    onClick = onOpenSettings,
                                    testTag = "lyrics_empty_open_settings"
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Isolated synced lyrics container: computes [activeIndex] via [derivedStateOf] from the
 * 10Hz [positionMsFlow] so only the previously active and newly active [SyncedLyricLineRow]
 * recompose when the active line actually changes!
 */
@Composable
private fun SyncedLyricsListSection(
    trackId: Long,
    syncedLines: List<LyricLine>,
    offsetMs: Long,
    positionMsFlow: StateFlow<Long>,
    onSeekTo: (Long) -> Unit,
    bottomContentPadding: Dp,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val positionMsState = positionMsFlow.collectAsStateWithLifecycle()

    val activeIndex by remember(syncedLines, offsetMs) {
        derivedStateOf {
            LrcParser.findActiveLineIndex(syncedLines, positionMsState.value, offsetMs)
        }
    }

    LaunchedEffect(activeIndex, trackId) {
        if (activeIndex >= 0 && syncedLines.isNotEmpty()) {
            val targetIdx = (activeIndex - 2).coerceAtLeast(0)
            listState.animateScrollToItem(targetIdx)
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.testTag("lyrics_synced_list"),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = 18.dp,
            bottom = bottomContentPadding + 48.dp
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        itemsIndexed(
            items = syncedLines,
            key = { idx, line -> "${idx}_${line.timestampMs}" },
            contentType = { _, _ -> "synced_lyric_line" }
        ) { index, line ->
            val isActive = index == activeIndex
            val isPast = activeIndex >= 0 && index < activeIndex
            val onLineClick = remember(line.timestampMs, offsetMs, onSeekTo) {
                {
                    val seekTarget = (line.timestampMs - offsetMs).coerceAtLeast(0L)
                    onSeekTo(seekTarget)
                }
            }
            SyncedLyricLineRow(
                index = index,
                text = line.text,
                isActive = isActive,
                isPast = isPast,
                onClick = onLineClick
            )
        }
    }
}

@Composable
private fun SyncedLyricLineRow(
    index: Int,
    text: String,
    isActive: Boolean,
    isPast: Boolean,
    onClick: () -> Unit
) {
    val lighting = LocalStudioLighting.current
    val reduceEffects = LocalReduceEffects.current
    val haptic = LocalHapticFeedback.current
    val shape = remember { RoundedCornerShape(16.dp) }

    val scale by animateFloatAsState(
        targetValue = if (isActive && !reduceEffects) 1.03f else 1.0f,
        animationSpec = spring(stiffness = 380f, dampingRatio = 0.8f),
        label = "lyricScale"
    )
    val textColor = when {
        isActive -> LuminousWhite
        isPast -> SecondaryInk.copy(alpha = 0.52f)
        else -> SecondaryInk.copy(alpha = 0.78f)
    }

    val activeHighlightModifier = if (isActive) {
        if (reduceEffects) {
            Modifier.background(lighting.primaryGlow.copy(alpha = 0.24f), shape)
        } else {
            Modifier.drawWithCache {
                val radiusPx = 16.dp.toPx()
                val brush = Brush.horizontalGradient(
                    colors = listOf(
                        lighting.primaryGlow.copy(alpha = 0.30f),
                        lighting.specularHighlight.copy(alpha = 0.14f),
                        Color.Transparent
                    )
                )
                onDrawBehind {
                    drawRoundRect(
                        brush = brush,
                        cornerRadius = CornerRadius(radiusPx, radiusPx)
                    )
                }
            }
        }
    } else {
        Modifier
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .then(activeHighlightModifier)
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("lyric_line_$index")
    ) {
        Text(
            text = text,
            style = if (isActive) {
                MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
            } else {
                MaterialTheme.typography.titleMedium
            },
            color = textColor
        )
    }
}

@Composable
private fun OffsetStepButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    testTag: String
) {
    val lighting = LocalStudioLighting.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(lighting.primaryGlow.copy(alpha = 0.18f))
            .border(1.dp, lighting.specularHighlight.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = lighting.specularHighlight,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = label,
            style = StudioMonoReadoutStyle,
            color = LuminousWhite
        )
    }
}

@Composable
private fun ActionChipPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    testTag: String
) {
    val lighting = LocalStudioLighting.current
    Row(
        modifier = Modifier
            .height(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(lighting.primaryGlow.copy(alpha = 0.22f))
            .border(1.dp, lighting.specularHighlight.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = lighting.specularHighlight,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = LuminousWhite
        )
    }
}

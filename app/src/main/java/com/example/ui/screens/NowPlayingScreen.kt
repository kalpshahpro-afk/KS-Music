package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.example.R
import com.example.lyrics.LrcParser
import com.example.ui.components.AudioFormatBadge
import com.example.ui.components.LiveWaveformCanvas
import com.example.ui.components.LuminousPlayButton
import com.example.ui.components.TrackArtworkImage
import com.example.ui.components.YtRemoteBadge
import com.example.ui.components.formatCountdownMs
import com.example.ui.components.formatTimeMs
import com.example.ui.components.pressScale
import com.example.ui.theme.LocalReduceEffects
import com.example.ui.theme.LocalStudioLighting
import com.example.ui.theme.LuminousWhite
import com.example.ui.theme.MutedInk
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SecondaryInk
import com.example.ui.theme.StudioMonoReadoutStyle
import com.example.viewmodel.LyricsUiState
import com.example.viewmodel.PlaybackUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun NowPlayingScreen(
    playbackState: PlaybackUiState,
    positionMsFlow: StateFlow<Long>,
    sleepTimerRemainingMsFlow: StateFlow<Long?>,
    lyricsState: LyricsUiState,
    eqEnabled: Boolean,
    activePresetName: String,
    lyricsOverlayEnabled: Boolean = false,
    hasActivePlaybackOptions: Boolean = false,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekByDelta: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenSleepTimer: () -> Unit = {},
    onOpenPlaybackOptions: () -> Unit = {},
    onCollapseToMiniPlayer: () -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    bottomContentPadding: Dp,
    modifier: Modifier = Modifier
) {
    val lighting = LocalStudioLighting.current
    val reduceEffects = LocalReduceEffects.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val track = playbackState.currentTrack
    val durationMs = playbackState.durationMs.coerceAtLeast(1L)

    // Swipe-down collapse translation
    var collapseDragY by remember { mutableFloatStateOf(0f) }

    // Album art horizontal swipe parallax state
    val artSwipeOffsetX = remember { Animatable(0f) }

    // Double-tap seek indicator (-1 = rewind 10s, +1 = forward 10s, 0 = none)
    var seekRippleDir by remember { mutableIntStateOf(0) }
    var seekRippleCounter by remember { mutableIntStateOf(0) }
    val rippleRadiusAnim = remember { Animatable(0f) }

    LaunchedEffect(seekRippleCounter) {
        if (seekRippleDir != 0) {
            rippleRadiusAnim.snapTo(0.15f)
            rippleRadiusAnim.animateTo(1f, animationSpec = spring(stiffness = 280f, dampingRatio = 0.85f))
            delay(520L)
            seekRippleDir = 0
        }
    }

    val artSharedModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null && track != null) {
        with(sharedTransitionScope) {
            Modifier.sharedElement(
                state = rememberSharedContentState(key = "shared_artwork_${track.id}"),
                animatedVisibilityScope = animatedVisibilityScope
            )
        }
    } else {
        Modifier
    }

    val titleSharedModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null && track != null) {
        with(sharedTransitionScope) {
            Modifier.sharedBounds(
                sharedContentState = rememberSharedContentState(key = "shared_title_${track.id}"),
                animatedVisibilityScope = animatedVisibilityScope
            )
        }
    } else {
        Modifier
    }

    val artGlowModifier = if (reduceEffects) {
        Modifier
    } else {
        Modifier.drawWithCache {
            val centerOffset = Offset(size.width / 2f, size.height / 2f)
            val brush = Brush.radialGradient(
                colors = listOf(
                    lighting.primaryGlow.copy(alpha = 0.42f),
                    lighting.secondaryGlow.copy(alpha = 0.18f),
                    Color.Transparent
                ),
                center = centerOffset,
                radius = (size.maxDimension * 0.72f).coerceAtLeast(1f)
            )
            onDrawBehind { drawCircle(brush = brush) }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .graphicsLayer {
                translationY = collapseDragY.coerceAtLeast(0f)
                val progress = (collapseDragY / 420f).coerceIn(0f, 1f)
                scaleX = 1f - progress * 0.06f
                scaleY = 1f - progress * 0.06f
            }
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(top = 10.dp, bottom = bottomContentPadding)
            .testTag("now_playing_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Swipe-down collapse handle & top metadata bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onVerticalDrag = { change, dragAmount ->
                            if (dragAmount > 0f || collapseDragY > 0f) {
                                change.consume()
                                collapseDragY = (collapseDragY + dragAmount).coerceAtLeast(0f)
                            }
                        },
                        onDragEnd = {
                            if (collapseDragY > 110f) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onCollapseToMiniPlayer()
                            }
                            collapseDragY = 0f
                        },
                        onDragCancel = { collapseDragY = 0f }
                    )
                },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onCollapseToMiniPlayer,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("now_playing_collapse_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Collapse Now Playing",
                        tint = SecondaryInk,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column {
                    Text(
                        text = "NOW PLAYING",
                        style = StudioMonoReadoutStyle,
                        color = SecondaryInk
                    )
                    if (track != null) {
                        Text(
                            text = track.album,
                            style = MaterialTheme.typography.titleSmall,
                            color = LuminousWhite,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val eqInteraction = remember { MutableInteractionSource() }
                Row(
                    modifier = Modifier
                        .pressScale(eqInteraction, 0.94f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (eqEnabled) lighting.primaryGlow.copy(alpha = 0.22f)
                            else Color(0x1CFFFFFF)
                        )
                        .border(
                            1.dp,
                            if (eqEnabled) lighting.specularHighlight.copy(alpha = 0.50f)
                            else Color(0x28FFFFFF),
                            RoundedCornerShape(14.dp)
                        )
                        .clickable(
                            interactionSource = eqInteraction,
                            indication = null,
                            onClick = onOpenEqualizer
                        )
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                        .testTag("now_playing_eq_shortcut"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Equalizer,
                        contentDescription = stringResource(R.string.cd_open_equalizer),
                        tint = if (eqEnabled) lighting.specularHighlight else MutedInk,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (eqEnabled) activePresetName else "EQ OFF",
                        style = StudioMonoReadoutStyle,
                        color = LuminousWhite
                    )
                }
            }
        }

        // Isolated Sleep Timer Countdown Chip (only this leaf recomposes at 1Hz while timer active)
        if (playbackState.isSleepTimerActive) {
            Spacer(modifier = Modifier.height(10.dp))
            NowPlayingSleepCountdownChip(
                endOfTrack = playbackState.sleepTimerEndOfTrack,
                remainingMsFlow = sleepTimerRemainingMsFlow,
                onClick = onOpenSleepTimer
            )
            Spacer(modifier = Modifier.height(8.dp))
        } else {
            Spacer(modifier = Modifier.height(16.dp))
        }

        // Album Artwork (600px explicit Coil decode size)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 310.dp)
                .aspectRatio(1f)
                .then(artGlowModifier)
                .pointerInput(track?.id) {
                    detectTapGestures(
                        onDoubleTap = { offset ->
                            val isRightHalf = offset.x >= size.width / 2f
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (isRightHalf) {
                                onSeekByDelta(10_000L)
                                seekRippleDir = 1
                            } else {
                                onSeekByDelta(-10_000L)
                                seekRippleDir = -1
                            }
                            seekRippleCounter++
                        }
                    )
                }
                .pointerInput(track?.id) {
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            scope.launch {
                                artSwipeOffsetX.snapTo(
                                    (artSwipeOffsetX.value + dragAmount).coerceIn(-280f, 280f)
                                )
                            }
                        },
                        onDragEnd = {
                            val offset = artSwipeOffsetX.value
                            scope.launch {
                                when {
                                    offset < -115f -> {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onSkipNext()
                                    }
                                    offset > 115f -> {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onSkipPrevious()
                                    }
                                }
                                artSwipeOffsetX.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(dampingRatio = 0.68f, stiffness = 340f)
                                )
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                artSwipeOffsetX.animateTo(
                                    targetValue = 0f,
                                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 360f)
                                )
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize(0.92f)
                    .graphicsLayer {
                        val dx = artSwipeOffsetX.value
                        translationX = dx
                        rotationZ = (dx / 40f).coerceIn(-6f, 6f)
                        val shrink = (kotlin.math.abs(dx) / 1400f).coerceIn(0f, 0.08f)
                        scaleX = 1f - shrink
                        scaleY = 1f - shrink
                    }
                    .then(artSharedModifier)
                    .clip(RoundedCornerShape(26.dp))
                    .testTag("now_playing_artwork")
            ) {
                TrackArtworkImage(
                    track = track,
                    modifier = Modifier.fillMaxSize(),
                    cornerRadius = 26.dp,
                    decodeSizePx = 600
                )

                // Isolated Synced Lyrics Overlay leaf (only recomposes when active line changes)
                if (lyricsOverlayEnabled && lyricsState.isSynced && lyricsState.syncedLines.isNotEmpty()) {
                    NowPlayingLyricsOverlayLeaf(
                        lyricsState = lyricsState,
                        positionMsFlow = positionMsFlow,
                        onOpenLyrics = onOpenLyrics,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }

                // Double-tap Seek -10s / +10s radial ripple + glowing badge overlay
                androidx.compose.animation.AnimatedVisibility(
                    visible = seekRippleDir != 0,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.fillMaxSize()
                ) {
                    val isForward = seekRippleDir > 0
                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .drawWithCache {
                                    val centerX = if (isForward) size.width * 0.78f else size.width * 0.22f
                                    val centerY = size.height / 2f
                                    val baseR = (size.minDimension * 0.62f).coerceAtLeast(1f)
                                    val rippleBrush = Brush.radialGradient(
                                        colors = listOf(
                                            lighting.specularHighlight.copy(alpha = 0.42f),
                                            lighting.primaryGlow.copy(alpha = 0.16f),
                                            Color.Transparent
                                        ),
                                        center = Offset.Zero,
                                        radius = baseR
                                    )
                                    onDrawBehind {
                                        val s = rippleRadiusAnim.value.coerceAtLeast(0.05f)
                                        withTransform({
                                            translate(left = centerX, top = centerY)
                                            scale(scaleX = s, scaleY = s, pivot = Offset.Zero)
                                        }) {
                                            drawCircle(
                                                brush = rippleBrush,
                                                radius = baseR,
                                                center = Offset.Zero
                                            )
                                        }
                                    }
                                }
                        )
                        Column(
                            modifier = Modifier
                                .align(if (isForward) Alignment.CenterEnd else Alignment.CenterStart)
                                .padding(horizontal = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = if (isForward) Icons.Rounded.FastForward else Icons.Rounded.FastRewind,
                                contentDescription = if (isForward) "Seek forward 10 seconds" else "Seek back 10 seconds",
                                tint = LuminousWhite,
                                modifier = Modifier.size(30.dp)
                            )
                            Text(
                                text = if (isForward) "+10s" else "-10s",
                                style = StudioMonoReadoutStyle,
                                color = LuminousWhite
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Draw-phase RMS Waveform Visualizer (shared StudioWaveformClock, zero recompositions)
        LiveWaveformCanvas(
            isPlaying = playbackState.isPlaying,
            barCount = 28,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 320.dp)
                .height(34.dp)
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Track Title, Artist, Favorite Heart, and Format Badge
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = track?.title ?: "Select a Track",
                        style = MaterialTheme.typography.headlineSmall,
                        color = LuminousWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .then(titleSharedModifier)
                    )
                    if (track != null) {
                        Spacer(modifier = Modifier.width(8.dp))
                        if (track.isRemote) {
                            YtRemoteBadge()
                        } else {
                            AudioFormatBadge(format = track.audioFormat)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = track?.artist ?: "KS Music Studio",
                    style = MaterialTheme.typography.bodyMedium,
                    color = SecondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (track != null) {
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleFavorite()
                    },
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("now_playing_favorite")
                ) {
                    Icon(
                        imageVector = if (track.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = "Toggle Favorite",
                        tint = if (track.isFavorite) lighting.specularHighlight else SecondaryInk,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Isolated Seek Bar + Timestamp leaf (ONLY this section reads 10Hz positionMsFlow!)
        NowPlayingSeekSection(
            positionMsFlow = positionMsFlow,
            durationMs = durationMs,
            rawDurationMs = playbackState.durationMs,
            onSeekTo = onSeekTo,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Transport Controls Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 380.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onToggleShuffle,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("now_playing_shuffle")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = stringResource(R.string.cd_shuffle),
                    tint = if (playbackState.shuffleEnabled) lighting.specularHighlight else MutedInk,
                    modifier = Modifier.size(22.dp)
                )
            }

            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSkipPrevious()
                },
                modifier = Modifier
                    .size(52.dp)
                    .testTag("now_playing_previous")
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = stringResource(R.string.cd_previous),
                    tint = LuminousWhite,
                    modifier = Modifier.size(32.dp)
                )
            }

            LuminousPlayButton(
                isPlaying = playbackState.isPlaying,
                onClick = onTogglePlayPause,
                size = 78.dp,
                iconSize = 36.dp,
                testTag = "now_playing_play_pause"
            )

            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSkipNext()
                },
                modifier = Modifier
                    .size(52.dp)
                    .testTag("now_playing_next")
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = stringResource(R.string.cd_next),
                    tint = LuminousWhite,
                    modifier = Modifier.size(32.dp)
                )
            }

            val repeatIcon = if (playbackState.repeatMode == Player.REPEAT_MODE_ONE) {
                Icons.Rounded.RepeatOne
            } else {
                Icons.Rounded.Repeat
            }
            val repeatActive = playbackState.repeatMode != Player.REPEAT_MODE_OFF

            IconButton(
                onClick = onCycleRepeat,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("now_playing_repeat")
            ) {
                Icon(
                    imageVector = repeatIcon,
                    contentDescription = stringResource(R.string.cd_repeat),
                    tint = if (repeatActive) lighting.specularHighlight else MutedInk,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Studio Utility Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            NowPlayingUtilityPill(
                icon = Icons.Rounded.Lyrics,
                label = "Lyrics",
                highlighted = lyricsOverlayEnabled,
                onClick = onOpenLyrics,
                modifier = Modifier
                    .weight(1f)
                    .testTag("now_playing_lyrics_button")
            )
            NowPlayingUtilityPill(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                label = "Queue (${playbackState.queue.size})",
                highlighted = false,
                onClick = onOpenQueue,
                modifier = Modifier
                    .weight(1f)
                    .testTag("now_playing_queue_button")
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            NowPlayingUtilityPill(
                icon = Icons.Rounded.Bedtime,
                label = if (playbackState.isSleepTimerActive) "Timer On" else "Sleep Timer",
                highlighted = playbackState.isSleepTimerActive,
                onClick = onOpenSleepTimer,
                modifier = Modifier
                    .weight(1f)
                    .testTag("now_playing_sleep_timer_button")
            )
            NowPlayingUtilityPill(
                icon = Icons.Rounded.Tune,
                label = "Options",
                highlighted = hasActivePlaybackOptions,
                onClick = onOpenPlaybackOptions,
                modifier = Modifier
                    .weight(1f)
                    .testTag("now_playing_options_button")
            )
        }
    }
}

@Composable
private fun NowPlayingSleepCountdownChip(
    endOfTrack: Boolean,
    remainingMsFlow: StateFlow<Long?>,
    onClick: () -> Unit
) {
    val lighting = LocalStudioLighting.current
    val remainingMs by remainingMsFlow.collectAsStateWithLifecycle()

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(lighting.primaryGlow.copy(alpha = 0.24f))
            .border(1.dp, lighting.specularHighlight.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .testTag("now_playing_sleep_countdown_chip"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Bedtime,
            contentDescription = "Active sleep timer",
            tint = lighting.specularHighlight,
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = if (endOfTrack) {
                "SLEEP · END OF TRACK"
            } else {
                "SLEEP · ${formatCountdownMs(remainingMs ?: 0L)}"
            },
            style = StudioMonoReadoutStyle,
            color = LuminousWhite
        )
    }
}

@Composable
private fun NowPlayingLyricsOverlayLeaf(
    lyricsState: LyricsUiState,
    positionMsFlow: StateFlow<Long>,
    onOpenLyrics: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lighting = LocalStudioLighting.current
    val posState = positionMsFlow.collectAsStateWithLifecycle()
    val activeLineText by remember(lyricsState.syncedLines, lyricsState.offsetMs) {
        derivedStateOf {
            val idx = LrcParser.findActiveLineIndex(
                lyricsState.syncedLines,
                posState.value,
                lyricsState.offsetMs
            )
            lyricsState.syncedLines.getOrNull(idx)?.text
        }
    }
    val text = activeLineText
    if (!text.isNullOrBlank()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .background(ObsidianCanvas.copy(alpha = 0.80f))
                .clickable(onClick = onOpenLyrics)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium,
                color = lighting.specularHighlight,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun NowPlayingSeekSection(
    positionMsFlow: StateFlow<Long>,
    durationMs: Long,
    rawDurationMs: Long,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val lighting = LocalStudioLighting.current
    val positionMsState = positionMsFlow.collectAsStateWithLifecycle()

    var isSeeking by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val displayedSeconds by remember(durationMs) {
        derivedStateOf {
            val ms = if (isSeeking) (dragFraction * durationMs).toLong() else positionMsState.value
            (ms / 1000L).coerceAtLeast(0L)
        }
    }

    Column(modifier = modifier) {
        LuminousSeekBar(
            fractionProvider = {
                if (isSeeking) dragFraction
                else (positionMsState.value.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            },
            onPreviewFraction = { frac ->
                isSeeking = true
                dragFraction = frac
            },
            onCommitFraction = { frac ->
                isSeeking = false
                onSeekTo((frac * durationMs).toLong())
            },
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = formatTimeMs(displayedSeconds * 1000L),
                style = StudioMonoReadoutStyle,
                color = lighting.specularHighlight
            )
            Text(
                text = formatTimeMs(rawDurationMs),
                style = StudioMonoReadoutStyle,
                color = SecondaryInk
            )
        }
    }
}

@Composable
private fun NowPlayingUtilityPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lighting = LocalStudioLighting.current
    val interactionSource = remember { MutableInteractionSource() }
    val shape = remember { RoundedCornerShape(16.dp) }
    Row(
        modifier = modifier
            .height(44.dp)
            .pressScale(interactionSource, 0.95f)
            .clip(shape)
            .background(if (highlighted) lighting.primaryGlow.copy(alpha = 0.24f) else Color(0x1EFFFFFF))
            .border(
                1.dp,
                if (highlighted) lighting.specularHighlight.copy(alpha = 0.55f)
                else lighting.specularHighlight.copy(alpha = 0.25f),
                shape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = lighting.specularHighlight,
            modifier = Modifier.size(17.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = StudioMonoReadoutStyle,
            color = LuminousWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun LuminousSeekBar(
    fractionProvider: () -> Float,
    onPreviewFraction: (Float) -> Unit,
    onCommitFraction: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val lighting = LocalStudioLighting.current
    val reduceEffects = LocalReduceEffects.current
    val latestPreview by rememberUpdatedState(onPreviewFraction)
    val latestCommit by rememberUpdatedState(onCommitFraction)
    var currentDragFrac by remember { mutableFloatStateOf(0f) }

    // Draw-phase fraction read: position updates invalidate ONLY draw, never recomposing parent!
    Canvas(
        modifier = modifier
            .height(36.dp)
            .testTag("now_playing_seek_bar")
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    latestCommit(frac)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        currentDragFrac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                        latestPreview(currentDragFrac)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        currentDragFrac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        latestPreview(currentDragFrac)
                    },
                    onDragEnd = { latestCommit(currentDragFrac) },
                    onDragCancel = { latestCommit(currentDragFrac) }
                )
            }
    ) {
        val fraction = fractionProvider().coerceIn(0f, 1f)
        val padX = 12.dp.toPx()
        val trackW = (size.width - padX * 2f).coerceAtLeast(1f)
        val midY = size.height / 2f
        val thumbX = padX + fraction * trackW

        drawLine(
            color = Color(0x389FB5D1),
            start = Offset(padX, midY),
            end = Offset(padX + trackW, midY),
            strokeWidth = 3.5.dp.toPx(),
            cap = StrokeCap.Round
        )

        if (!reduceEffects) {
            drawLine(
                color = lighting.primaryGlow.copy(alpha = 0.42f),
                start = Offset(padX, midY),
                end = Offset(thumbX, midY),
                strokeWidth = 7.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
        drawLine(
            color = LuminousWhite,
            start = Offset(padX, midY),
            end = Offset(thumbX, midY),
            strokeWidth = 3.5.dp.toPx(),
            cap = StrokeCap.Round
        )

        if (!reduceEffects) {
            drawCircle(
                color = lighting.primaryGlow.copy(alpha = 0.28f),
                radius = 14.dp.toPx(),
                center = Offset(thumbX, midY)
            )
        }
        drawCircle(
            color = ObsidianCanvas,
            radius = 8.dp.toPx(),
            center = Offset(thumbX, midY)
        )
        drawCircle(
            color = LuminousWhite,
            radius = 8.dp.toPx(),
            center = Offset(thumbX, midY),
            style = Stroke(width = 2.2.dp.toPx())
        )
    }
}

package com.example.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.outlined.Equalizer
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.Immutable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.TrackEntity
import com.example.ui.theme.ElevatedGlassSurface
import com.example.ui.theme.LocalReduceEffects
import com.example.ui.theme.LocalStudioLighting
import com.example.ui.theme.LuminousWhite
import com.example.ui.theme.MutedInk
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.SecondaryInk

object KsRoutes {
    const val HOME = "home"
    const val LIBRARY = "library"
    const val NOW_PLAYING = "now_playing"
    const val EQUALIZER = "equalizer"
    const val LYRICS = "lyrics"
    const val SETTINGS = "settings"
}

@Immutable
data class StudioNavTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

val STUDIO_NAV_TABS = listOf(
    StudioNavTab(KsRoutes.HOME, R.string.nav_home, Icons.Rounded.Home, Icons.Outlined.Home, "nav_tab_home"),
    StudioNavTab(KsRoutes.LIBRARY, R.string.nav_library, Icons.Rounded.LibraryMusic, Icons.Outlined.LibraryMusic, "nav_tab_library"),
    StudioNavTab(KsRoutes.NOW_PLAYING, R.string.nav_now_playing, Icons.Rounded.MusicNote, Icons.Outlined.MusicNote, "nav_tab_now_playing"),
    StudioNavTab(KsRoutes.EQUALIZER, R.string.nav_equalizer, Icons.Rounded.Equalizer, Icons.Outlined.Equalizer, "nav_tab_equalizer")
)

/**
 * Persistent frosted pill mini-player bar with:
 * - Swipe-up gesture to expand into Now Playing (paired with SharedTransitionLayout shared elements)
 * - Draw-phase vertical waveform
 * - Morphing circular Play/Pause, Next, and Queue sheet trigger
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun StudioMiniPlayer(
    track: TrackEntity,
    isPlaying: Boolean,
    onOpenNowPlaying: () -> Unit,
    onOpenQueue: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    val artSharedModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
        with(sharedTransitionScope) {
            Modifier.sharedElement(
                state = rememberSharedContentState(key = "shared_artwork_${track.id}"),
                animatedVisibilityScope = animatedVisibilityScope
            )
        }
    } else {
        Modifier
    }

    val titleSharedModifier = if (sharedTransitionScope != null && animatedVisibilityScope != null) {
        with(sharedTransitionScope) {
            Modifier.sharedBounds(
                sharedContentState = rememberSharedContentState(key = "shared_title_${track.id}"),
                animatedVisibilityScope = animatedVisibilityScope
            )
        }
    } else {
        Modifier
    }

    GlassmorphicCard(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .graphicsLayer {
                translationY = dragOffsetY.coerceIn(-48f, 12f)
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onVerticalDrag = { change, dragAmount ->
                        if (dragAmount < 0f || dragOffsetY < 0f) {
                            change.consume()
                            dragOffsetY = (dragOffsetY + dragAmount).coerceIn(-120f, 12f)
                        }
                    },
                    onDragEnd = {
                        if (dragOffsetY < -44f) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenNowPlaying()
                        }
                        dragOffsetY = 0f
                    },
                    onDragCancel = { dragOffsetY = 0f }
                )
            }
            .testTag("persistent_mini_player"),
        cornerRadius = 24.dp,
        bloomCorner = GlassBloomCorner.BOTTOM_RIGHT,
        bloomIntensity = 1.05f,
        lightweight = true,
        onClick = onOpenNowPlaying
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TrackArtworkImage(
                track = track,
                modifier = Modifier
                    .size(42.dp)
                    .then(artSharedModifier),
                cornerRadius = 11.dp
            )

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = LuminousWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = titleSharedModifier
                )
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = SecondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(6.dp))

            LiveWaveformCanvas(
                isPlaying = isPlaying,
                barCount = 12,
                modifier = Modifier
                    .width(42.dp)
                    .height(24.dp)
            )

            Spacer(modifier = Modifier.width(6.dp))

            IconButton(
                onClick = onOpenQueue,
                modifier = Modifier
                    .size(38.dp)
                    .testTag("mini_player_queue_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = "Open Up Next Queue",
                    tint = SecondaryInk,
                    modifier = Modifier.size(20.dp)
                )
            }

            LuminousPlayButton(
                isPlaying = isPlaying,
                onClick = onTogglePlayPause,
                size = 42.dp,
                iconSize = 20.dp,
                testTag = "mini_player_play_pause"
            )

            IconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSkipNext()
                },
                modifier = Modifier
                    .size(40.dp)
                    .testTag("mini_player_next")
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = stringResource(R.string.cd_next),
                    tint = LuminousWhite.copy(alpha = 0.88f)
                )
            }
        }
    }
}

@Composable
fun StudioBottomNavBar(
    currentRoute: String?,
    onSelectRoute: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, ObsidianCanvas.copy(alpha = 0.94f), ObsidianCanvas)
                )
            )
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        STUDIO_NAV_TABS.forEach { tab ->
            val selected = currentRoute == tab.route
            CircularGlassNavItem(
                tab = tab,
                selected = selected,
                onClick = { onSelectRoute(tab.route) }
            )
        }
    }
}

@Composable
fun StudioNavigationRail(
    currentRoute: String?,
    onSelectRoute: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .width(88.dp)
            .background(ObsidianCanvas.copy(alpha = 0.92f))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically)
    ) {
        STUDIO_NAV_TABS.forEach { tab ->
            CircularGlassNavItem(
                tab = tab,
                selected = currentRoute == tab.route,
                onClick = { onSelectRoute(tab.route) }
            )
        }
    }
}

@Composable
private fun CircularGlassNavItem(
    tab: StudioNavTab,
    selected: Boolean,
    onClick: () -> Unit
) {
    val lighting = LocalStudioLighting.current
    val reduceEffects = LocalReduceEffects.current
    val label = stringResource(tab.labelRes)
    val interactionSource = remember { MutableInteractionSource() }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .pressScale(interactionSource, pressedScale = 0.93f)
            .clip(RoundedCornerShape(16.dp))
            .clickable(
                role = Role.Tab,
                interactionSource = interactionSource,
                indication = ripple(bounded = false, color = lighting.specularHighlight),
                onClick = onClick
            )
            .minimumInteractiveComponentSize()
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .testTag(tab.testTag)
    ) {
        val selectedSurfaceModifier = if (selected && !reduceEffects) {
            Modifier.drawWithCache {
                val brush = Brush.radialGradient(
                    colors = listOf(
                        lighting.specularHighlight.copy(alpha = 0.45f),
                        lighting.primaryGlow.copy(alpha = 0.18f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.78f, size.height * 0.82f),
                    radius = (size.minDimension * 0.9f).coerceAtLeast(1f)
                )
                onDrawBehind { drawCircle(brush = brush) }
            }
        } else if (selected) {
            Modifier.background(lighting.primaryGlow.copy(alpha = 0.22f))
        } else {
            Modifier
        }

        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(
                    if (selected) ElevatedGlassSurface.copy(alpha = 0.92f)
                    else ElevatedGlassSurface.copy(alpha = 0.50f)
                )
                .then(selectedSurfaceModifier)
                .border(
                    width = if (selected) 1.2.dp else 0.8.dp,
                    color = if (selected) lighting.specularHighlight.copy(alpha = 0.65f)
                    else Color(0x24FFFFFF),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                contentDescription = label,
                tint = if (selected) LuminousWhite else SecondaryInk.copy(alpha = 0.75f),
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
            color = if (selected) LuminousWhite else MutedInk,
            maxLines = 1
        )
    }
}

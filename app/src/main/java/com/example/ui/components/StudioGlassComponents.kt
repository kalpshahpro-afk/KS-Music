package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import com.example.R
import com.example.audio.StudioDspBridge
import com.example.data.TrackEntity
import com.example.ui.theme.AlbumArtLightingExtractor
import com.example.ui.theme.DynamicAccentPalette
import com.example.ui.theme.ElevatedGlassSurface
import com.example.ui.theme.LocalReduceEffects
import com.example.ui.theme.LocalStudioLighting
import com.example.ui.theme.LuminousWhite
import com.example.ui.theme.MidnightSlate
import com.example.ui.theme.ObsidianCanvas
import com.example.ui.theme.StudioMonoReadoutStyle
import java.io.File

enum class GlassBloomCorner {
    BOTTOM_RIGHT,
    TOP_RIGHT,
    TOP_LEFT,
    CENTER_BOTTOM
}

/**
 * Single shared draw-phase frame clock for ALL [LiveWaveformCanvas] instances across the app.
 * Replaces per-canvas `withFrameNanos` coroutines so at most ONE frame ticker runs when
 * foregrounded + playing + effects enabled, and ZERO coroutines run when paused or backgrounded.
 */
object StudioWaveformClock {
    private val _frameTickNanos = mutableLongStateOf(0L)
    val frameTickNanos: Long
        get() = _frameTickNanos.longValue

    internal fun advance(nanos: Long) {
        _frameTickNanos.longValue = nanos
    }
}

@Composable
fun StudioWaveformClockDriver(
    isPlaying: Boolean,
    isForeground: Boolean,
    reduceEffects: Boolean
) {
    val hasVisibleWaveform by StudioDspBridge.hasVisibleWaveform.collectAsStateWithLifecycle()

    LaunchedEffect(isPlaying, isForeground, reduceEffects, hasVisibleWaveform) {
        if (!isForeground || reduceEffects || !hasVisibleWaveform) return@LaunchedEffect
        if (isPlaying) {
            while (true) {
                withFrameNanos { nanos ->
                    StudioWaveformClock.advance(nanos)
                }
            }
        } else {
            // Bounded settle frames after pause, then completely stop ticking
            repeat(24) {
                withFrameNanos { nanos ->
                    StudioWaveformClock.advance(nanos)
                }
            }
        }
    }
}

/**
 * Subtle tactile press-scale spring modifier for interactive studio controls.
 */
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 0.96f
): Modifier = composed {
    val reduceEffects = LocalReduceEffects.current
    if (reduceEffects) return@composed this
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = spring(stiffness = 500f, dampingRatio = 0.72f),
        label = "pressScale"
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Single full-screen obsidian ambient studio backdrop with cached radial brushes
 * ([drawWithCache]) and GPU [graphicsLayer] alpha cross-fade ONLY when the active
 * track's lighting palette changes. Zero recompositions during cross-fade; instant
 * flat fallback when [LocalReduceEffects] is enabled.
 */
@Composable
fun StudioAmbientBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val lighting = LocalStudioLighting.current
    val reduceEffects = LocalReduceEffects.current

    var previousPalette by remember { mutableStateOf(lighting) }
    var currentPalette by remember { mutableStateOf(lighting) }
    val fadeProgress = remember { Animatable(1f) }

    LaunchedEffect(lighting, reduceEffects) {
        if (lighting != currentPalette) {
            previousPalette = currentPalette
            currentPalette = lighting
            if (reduceEffects) {
                fadeProgress.snapTo(1f)
            } else {
                fadeProgress.snapTo(0f)
                fadeProgress.animateTo(1f, animationSpec = tween(durationMillis = 550))
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianCanvas)
    ) {
        if (!reduceEffects) {
            // Outgoing palette layer (only drawn during the 550ms track-change cross-fade)
            if (previousPalette != currentPalette) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = (1f - fadeProgress.value).coerceIn(0f, 1f) }
                        .ambientLightingLayer(previousPalette)
                )
            }
            // Active palette layer with cached radial gradient brushes
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = fadeProgress.value.coerceIn(0f, 1f) }
                    .ambientLightingLayer(currentPalette)
            )
        }
        content()
    }
}

private fun Modifier.ambientLightingLayer(palette: DynamicAccentPalette): Modifier =
    drawWithCache {
        val topRightBrush = Brush.radialGradient(
            colors = listOf(
                palette.primaryGlow.copy(alpha = 0.22f),
                palette.secondaryGlow.copy(alpha = 0.08f),
                Color.Transparent
            ),
            center = Offset(size.width * 0.88f, size.height * 0.10f),
            radius = size.maxDimension * 0.62f
        )
        val bottomLeftBrush = Brush.radialGradient(
            colors = listOf(
                palette.secondaryGlow.copy(alpha = 0.24f),
                Color.Transparent
            ),
            center = Offset(size.width * 0.12f, size.height * 0.78f),
            radius = size.maxDimension * 0.58f
        )
        onDrawBehind {
            drawRect(brush = topRightBrush)
            drawRect(brush = bottomLeftBrush)
        }
    }

/**
 * Signature Nocturnal Studio Glass card:
 * - When [lightweight] is true (scrolling list rows & persistent chrome) OR [LocalReduceEffects]
 *   is enabled, uses a pre-tinted translucent obsidian surface + 1dp specular hairline border
 *   with ZERO radial/linear gradient shaders for silky 60fps scrolling.
 * - When [lightweight] is false (hero cards, EQ panels), uses [drawWithCache] so radial bloom
 *   brushes are allocated once per size/palette change rather than every frame.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GlassmorphicCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    bloomCorner: GlassBloomCorner = GlassBloomCorner.BOTTOM_RIGHT,
    bloomIntensity: Float = 1f,
    lightweight: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val lighting = LocalStudioLighting.current
    val reduceEffects = LocalReduceEffects.current
    val useLightweight = lightweight || reduceEffects
    val shape: Shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val interactionSource = remember { MutableInteractionSource() }
    val isInteractive = onClick != null || onLongClick != null

    val surfaceModifier = if (useLightweight) {
        Modifier
            .background(ElevatedGlassSurface.copy(alpha = 0.78f))
            .background(lighting.secondaryGlow.copy(alpha = 0.08f))
            .border(
                width = 1.dp,
                color = lighting.specularHighlight.copy(alpha = 0.22f),
                shape = shape
            )
    } else {
        Modifier
            .background(ElevatedGlassSurface.copy(alpha = 0.72f))
            .drawWithCache {
                val bloomCenter = when (bloomCorner) {
                    GlassBloomCorner.BOTTOM_RIGHT -> Offset(size.width * 0.94f, size.height * 0.96f)
                    GlassBloomCorner.TOP_RIGHT -> Offset(size.width * 0.92f, size.height * 0.08f)
                    GlassBloomCorner.TOP_LEFT -> Offset(size.width * 0.08f, size.height * 0.08f)
                    GlassBloomCorner.CENTER_BOTTOM -> Offset(size.width * 0.50f, size.height * 1.05f)
                }
                val bloomRadius = (size.maxDimension * 0.82f).coerceAtLeast(1f)
                val radialBrush = Brush.radialGradient(
                    colors = listOf(
                        lighting.specularHighlight.copy(alpha = 0.34f * bloomIntensity),
                        lighting.primaryGlow.copy(alpha = 0.18f * bloomIntensity),
                        lighting.secondaryGlow.copy(alpha = 0.06f * bloomIntensity),
                        Color.Transparent
                    ),
                    center = bloomCenter,
                    radius = bloomRadius
                )
                val sheenBrush = Brush.linearGradient(
                    colors = listOf(
                        Color(0x6605070B),
                        Color.Transparent,
                        Color(0x2805070B)
                    )
                )
                onDrawBehind {
                    drawRect(brush = radialBrush)
                    drawRect(brush = sheenBrush)
                }
            }
            .border(
                width = 1.dp,
                color = lighting.specularHighlight.copy(alpha = 0.28f),
                shape = shape
            )
    }

    val baseModifier = modifier
        .then(if (isInteractive) Modifier.pressScale(interactionSource, 0.98f) else Modifier)
        .clip(shape)
        .then(surfaceModifier)

    val interactiveModifier = if (isInteractive) {
        baseModifier.combinedClickable(
            interactionSource = interactionSource,
            indication = ripple(color = lighting.specularHighlight),
            onClick = onClick ?: {},
            onLongClick = onLongClick
        )
    } else {
        baseModifier
    }

    Box(modifier = interactiveModifier, content = content)
}

/**
 * Draw-phase vertical-bar RMS waveform visualizer driven by the single shared [StudioWaveformClock].
 * Zero per-canvas coroutines and zero recompositions during playback.
 * When [LocalReduceEffects] is enabled, renders static calm silhouette bars without frame invalidation.
 */
@Composable
fun LiveWaveformCanvas(
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    barCount: Int = 24,
    barColor: Color = LuminousWhite
) {
    val lighting = LocalStudioLighting.current
    val reduceEffects = LocalReduceEffects.current

    // Track active visible waveform canvases so DSP skips RMS/3-band math & clock stops when none are on screen
    DisposableEffect(reduceEffects) {
        if (!reduceEffects) {
            StudioDspBridge.registerWaveformCanvas()
        }
        onDispose {
            if (!reduceEffects) {
                StudioDspBridge.unregisterWaveformCanvas()
            }
        }
    }

    Canvas(modifier = modifier) {
        if (!reduceEffects) {
            @Suppress("UNUSED_VARIABLE")
            val tick = StudioWaveformClock.frameTickNanos
        }
        val rawBars = StudioDspBridge.latestWaveformBars()
        if (barCount <= 0 || size.width <= 0f || size.height <= 0f) return@Canvas

        val totalSlot = size.width / barCount
        val barWidth = (totalSlot * 0.44f).coerceIn(2.dp.toPx(), 4.dp.toPx())
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
        val centerY = size.height / 2f
        val halfCount = ((barCount - 1) / 2f).coerceAtLeast(1f)

        for (i in 0 until barCount) {
            val amp = if (reduceEffects) {
                StudioDspBridge.idleBarHeight(i, barCount)
            } else {
                val srcIdx = ((i.toFloat() / barCount) * rawBars.size).toInt().coerceIn(0, rawBars.lastIndex)
                rawBars[srcIdx].coerceIn(0.08f, 1f)
            }
            val barH = (size.height * amp).coerceAtLeast(barWidth)
            val x = i * totalSlot + (totalSlot - barWidth) / 2f
            val y = centerY - barH / 2f

            val edgeFade = 1f - kotlin.math.abs((i - halfCount) / halfCount) * 0.35f
            val barTint = if (amp > 0.62f && !reduceEffects && isPlaying) {
                lighting.specularHighlight.copy(alpha = 0.96f * edgeFade)
            } else {
                barColor.copy(alpha = (0.68f + amp * 0.3f) * edgeFade)
            }

            drawRoundRect(
                color = barTint,
                topLeft = Offset(x, y),
                size = Size(barWidth, barH),
                cornerRadius = corner
            )
        }
    }
}

/**
 * Glowing circular Play/Pause control with animated icon morph (Play triangle <-> twin Pause bars)
 * and cached glow shader via [drawWithCache].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LuminousPlayButton(
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 74.dp,
    iconSize: Dp = 34.dp,
    testTag: String = "play_pause_button"
) {
    val lighting = LocalStudioLighting.current
    val reduceEffects = LocalReduceEffects.current
    val interactionSource = remember { MutableInteractionSource() }
    val morphProgress by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = spring(stiffness = 420f, dampingRatio = 0.76f),
        label = "playPauseMorph"
    )
    val cdText = stringResource(if (isPlaying) R.string.cd_pause else R.string.cd_play)

    val glowModifier = if (reduceEffects) {
        Modifier
    } else {
        Modifier.drawWithCache {
            val r = (this.size.minDimension / 2f) * if (isPlaying) 1.62f else 1.42f
            val centerOffset = Offset(this.size.width / 2f, this.size.height / 2f)
            val brush = Brush.radialGradient(
                colors = listOf(
                    lighting.specularHighlight.copy(alpha = if (isPlaying) 0.48f else 0.30f),
                    lighting.primaryGlow.copy(alpha = if (isPlaying) 0.26f else 0.14f),
                    Color.Transparent
                ),
                center = centerOffset,
                radius = r.coerceAtLeast(1f)
            )
            onDrawBehind {
                drawCircle(brush = brush, radius = r)
            }
        }
    }

    Box(
        modifier = modifier
            .size(size)
            .minimumInteractiveComponentSize()
            .pressScale(interactionSource, pressedScale = 0.92f)
            .then(glowModifier)
            .clip(CircleShape)
            .background(MidnightSlate)
            .border(
                width = 2.dp,
                color = lighting.specularHighlight.copy(alpha = 0.85f),
                shape = CircleShape
            )
            .combinedClickable(
                role = Role.Button,
                interactionSource = interactionSource,
                indication = ripple(bounded = true, color = LuminousWhite),
                onClick = onClick
            )
            .semantics { contentDescription = cdText }
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        MorphingPlayPauseIcon(
            progress = morphProgress,
            color = LuminousWhite,
            modifier = Modifier.size(iconSize)
        )
    }
}

/**
 * Vector-path morph between Play triangle (progress = 0) and Pause bars (progress = 1),
 * reusing remembered [Path] instances with zero per-frame allocations.
 */
@Composable
private fun MorphingPlayPauseIcon(
    progress: Float,
    color: Color,
    modifier: Modifier = Modifier
) {
    val leftPath = remember { Path() }
    val rightPath = remember { Path() }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val t = progress.coerceIn(0f, 1f)

        fun lerp(a: Float, b: Float): Float = a + (b - a) * t

        leftPath.reset()
        leftPath.moveTo(lerp(w * 0.27f, w * 0.20f), lerp(h * 0.16f, h * 0.18f))
        leftPath.lineTo(lerp(w * 0.57f, w * 0.42f), lerp(h * 0.33f, h * 0.18f))
        leftPath.lineTo(lerp(w * 0.57f, w * 0.42f), lerp(h * 0.67f, h * 0.82f))
        leftPath.lineTo(lerp(w * 0.27f, w * 0.20f), lerp(h * 0.84f, h * 0.82f))
        leftPath.close()

        rightPath.reset()
        rightPath.moveTo(lerp(w * 0.55f, w * 0.58f), lerp(h * 0.32f, h * 0.18f))
        rightPath.lineTo(lerp(w * 0.86f, w * 0.80f), lerp(h * 0.50f, h * 0.18f))
        rightPath.lineTo(lerp(w * 0.86f, w * 0.80f), lerp(h * 0.50f, h * 0.82f))
        rightPath.lineTo(lerp(w * 0.55f, w * 0.58f), lerp(h * 0.68f, h * 0.82f))
        rightPath.close()

        drawPath(path = leftPath, color = color)
        drawPath(path = rightPath, color = color)
    }
}

/**
 * Memory-efficient album artwork view with explicit Coil decode sizing ([decodeSizePx],
 * defaulting to 96px for list rows/thumbnails and 600px for Now Playing), [Precision.INEXACT],
 * hardware bitmaps, and zero main-thread File.exists() I/O.
 */
@Composable
fun TrackArtworkImage(
    track: TrackEntity?,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp,
    decodeSizePx: Int = 96
) {
    val lighting = LocalStudioLighting.current
    val context = LocalContext.current
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val resId = remember(track?.artworkResName) {
        AlbumArtLightingExtractor.resolveDrawableResId(track?.artworkResName)
    }
    val artData: Any? = remember(resId, track?.artworkPath, track?.thumbnailUrl) {
        when {
            resId != null -> resId
            !track?.artworkPath.isNullOrBlank() -> File(track!!.artworkPath!!)
            !track?.thumbnailUrl.isNullOrBlank() -> track!!.thumbnailUrl
            else -> null
        }
    }

    val imageRequest = remember(artData, decodeSizePx) {
        if (artData != null && resId == null) {
            ImageRequest.Builder(context)
                .data(artData)
                .size(decodeSizePx, decodeSizePx)
                .precision(Precision.INEXACT)
                .allowHardware(true)
                .crossfade(120)
                .build()
        } else {
            null
        }
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(MidnightSlate)
            .border(1.dp, lighting.specularHighlight.copy(alpha = 0.20f), shape),
        contentAlignment = Alignment.Center
    ) {
        when {
            resId != null -> {
                if (decodeSizePx <= 160) {
                    val resRequest = remember(resId, decodeSizePx) {
                        ImageRequest.Builder(context)
                            .data(resId)
                            .size(decodeSizePx, decodeSizePx)
                            .precision(Precision.INEXACT)
                            .allowHardware(true)
                            .crossfade(false)
                            .build()
                    }
                    AsyncImage(
                        model = resRequest,
                        contentDescription = track?.title ?: stringResource(R.string.cd_album_art),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Image(
                        painter = painterResource(id = resId),
                        contentDescription = track?.title ?: stringResource(R.string.cd_album_art),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            imageRequest != null -> {
                AsyncImage(
                    model = imageRequest,
                    contentDescription = track?.title ?: stringResource(R.string.cd_album_art),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            else -> {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = stringResource(R.string.cd_album_art),
                    tint = lighting.specularHighlight.copy(alpha = 0.78f),
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

@Composable
fun YtRemoteBadge(
    modifier: Modifier = Modifier
) {
    val shape = remember { RoundedCornerShape(6.dp) }
    Box(
        modifier = modifier
            .clip(shape)
            .background(Color(0x33F26B7A))
            .border(
                width = 0.75.dp,
                color = Color(0x99F26B7A),
                shape = shape
            )
            .padding(horizontal = 5.dp, vertical = 2.dp)
    ) {
        Text(
            text = "YT",
            style = StudioMonoReadoutStyle,
            color = Color(0xFFFFB5BD)
        )
    }
}

@Composable
fun AudioFormatBadge(
    format: String,
    modifier: Modifier = Modifier
) {
    val lighting = LocalStudioLighting.current
    val isLossless = format.equals("FLAC", true) || format.equals("WAV", true)
    val shape = remember { RoundedCornerShape(6.dp) }
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                if (isLossless) lighting.primaryGlow.copy(alpha = 0.18f)
                else Color(0x22FFFFFF)
            )
            .border(
                width = 0.75.dp,
                color = if (isLossless) lighting.specularHighlight.copy(alpha = 0.45f)
                else Color(0x33FFFFFF),
                shape = shape
            )
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = format.uppercase(),
            style = StudioMonoReadoutStyle,
            color = if (isLossless) lighting.specularHighlight else LuminousWhite.copy(alpha = 0.85f)
        )
    }
}

fun formatTimeMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%d:%02d".format(mins, secs)
}

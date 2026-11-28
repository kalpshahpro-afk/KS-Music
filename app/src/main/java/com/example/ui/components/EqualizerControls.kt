package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.audio.BiquadMath
import com.example.audio.EQ_MAX_GAIN_DB
import com.example.audio.EQ_MAX_Q
import com.example.audio.EQ_MIN_GAIN_DB
import com.example.audio.EQ_MIN_Q
import com.example.audio.EqBand
import com.example.audio.StudioDspBridge
import com.example.audio.formatFrequencyHz
import com.example.audio.formatGainDb
import com.example.ui.theme.LocalReduceEffects
import com.example.ui.theme.LocalStudioLighting
import com.example.ui.theme.LuminousWhite
import com.example.ui.theme.MutedInk
import com.example.ui.theme.SecondaryInk
import com.example.ui.theme.StudioMonoReadoutStyle
import kotlin.math.abs
import kotlin.math.hypot

private val EqZeroDbDashEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))
private val ParametricZeroDbDashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
private val ParametricGridLogNorms = floatArrayOf(
    BiquadMath.frequencyToLogNorm(100f),
    BiquadMath.frequencyToLogNorm(1000f),
    BiquadMath.frequencyToLogNorm(10000f)
)
private val DrawCurveLabels = listOf("31", "125", "500", "2k", "8k", "20k")

/**
 * 12-band Graphic Equalizer studio bay:
 * - Compact screens (< 600dp): smoothly horizontally scrollable 48dp-wide fader columns
 * - Optional "Draw Curve" mode: fits all 12 bands on screen
 * - Stable per-fader inputs ensure dragging one fader only recomposes that fader
 */
@Composable
fun GraphicEqualizerCard(
    bands: List<EqBand>,
    eqEnabled: Boolean,
    drawCurveMode: Boolean,
    hasShiftedCenters: Boolean,
    onBandGainChange: (Int, Float) -> Unit,
    onBandResetGain: (Int) -> Unit,
    onToggleDrawCurveMode: (Boolean) -> Unit,
    onResetCenters: () -> Unit,
    onFlatten: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lighting = LocalStudioLighting.current
    val toggleDrawCurve = remember(drawCurveMode, onToggleDrawCurveMode) {
        { onToggleDrawCurveMode(!drawCurveMode) }
    }

    GlassmorphicCard(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 24.dp,
        bloomCorner = GlassBloomCorner.BOTTOM_RIGHT,
        bloomIntensity = if (eqEnabled) 1.0f else 0.35f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            // Header utility bar: Draw Curve toggle + Reset Centers (if shifted) + Flatten
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CompactStudioPill(
                        text = stringResource(R.string.eq_draw_curve),
                        active = drawCurveMode,
                        onClick = toggleDrawCurve,
                        testTag = "toggle_draw_curve_button"
                    )
                    if (hasShiftedCenters) {
                        CompactStudioPill(
                            text = stringResource(R.string.eq_reset_centers),
                            active = true,
                            onClick = onResetCenters,
                            testTag = "reset_centers_button"
                        )
                    }
                }
                CompactStudioPill(
                    text = stringResource(R.string.eq_reset_flat),
                    active = false,
                    onClick = onFlatten,
                    testTag = "flatten_eq_button"
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (drawCurveMode) {
                DrawCurveFaderBay(
                    bands = bands,
                    eqEnabled = eqEnabled,
                    onBandGainChange = onBandGainChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(228.dp)
                )
            } else {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(236.dp)
                ) {
                    val fitsWithoutScroll = maxWidth >= 560.dp
                    val scrollState = rememberScrollState()

                    Box(modifier = Modifier.fillMaxSize()) {
                        // Subtle 0dB dashed reference line spanning the fader bay
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = 24.dp, bottom = 26.dp)
                                .drawWithCache {
                                    val dashColor = lighting.specularHighlight.copy(alpha = 0.22f)
                                    val strokeW = 1.dp.toPx()
                                    val midY = size.height / 2f
                                    onDrawBehind {
                                        drawLine(
                                            color = dashColor,
                                            start = Offset(0f, midY),
                                            end = Offset(size.width, midY),
                                            strokeWidth = strokeW,
                                            pathEffect = EqZeroDbDashEffect
                                        )
                                    }
                                }
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (fitsWithoutScroll) Modifier
                                    else Modifier.horizontalScroll(scrollState)
                                ),
                            horizontalArrangement = if (fitsWithoutScroll) {
                                Arrangement.SpaceEvenly
                            } else {
                                Arrangement.spacedBy(2.dp)
                            }
                        ) {
                            bands.forEach { band ->
                                key(band.index) {
                                    VerticalStudioFader(
                                        band = band,
                                        enabled = eqEnabled,
                                        onBandGainChange = onBandGainChange,
                                        onBandResetGain = onBandResetGain,
                                        modifier = if (fitsWithoutScroll) {
                                            Modifier
                                                .weight(1f)
                                                .fillMaxHeight()
                                        } else {
                                            Modifier
                                                .width(48.dp)
                                                .fillMaxHeight()
                                        }
                                    )
                                }
                            }
                        }

                        // Subtle edge scroll hint gradients on compact screens
                        if (!fitsWithoutScroll && scrollState.canScrollForward) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .width(18.dp)
                                    .fillMaxHeight()
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(Color.Transparent, Color(0x9906090F))
                                        )
                                    )
                            )
                        }
                        if (!fitsWithoutScroll && scrollState.canScrollBackward) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .width(18.dp)
                                    .fillMaxHeight()
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(Color(0x9906090F), Color.Transparent)
                                        )
                                    )
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VerticalStudioFader(
    band: EqBand,
    enabled: Boolean,
    onBandGainChange: (Int, Float) -> Unit,
    onBandResetGain: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val lighting = LocalStudioLighting.current
    val reduceEffects = LocalReduceEffects.current
    val haptic = LocalHapticFeedback.current
    val latestBand by rememberUpdatedState(band)
    val latestOnGain by rememberUpdatedState(onBandGainChange)
    val latestOnReset by rememberUpdatedState(onBandResetGain)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .semantics {
                contentDescription = "${formatFrequencyHz(band.frequencyHz)} Hz band at ${formatGainDb(band.gainDb)} dB"
            }
            .testTag("eq_fader_${band.index}")
    ) {
        // Monospace live dB readout
        Text(
            text = formatGainDb(band.gainDb),
            style = StudioMonoReadoutStyle.copy(fontSize = 10.sp),
            color = when {
                !enabled -> MutedInk
                abs(band.gainDb) > 0.2f -> lighting.specularHighlight
                else -> SecondaryInk
            },
            maxLines = 1,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(4.dp))

        // Vertical rail + luminous horizontal capsule thumb with cached origin-centered glow brush
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures(
                        onDoubleTap = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            latestOnReset(latestBand.index)
                        },
                        onTap = { offset ->
                            val norm = 1f - (offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                            val gain = EQ_MIN_GAIN_DB + norm * (EQ_MAX_GAIN_DB - EQ_MIN_GAIN_DB)
                            latestOnGain(latestBand.index, gain)
                        }
                    )
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectVerticalDragGestures { change, _ ->
                        change.consume()
                        val prevGain = latestBand.gainDb
                        val norm = 1f - (change.position.y / size.height.toFloat()).coerceIn(0f, 1f)
                        val rawGain = EQ_MIN_GAIN_DB + norm * (EQ_MAX_GAIN_DB - EQ_MIN_GAIN_DB)
                        val snapped = if (abs(rawGain) < 0.35f) 0f else rawGain
                        if ((prevGain < 0f && snapped >= 0f) || (prevGain > 0f && snapped <= 0f)) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        latestOnGain(latestBand.index, snapped)
                    }
                }
                .drawWithCache {
                    val padY = 10.dp.toPx()
                    val usableH = (size.height - padY * 2f).coerceAtLeast(1f)
                    val centerX = size.width / 2f
                    val midY = padY + usableH / 2f
                    val railStroke = 3.dp.toPx()
                    val glowStroke = 6.dp.toPx()
                    val capsuleW = 18.dp.toPx()
                    val capsuleH = 7.dp.toPx()
                    val capsuleCorner = CornerRadius(capsuleH / 2f, capsuleH / 2f)
                    val thumbGlowR = 18.dp.toPx()
                    val thumbGlowBrush = if (!reduceEffects) {
                        Brush.radialGradient(
                            colors = listOf(
                                lighting.specularHighlight.copy(alpha = 0.58f),
                                lighting.primaryGlow.copy(alpha = 0.22f),
                                Color.Transparent
                            ),
                            center = Offset.Zero,
                            radius = thumbGlowR
                        )
                    } else null
                    val railColor = Color(0x45A8BDD8)
                    val activeGlowColor = lighting.primaryGlow.copy(alpha = 0.45f)
                    val activeCoreColor = lighting.specularHighlight

                    onDrawBehind {
                        val norm = ((latestBand.gainDb - EQ_MIN_GAIN_DB) / (EQ_MAX_GAIN_DB - EQ_MIN_GAIN_DB))
                            .coerceIn(0f, 1f)
                        val thumbY = padY + (1f - norm) * usableH

                        // Vertical channel rail
                        drawLine(
                            color = railColor,
                            start = Offset(centerX, padY),
                            end = Offset(centerX, size.height - padY),
                            strokeWidth = railStroke,
                            cap = StrokeCap.Round
                        )

                        // Active luminous fill from 0dB center to thumb
                        if (enabled && abs(thumbY - midY) > 1f) {
                            if (!reduceEffects) {
                                drawLine(
                                    color = activeGlowColor,
                                    start = Offset(centerX, midY),
                                    end = Offset(centerX, thumbY),
                                    strokeWidth = glowStroke,
                                    cap = StrokeCap.Round
                                )
                            }
                            drawLine(
                                color = activeCoreColor,
                                start = Offset(centerX, midY),
                                end = Offset(centerX, thumbY),
                                strokeWidth = railStroke,
                                cap = StrokeCap.Round
                            )
                        }

                        // Soft glow behind capsule thumb (reused shader via translate)
                        if (enabled && thumbGlowBrush != null) {
                            withTransform({ translate(left = centerX, top = thumbY) }) {
                                drawCircle(
                                    brush = thumbGlowBrush,
                                    radius = thumbGlowR,
                                    center = Offset.Zero
                                )
                            }
                        }

                        // Crisp luminous horizontal capsule thumb
                        drawRoundRect(
                            color = if (enabled) LuminousWhite else MutedInk,
                            topLeft = Offset(centerX - capsuleW / 2f, thumbY - capsuleH / 2f),
                            size = Size(capsuleW, capsuleH),
                            cornerRadius = capsuleCorner
                        )
                    }
                }
        )

        Spacer(modifier = Modifier.height(6.dp))

        // Frequency label (shows shifted Parametric frequency + accent dot if customized)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = formatFrequencyHz(band.frequencyHz),
                style = StudioMonoReadoutStyle.copy(fontSize = 10.sp),
                color = if (band.isFrequencyShifted) lighting.specularHighlight else SecondaryInk,
                maxLines = 1
            )
            if (band.isFrequencyShifted) {
                Spacer(modifier = Modifier.width(2.dp))
                Box(
                    modifier = Modifier
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(lighting.primaryGlow)
                )
            }
        }
    }
}

/**
 * Full-width continuous "Draw Curve" horizontal swipe bay for painting all 12 bands in one stroke.
 */
@Composable
private fun DrawCurveFaderBay(
    bands: List<EqBand>,
    eqEnabled: Boolean,
    onBandGainChange: (Int, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val lighting = LocalStudioLighting.current
    val latestBands by rememberUpdatedState(bands)
    val latestOnGain by rememberUpdatedState(onBandGainChange)
    val reusableCurvePath = remember { Path() }

    Column(modifier = modifier.testTag("draw_curve_fader_bay")) {
        Text(
            text = "Swipe horizontally across the bay to sculpt all 12 bands in one gesture",
            style = MaterialTheme.typography.bodySmall,
            color = SecondaryInk,
            modifier = Modifier.padding(bottom = 6.dp)
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(eqEnabled) {
                    if (!eqEnabled) return@pointerInput
                    detectDragGestures { change, _ ->
                        change.consume()
                        val bandIdx = ((change.position.x / size.width.toFloat()) * 12f)
                            .toInt()
                            .coerceIn(0, 11)
                        val normY = 1f - (change.position.y / size.height.toFloat()).coerceIn(0f, 1f)
                        val gain = EQ_MIN_GAIN_DB + normY * (EQ_MAX_GAIN_DB - EQ_MIN_GAIN_DB)
                        latestOnGain(bandIdx, gain)
                    }
                }
                .pointerInput(eqEnabled) {
                    if (!eqEnabled) return@pointerInput
                    detectTapGestures { offset ->
                        val bandIdx = ((offset.x / size.width.toFloat()) * 12f)
                            .toInt()
                            .coerceIn(0, 11)
                        val normY = 1f - (offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                        val gain = EQ_MIN_GAIN_DB + normY * (EQ_MAX_GAIN_DB - EQ_MIN_GAIN_DB)
                        latestOnGain(bandIdx, gain)
                    }
                }
                .drawWithCache {
                    val padY = 12.dp.toPx()
                    val usableH = (size.height - padY * 2f).coerceAtLeast(1f)
                    val midY = padY + usableH / 2f
                    val slotW = size.width / 12f
                    val dashColor = lighting.specularHighlight.copy(alpha = 0.25f)
                    val railColor = Color(0x389FB5D1)
                    val curveStroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    val curveColor = lighting.primaryGlow.copy(alpha = 0.65f)
                    val capW = (slotW * 0.56f).coerceIn(10.dp.toPx(), 16.dp.toPx())
                    val capH = 6.dp.toPx()
                    val capCorner = CornerRadius(capH / 2f, capH / 2f)
                    val dashStrokeW = 1.dp.toPx()
                    val railStrokeW = 2.dp.toPx()

                    onDrawBehind {
                        drawLine(
                            color = dashColor,
                            start = Offset(0f, midY),
                            end = Offset(size.width, midY),
                            strokeWidth = dashStrokeW,
                            pathEffect = EqZeroDbDashEffect
                        )

                        reusableCurvePath.reset()
                        val currentBands = latestBands
                        for (idx in currentBands.indices) {
                            val band = currentBands[idx]
                            val cx = idx * slotW + slotW / 2f
                            val norm = ((band.gainDb - EQ_MIN_GAIN_DB) / (EQ_MAX_GAIN_DB - EQ_MIN_GAIN_DB))
                                .coerceIn(0f, 1f)
                            val cy = padY + (1f - norm) * usableH

                            if (idx == 0) reusableCurvePath.moveTo(cx, cy)
                            else reusableCurvePath.lineTo(cx, cy)

                            drawLine(
                                color = railColor,
                                start = Offset(cx, padY),
                                end = Offset(cx, size.height - padY),
                                strokeWidth = railStrokeW,
                                cap = StrokeCap.Round
                            )
                            drawRoundRect(
                                color = if (eqEnabled) LuminousWhite else MutedInk,
                                topLeft = Offset(cx - capW / 2f, cy - capH / 2f),
                                size = Size(capW, capH),
                                cornerRadius = capCorner
                            )
                        }

                        if (eqEnabled) {
                            drawPath(
                                path = reusableCurvePath,
                                color = curveColor,
                                style = curveStroke
                            )
                        }
                    }
                }
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            DrawCurveLabels.forEach { lbl ->
                Text(
                    text = lbl,
                    style = StudioMonoReadoutStyle.copy(fontSize = 9.sp),
                    color = SecondaryInk
                )
            }
        }
    }
}

/**
 * Interactive Parametric EQ Curve Card:
 * - Batch-computes combined biquad response into a preallocated FloatArray (designs each band ONCE, ~85x faster)
 * - Reuses Path instances and caches brushes/strokes via drawWithCache
 * - Draggable luminous control nodes clamped safely to <= 0.45 * sampleRate
 */
@Composable
fun ParametricEqualizerCard(
    bands: List<EqBand>,
    selectedBandIndex: Int,
    eqEnabled: Boolean,
    onSelectBand: (Int) -> Unit,
    onUpdateBandParametric: (index: Int, freqHz: Float?, gainDb: Float?, qFactor: Float?) -> Unit,
    modifier: Modifier = Modifier
) {
    val sampleRate = remember { StudioDspBridge.currentSampleRateHz() }
    val maxSafeFreq = (sampleRate * 0.45f).coerceIn(8000f, 20000f)
    val selectedBand = bands.getOrElse(selectedBandIndex) { bands.first() }

    GlassmorphicCard(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 24.dp,
        bloomCorner = GlassBloomCorner.TOP_RIGHT,
        bloomIntensity = if (eqEnabled) 1.0f else 0.35f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            // Signature 3 glowing top studio indicator dots
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(3) { idx ->
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .size(if (idx == 1) 7.dp else 5.dp)
                            .clip(CircleShape)
                            .background(
                                if (eqEnabled) LuminousWhite.copy(alpha = if (idx == 1) 0.95f else 0.7f)
                                else MutedInk
                            )
                    )
                }
            }

            // Isolated response-curve canvas (recomputes curve array only when bands/enabled change)
            ParametricResponseCanvas(
                bands = bands,
                selectedBandIndex = selectedBandIndex,
                eqEnabled = eqEnabled,
                sampleRate = sampleRate,
                maxSafeFreq = maxSafeFreq,
                onSelectBand = onSelectBand,
                onUpdateBandParametric = onUpdateBandParametric
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Band quick-select strip (B1..B12)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                bands.forEach { b ->
                    key(b.index) {
                        val selected = b.index == selectedBandIndex
                        val onChipClick = remember(b.index, onSelectBand) { { onSelectBand(b.index) } }
                        CompactStudioPill(
                            text = "${b.index + 1}·${formatFrequencyHz(b.frequencyHz)}",
                            active = selected,
                            onClick = onChipClick,
                            testTag = "param_band_chip_${b.index}"
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Precision Frequency, Gain, and Q-Factor Sliders for selected node
            val onFreqChange = remember(selectedBand.index, maxSafeFreq, onUpdateBandParametric) {
                { norm: Float ->
                    val hz = BiquadMath.logNormToFrequency(norm, 20f, maxSafeFreq)
                    onUpdateBandParametric(selectedBand.index, hz, null, null)
                }
            }
            val onGainChange = remember(selectedBand.index, onUpdateBandParametric) {
                { g: Float -> onUpdateBandParametric(selectedBand.index, null, g, null) }
            }
            val onQChange = remember(selectedBand.index, onUpdateBandParametric) {
                { q: Float -> onUpdateBandParametric(selectedBand.index, null, null, q) }
            }

            ParametricSliderRow(
                label = stringResource(R.string.eq_band_frequency),
                valueText = "${formatFrequencyHz(selectedBand.frequencyHz)} Hz",
                value = BiquadMath.frequencyToLogNorm(selectedBand.frequencyHz, 20f, maxSafeFreq),
                valueRange = 0f..1f,
                enabled = eqEnabled,
                onValueChange = onFreqChange,
                testTag = "parametric_freq_slider"
            )
            ParametricSliderRow(
                label = stringResource(R.string.eq_band_gain),
                valueText = "${formatGainDb(selectedBand.gainDb)} dB",
                value = selectedBand.gainDb,
                valueRange = EQ_MIN_GAIN_DB..EQ_MAX_GAIN_DB,
                enabled = eqEnabled,
                onValueChange = onGainChange,
                testTag = "parametric_gain_slider"
            )
            ParametricSliderRow(
                label = stringResource(R.string.eq_band_q),
                valueText = "%.2f Q".format(selectedBand.qFactor),
                value = selectedBand.qFactor,
                valueRange = EQ_MIN_Q..EQ_MAX_Q,
                enabled = eqEnabled,
                onValueChange = onQChange,
                testTag = "parametric_q_slider"
            )
        }
    }
}

@Composable
private fun ParametricResponseCanvas(
    bands: List<EqBand>,
    selectedBandIndex: Int,
    eqEnabled: Boolean,
    sampleRate: Int,
    maxSafeFreq: Float,
    onSelectBand: (Int) -> Unit,
    onUpdateBandParametric: (index: Int, freqHz: Float?, gainDb: Float?, qFactor: Float?) -> Unit
) {
    val lighting = LocalStudioLighting.current
    val reduceEffects = LocalReduceEffects.current
    val haptic = LocalHapticFeedback.current

    val latestBands by rememberUpdatedState(bands)
    val latestSelected by rememberUpdatedState(selectedBandIndex)
    val latestOnSelect by rememberUpdatedState(onSelectBand)
    val latestOnUpdate by rememberUpdatedState(onUpdateBandParametric)

    // Batch-compute 85 response points only when bands/enabled/sampleRate change (~85x less trig)
    val curveDb = remember { FloatArray(85) }
    remember(bands, eqEnabled, sampleRate) {
        if (eqEnabled) {
            BiquadMath.computeResponseCurveInto(bands, sampleRate, curveDb)
        } else {
            curveDb.fill(0f)
        }
        true
    }
    val curvePath = remember { Path() }
    val fillPath = remember { Path() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(196.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0x5505080F))
            .border(1.dp, lighting.specularHighlight.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
            .testTag("parametric_curve_canvas")
            .pointerInput(eqEnabled) {
                if (!eqEnabled) return@pointerInput
                detectTapGestures { offset ->
                    val padX = 14.dp.toPx()
                    val padY = 14.dp.toPx()
                    val plotW = (size.width - padX * 2f).coerceAtLeast(1f)
                    val plotH = (size.height - padY * 2f).coerceAtLeast(1f)

                    var nearestIdx = latestSelected
                    var bestDist = Float.MAX_VALUE
                    latestBands.forEach { b ->
                        val nx = padX + BiquadMath.frequencyToLogNorm(b.frequencyHz) * plotW
                        val ny = padY + (1f - (b.gainDb - EQ_MIN_GAIN_DB) / (EQ_MAX_GAIN_DB - EQ_MIN_GAIN_DB)) * plotH
                        val d = hypot(offset.x - nx, offset.y - ny)
                        if (d < bestDist) {
                            bestDist = d
                            nearestIdx = b.index
                        }
                    }
                    latestOnSelect(nearestIdx)
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
            .pointerInput(eqEnabled) {
                if (!eqEnabled) return@pointerInput
                var activeDragIdx = -1
                detectDragGestures(
                    onDragStart = { startOffset ->
                        val padX = 14.dp.toPx()
                        val padY = 14.dp.toPx()
                        val plotW = (size.width - padX * 2f).coerceAtLeast(1f)
                        val plotH = (size.height - padY * 2f).coerceAtLeast(1f)
                        var bestIdx = latestSelected
                        var bestDist = Float.MAX_VALUE
                        latestBands.forEach { b ->
                            val nx = padX + BiquadMath.frequencyToLogNorm(b.frequencyHz) * plotW
                            val ny = padY + (1f - (b.gainDb - EQ_MIN_GAIN_DB) / (EQ_MAX_GAIN_DB - EQ_MIN_GAIN_DB)) * plotH
                            val d = hypot(startOffset.x - nx, startOffset.y - ny)
                            if (d < bestDist) {
                                bestDist = d
                                bestIdx = b.index
                            }
                        }
                        activeDragIdx = bestIdx
                        latestOnSelect(bestIdx)
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        if (activeDragIdx !in 0..11) return@detectDragGestures
                        val padX = 14.dp.toPx()
                        val padY = 14.dp.toPx()
                        val plotW = (size.width - padX * 2f).coerceAtLeast(1f)
                        val plotH = (size.height - padY * 2f).coerceAtLeast(1f)
                        val normX = ((change.position.x - padX) / plotW).coerceIn(0f, 1f)
                        val normY = (1f - (change.position.y - padY) / plotH).coerceIn(0f, 1f)
                        val freq = BiquadMath.logNormToFrequency(normX).coerceIn(20f, maxSafeFreq)
                        val gain = EQ_MIN_GAIN_DB + normY * (EQ_MAX_GAIN_DB - EQ_MIN_GAIN_DB)
                        latestOnUpdate(activeDragIdx, freq, gain, null)
                    }
                )
            }
            .drawWithCache {
                val padX = 14.dp.toPx()
                val padY = 14.dp.toPx()
                val plotW = (size.width - padX * 2f).coerceAtLeast(1f)
                val plotH = (size.height - padY * 2f).coerceAtLeast(1f)
                val zeroY = padY + plotH / 2f
                val gridStrokeW = 1.dp.toPx()
                val gridVertColor = Color(0x1EFFFFFF)
                val gridHorizColor = Color(0x1AFFFFFF)
                val zeroLineColor = lighting.specularHighlight.copy(alpha = 0.28f)

                val areaFillBrush = Brush.verticalGradient(
                    colors = listOf(
                        lighting.primaryGlow.copy(alpha = if (eqEnabled) 0.28f else 0.06f),
                        Color.Transparent
                    ),
                    startY = padY,
                    endY = size.height - padY
                )
                val bloomStroke = Stroke(width = 5.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val mainStroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val ringStroke = Stroke(width = 1.5.dp.toPx())
                val bloomColor = lighting.primaryGlow.copy(alpha = 0.45f)
                val nodeGlowR = 18.dp.toPx()
                val selectedRingR = 9.dp.toPx()
                val selectedDotR = 5.dp.toPx()
                val normalDotR = 3.5.dp.toPx()
                val nodeGlowBrush = if (!reduceEffects) {
                    Brush.radialGradient(
                        colors = listOf(
                            lighting.specularHighlight.copy(alpha = 0.72f),
                            lighting.primaryGlow.copy(alpha = 0.24f),
                            Color.Transparent
                        ),
                        center = Offset.Zero,
                        radius = nodeGlowR
                    )
                } else null
                val normalNodeColor = lighting.specularHighlight.copy(alpha = 0.85f)

                onDrawBehind {
                    // Logarithmic frequency grid verticals (100Hz, 1kHz, 10kHz)
                    for (i in ParametricGridLogNorms.indices) {
                        val gx = padX + ParametricGridLogNorms[i] * plotW
                        drawLine(
                            color = gridVertColor,
                            start = Offset(gx, padY),
                            end = Offset(gx, size.height - padY),
                            strokeWidth = gridStrokeW
                        )
                    }

                    // +7.5dB, 0dB, -7.5dB grid horizontals
                    val gyTop = padY + plotH * 0.25f
                    val gyBot = padY + plotH * 0.75f
                    drawLine(gridHorizColor, Offset(padX, gyTop), Offset(size.width - padX, gyTop), gridStrokeW)
                    drawLine(
                        color = zeroLineColor,
                        start = Offset(padX, zeroY),
                        end = Offset(size.width - padX, zeroY),
                        strokeWidth = gridStrokeW,
                        pathEffect = ParametricZeroDbDashEffect
                    )
                    drawLine(gridHorizColor, Offset(padX, gyBot), Offset(size.width - padX, gyBot), gridStrokeW)

                    // Build curve & fill paths from precomputed FloatArray (zero alloc)
                    val steps = curveDb.size - 1
                    curvePath.reset()
                    fillPath.reset()
                    for (s in 0..steps) {
                        val normX = s.toFloat() / steps.toFloat()
                        val db = curveDb[s]
                        val clampedNormY = ((db - EQ_MIN_GAIN_DB) / (EQ_MAX_GAIN_DB - EQ_MIN_GAIN_DB)).coerceIn(0f, 1f)
                        val x = padX + normX * plotW
                        val y = padY + (1f - clampedNormY) * plotH
                        if (s == 0) {
                            curvePath.moveTo(x, y)
                            fillPath.moveTo(x, zeroY)
                            fillPath.lineTo(x, y)
                        } else {
                            curvePath.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                    }
                    fillPath.lineTo(padX + plotW, zeroY)
                    fillPath.close()

                    // Ambient gradient area fill under curve
                    drawPath(path = fillPath, brush = areaFillBrush)

                    // Soft bloom stroke + crisp luminous curve stroke
                    if (eqEnabled && !reduceEffects) {
                        drawPath(path = curvePath, color = bloomColor, style = bloomStroke)
                    }
                    drawPath(
                        path = curvePath,
                        color = if (eqEnabled) LuminousWhite else MutedInk,
                        style = mainStroke
                    )

                    // Draggable luminous control nodes
                    val currentBands = latestBands
                    val activeIdx = latestSelected
                    for (i in currentBands.indices) {
                        val band = currentBands[i]
                        val nx = padX + BiquadMath.frequencyToLogNorm(band.frequencyHz) * plotW
                        val ny = padY + (1f - ((band.gainDb - EQ_MIN_GAIN_DB) / (EQ_MAX_GAIN_DB - EQ_MIN_GAIN_DB)).coerceIn(0f, 1f)) * plotH
                        val isSelected = band.index == activeIdx

                        if (isSelected) {
                            if (nodeGlowBrush != null) {
                                withTransform({ translate(left = nx, top = ny) }) {
                                    drawCircle(
                                        brush = nodeGlowBrush,
                                        radius = nodeGlowR,
                                        center = Offset.Zero
                                    )
                                }
                            }
                            drawCircle(
                                color = lighting.specularHighlight,
                                radius = selectedRingR,
                                center = Offset(nx, ny),
                                style = ringStroke
                            )
                        }

                        drawCircle(
                            color = if (!eqEnabled) MutedInk
                            else if (isSelected) LuminousWhite
                            else normalNodeColor,
                            radius = if (isSelected) selectedDotR else normalDotR,
                            center = Offset(nx, ny)
                        )
                    }
                }
            }
    )
}

@Composable
private fun ParametricSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    testTag: String
) {
    val lighting = LocalStudioLighting.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = SecondaryInk
            )
            Text(
                text = valueText,
                style = StudioMonoReadoutStyle,
                color = if (enabled) lighting.specularHighlight else MutedInk
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = LuminousWhite,
                activeTrackColor = lighting.primaryGlow,
                inactiveTrackColor = Color(0x309FB5D1)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .testTag(testTag)
        )
    }
}

@Composable
fun CompactStudioPill(
    text: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = ""
) {
    val lighting = LocalStudioLighting.current
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                if (active) lighting.primaryGlow.copy(alpha = 0.24f)
                else Color(0x1CFFFFFF)
            )
            .border(
                width = 1.dp,
                color = if (active) lighting.specularHighlight.copy(alpha = 0.55f)
                else Color(0x28FFFFFF),
                shape = shape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .then(if (testTag.isNotEmpty()) Modifier.testTag(testTag) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = StudioMonoReadoutStyle,
            color = if (active) LuminousWhite else SecondaryInk
        )
    }
}

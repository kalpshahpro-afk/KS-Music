package com.example.ui.components

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.DeepDialSurface
import com.example.ui.theme.LocalReduceEffects
import com.example.ui.theme.LocalStudioLighting
import com.example.ui.theme.LuminousWhite
import com.example.ui.theme.MutedInk
import com.example.ui.theme.SecondaryInk
import com.example.ui.theme.StudioMonoReadoutStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val KNOB_TICK_COUNT = 19
private const val KNOB_START_ANGLE_DEG = 135f
private const val KNOB_TOTAL_SWEEP_DEG = 270f

// Precomputed unit cos/sin for the 19 perimeter tick angles (zero trig per draw frame).
private val KnobTickCos = FloatArray(KNOB_TICK_COUNT) { i ->
    val frac = i.toFloat() / (KNOB_TICK_COUNT - 1)
    cos((KNOB_START_ANGLE_DEG + frac * KNOB_TOTAL_SWEEP_DEG) * (PI / 180.0)).toFloat()
}
private val KnobTickSin = FloatArray(KNOB_TICK_COUNT) { i ->
    val frac = i.toFloat() / (KNOB_TICK_COUNT - 1)
    sin((KNOB_START_ANGLE_DEG + frac * KNOB_TOTAL_SWEEP_DEG) * (PI / 180.0)).toFloat()
}

/**
 * Tactile circular studio rotary knob:
 * - Dark brushed metallic dial face with specular top-left rim (all gradients cached via drawWithCache)
 * - Radial perimeter tick marks using precomputed trigonometry
 * - Thick luminous white/accent progress ring arc
 * - Rotating crisp indicator line notch
 * - Drag up/down or right/left to rotate smoothly; double-tap to reset to default
 */
@Composable
fun StudioRotaryKnob(
    label: String,
    valueText: String,
    normalizedValue: Float, // 0f..1f
    defaultNormalized: Float,
    enabled: Boolean = true,
    knobSize: Dp = 74.dp,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    testTag: String = "knob_${label.lowercase()}"
) {
    val lighting = LocalStudioLighting.current
    val reduceEffects = LocalReduceEffects.current
    val haptic = LocalHapticFeedback.current
    val clampedValue = normalizedValue.coerceIn(0f, 1f)
    val latestValue by rememberUpdatedState(clampedValue)
    val latestOnChange by rememberUpdatedState(onValueChange)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .semantics { contentDescription = "$label rotary knob, $valueText" }
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier
                .size(knobSize)
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures(
                        onDoubleTap = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            latestOnChange(defaultNormalized)
                        }
                    )
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        val delta = (-dragAmount.y + dragAmount.x * 0.55f) / 220f
                        val prev = latestValue
                        val next = (prev + delta).coerceIn(0f, 1f)
                        if ((prev < defaultNormalized && next >= defaultNormalized) ||
                            (prev > defaultNormalized && next <= defaultNormalized)
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        latestOnChange(next)
                    }
                }
                .drawWithCache {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val outerR = size.minDimension / 2f
                    val arcRadius = outerR - 5.dp.toPx()
                    val arcTopLeft = Offset(center.x - arcRadius, center.y - arcRadius)
                    val arcSize = Size(arcRadius * 2f, arcRadius * 2f)
                    val dialR = outerR - 11.5.dp.toPx()

                    val trackStroke = Stroke(width = 4.2.dp.toPx(), cap = StrokeCap.Round)
                    val haloStroke = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)
                    val bezelStroke = Stroke(width = 1.dp.toPx())
                    val majorTickW = 1.5.dp.toPx()
                    val minorTickW = 1.dp.toPx()
                    val notchStrokeW = 2.dp.toPx()

                    val majorInnerR = outerR - 8.5.dp.toPx()
                    val minorInnerR = outerR - 6.5.dp.toPx()
                    val outerTickR = outerR - 1.dp.toPx()

                    val tickStarts = Array(KNOB_TICK_COUNT) { i ->
                        val isMajor = i == 0 || i == KNOB_TICK_COUNT - 1 || i == KNOB_TICK_COUNT / 2
                        val r = if (isMajor) majorInnerR else minorInnerR
                        Offset(center.x + KnobTickCos[i] * r, center.y + KnobTickSin[i] * r)
                    }
                    val tickEnds = Array(KNOB_TICK_COUNT) { i ->
                        Offset(center.x + KnobTickCos[i] * outerTickR, center.y + KnobTickSin[i] * outerTickR)
                    }

                    val activeSweepBrush = Brush.sweepGradient(
                        colors = listOf(
                            lighting.primaryGlow,
                            lighting.specularHighlight,
                            LuminousWhite,
                            lighting.specularHighlight
                        ),
                        center = center
                    )
                    val dialFaceBrush = Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF1F2A3C),
                            DeepDialSurface,
                            Color(0xFF06090F)
                        ),
                        start = Offset(center.x - dialR, center.y - dialR),
                        end = Offset(center.x + dialR, center.y + dialR)
                    )
                    val bezelBrush = Brush.linearGradient(
                        colors = listOf(
                            Color(0x55FFFFFF),
                            Color(0x18FFFFFF),
                            lighting.primaryGlow.copy(alpha = 0.22f)
                        ),
                        start = Offset(center.x - dialR, center.y - dialR),
                        end = Offset(center.x + dialR, center.y + dialR)
                    )
                    val litTickColor = lighting.specularHighlight.copy(alpha = 0.72f)
                    val unlitTickColor = Color(0x40A6B4C8)
                    val haloColor = lighting.primaryGlow.copy(alpha = 0.36f)
                    val grooveColor = Color(0x289FB5D1)
                    val notchInner = dialR * 0.36f
                    val notchOuter = dialR * 0.86f

                    onDrawBehind {
                        val clamped = latestValue
                        val activeSweepDeg = KNOB_TOTAL_SWEEP_DEG * clamped

                        // 1. Precomputed radial tick marks
                        for (i in 0 until KNOB_TICK_COUNT) {
                            val frac = i.toFloat() / (KNOB_TICK_COUNT - 1)
                            val isMajor = i == 0 || i == KNOB_TICK_COUNT - 1 || i == KNOB_TICK_COUNT / 2
                            val isLit = frac <= clamped + 0.01f && enabled
                            drawLine(
                                color = if (isLit) litTickColor else unlitTickColor,
                                start = tickStarts[i],
                                end = tickEnds[i],
                                strokeWidth = if (isMajor) majorTickW else minorTickW,
                                cap = StrokeCap.Round
                            )
                        }

                        // 2. Inactive progress groove
                        drawArc(
                            color = grooveColor,
                            startAngle = KNOB_START_ANGLE_DEG,
                            sweepAngle = KNOB_TOTAL_SWEEP_DEG,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = trackStroke
                        )

                        // 3. Halo + luminous active progress arc
                        if (activeSweepDeg > 1f && enabled) {
                            if (!reduceEffects) {
                                drawArc(
                                    color = haloColor,
                                    startAngle = KNOB_START_ANGLE_DEG,
                                    sweepAngle = activeSweepDeg,
                                    useCenter = false,
                                    topLeft = arcTopLeft,
                                    size = arcSize,
                                    style = haloStroke
                                )
                            }
                            drawArc(
                                brush = activeSweepBrush,
                                startAngle = KNOB_START_ANGLE_DEG,
                                sweepAngle = activeSweepDeg,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = trackStroke
                            )
                        }

                        // 4. Recessed dark metallic studio dial face + specular rim
                        drawCircle(
                            brush = dialFaceBrush,
                            radius = dialR,
                            center = center
                        )
                        drawCircle(
                            brush = bezelBrush,
                            radius = dialR,
                            center = center,
                            style = bezelStroke
                        )

                        // 5. Rotating indicator notch line
                        val notchAngleRad = (KNOB_START_ANGLE_DEG + activeSweepDeg) * (PI / 180.0)
                        val cosA = cos(notchAngleRad).toFloat()
                        val sinA = sin(notchAngleRad).toFloat()
                        drawLine(
                            color = if (enabled) LuminousWhite else MutedInk,
                            start = Offset(center.x + cosA * notchInner, center.y + sinA * notchInner),
                            end = Offset(center.x + cosA * notchOuter, center.y + sinA * notchOuter),
                            strokeWidth = notchStrokeW,
                            cap = StrokeCap.Round
                        )
                    }
                }
        )

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = if (enabled) LuminousWhite else MutedInk
        )
        Text(
            text = valueText,
            style = StudioMonoReadoutStyle,
            color = if (enabled) lighting.specularHighlight.copy(alpha = 0.88f) else SecondaryInk.copy(alpha = 0.5f)
        )
    }
}

package com.example.audio

import androidx.compose.runtime.Immutable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

val DEFAULT_EQ_FREQUENCIES: List<Float> = listOf(
    31f, 62f, 125f, 250f, 500f, 1000f,
    2000f, 4000f, 8000f, 12000f, 16000f, 20000f
)

const val EQ_MIN_GAIN_DB = -15f
const val EQ_MAX_GAIN_DB = 15f
const val EQ_MIN_Q = 0.3f
const val EQ_MAX_Q = 10.0f
const val EQ_DEFAULT_Q = 1.41f
const val PREAMP_MIN_DB = -12f
const val PREAMP_MAX_DB = 12f

enum class EqMode {
    GRAPHIC,
    PARAMETRIC
}

@Immutable
data class EqBand(
    val index: Int,
    val frequencyHz: Float,
    val gainDb: Float = 0f,
    val qFactor: Float = EQ_DEFAULT_Q
) {
    val defaultFrequencyHz: Float
        get() = DEFAULT_EQ_FREQUENCIES.getOrElse(index) { 1000f }

    val isFrequencyShifted: Boolean
        get() = kotlin.math.abs(frequencyHz - defaultFrequencyHz) > (defaultFrequencyHz * 0.02f).coerceAtLeast(1.5f)
}

@Immutable
data class DspParameterSnapshot(
    val eqEnabled: Boolean = true,
    val bands: List<EqBand> = defaultFlatBands(),
    val bassBoost: Float = 0.25f,     // 0f..1f -> 0..+12 dB low-shelf @ 90 Hz
    val treble: Float = 0.50f,        // 0f..1f -> -6..+12 dB high-shelf @ 10 kHz (0.333f = 0 dB)
    val preAmpDb: Float = 0f,         // -12f..+12f dB
    val stereoWidth: Float = 1.0f,    // 0f..2f (1.0f = natural stereo)
    val revision: Long = 0L
)

@Immutable
data class BuiltInPresetDef(
    val id: String,
    val name: String,
    val gainsDb: List<Float>,
    val bassBoost: Float = 0f,
    val treble: Float = 0.3333f,      // 0 dB neutral point on -6..+12 dB scale
    val preAmpDb: Float = 0f,
    val stereoWidth: Float = 1.0f
)

fun defaultFlatBands(): List<EqBand> = DEFAULT_EQ_FREQUENCIES.mapIndexed { idx, freq ->
    EqBand(index = idx, frequencyHz = freq, gainDb = 0f, qFactor = EQ_DEFAULT_Q)
}

fun bandsFromGains(gainsDb: List<Float>): List<EqBand> = DEFAULT_EQ_FREQUENCIES.mapIndexed { idx, freq ->
    EqBand(
        index = idx,
        frequencyHz = freq,
        gainDb = gainsDb.getOrElse(idx) { 0f }.coerceIn(EQ_MIN_GAIN_DB, EQ_MAX_GAIN_DB),
        qFactor = EQ_DEFAULT_Q
    )
}

object BuiltInPresets {
    const val FLAT_ID = "builtin_flat"
    const val AUDIOPHILE_ID = "builtin_audiophile"

    val ALL: List<BuiltInPresetDef> = listOf(
        BuiltInPresetDef(
            id = FLAT_ID,
            name = "Flat",
            gainsDb = listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
            bassBoost = 0f,
            treble = 0.3333f,
            preAmpDb = 0f,
            stereoWidth = 1.0f
        ),
        BuiltInPresetDef(
            id = "builtin_bass_boost",
            name = "Bass Boost",
            gainsDb = listOf(7.5f, 6.5f, 5.0f, 2.5f, 0.5f, 0f, 0f, 0.5f, 1.0f, 1.5f, 1.0f, 0.5f),
            bassBoost = 0.55f,
            treble = 0.35f,
            preAmpDb = -2.0f,
            stereoWidth = 1.1f
        ),
        BuiltInPresetDef(
            id = "builtin_treble_boost",
            name = "Treble Boost",
            gainsDb = listOf(0f, 0f, 0f, 0f, 0.5f, 1.0f, 2.5f, 4.0f, 5.5f, 6.5f, 7.0f, 6.0f),
            bassBoost = 0.05f,
            treble = 0.65f,
            preAmpDb = -1.5f,
            stereoWidth = 1.15f
        ),
        BuiltInPresetDef(
            id = "builtin_vocal",
            name = "Vocal",
            gainsDb = listOf(-2.5f, -2.0f, -1.0f, 1.0f, 3.0f, 4.5f, 4.0f, 3.0f, 1.5f, 0.5f, 0f, -1.0f),
            bassBoost = 0f,
            treble = 0.42f,
            preAmpDb = -1.0f,
            stereoWidth = 0.95f
        ),
        BuiltInPresetDef(
            id = "builtin_rock",
            name = "Rock",
            gainsDb = listOf(5.0f, 4.0f, 2.5f, 0.5f, -1.5f, -1.0f, 1.0f, 3.0f, 4.5f, 5.0f, 4.0f, 2.5f),
            bassBoost = 0.35f,
            treble = 0.48f,
            preAmpDb = -2.0f,
            stereoWidth = 1.15f
        ),
        BuiltInPresetDef(
            id = "builtin_electronic",
            name = "Electronic",
            gainsDb = listOf(6.5f, 5.5f, 3.5f, 0.5f, -1.5f, 0f, 1.5f, 3.0f, 4.5f, 5.5f, 6.0f, 4.5f),
            bassBoost = 0.50f,
            treble = 0.52f,
            preAmpDb = -2.5f,
            stereoWidth = 1.30f
        ),
        BuiltInPresetDef(
            id = "builtin_jazz",
            name = "Jazz",
            gainsDb = listOf(2.5f, 2.0f, 1.5f, 2.5f, -1.0f, -1.0f, 0.5f, 2.0f, 3.0f, 3.5f, 2.5f, 1.5f),
            bassBoost = 0.20f,
            treble = 0.45f,
            preAmpDb = -0.5f,
            stereoWidth = 1.12f
        ),
        BuiltInPresetDef(
            id = "builtin_classical",
            name = "Classical",
            gainsDb = listOf(3.0f, 2.5f, 1.5f, 0.5f, 0f, 0f, -0.5f, 1.0f, 2.5f, 3.5f, 4.0f, 3.0f),
            bassBoost = 0.15f,
            treble = 0.46f,
            preAmpDb = -1.0f,
            stereoWidth = 1.25f
        ),
        BuiltInPresetDef(
            id = AUDIOPHILE_ID,
            name = "Audiophile",
            gainsDb = listOf(2.0f, 1.5f, 0.5f, 0f, -0.5f, 0.5f, 1.0f, 1.5f, 2.0f, 2.5f, 3.0f, 2.0f),
            bassBoost = 0.18f,
            treble = 0.44f,
            preAmpDb = -0.5f,
            stereoWidth = 1.18f
        )
    )
}

fun encodeBandsPayload(bands: List<EqBand>): String =
    bands.joinToString(";") { band ->
        "${band.index}:${band.frequencyHz}:${band.gainDb}:${band.qFactor}"
    }

fun decodeBandsPayload(payload: String?): List<EqBand> {
    if (payload.isNullOrBlank()) return defaultFlatBands()
    val parsed = payload.split(";").mapNotNull { entry ->
        val parts = entry.split(":")
        if (parts.size != 4) return@mapNotNull null
        val index = parts[0].toIntOrNull() ?: return@mapNotNull null
        val freq = parts[1].toFloatOrNull() ?: return@mapNotNull null
        val gain = parts[2].toFloatOrNull() ?: return@mapNotNull null
        val q = parts[3].toFloatOrNull() ?: return@mapNotNull null
        EqBand(
            index = index,
            frequencyHz = freq.coerceIn(20f, 20000f),
            gainDb = gain.coerceIn(EQ_MIN_GAIN_DB, EQ_MAX_GAIN_DB),
            qFactor = q.coerceIn(EQ_MIN_Q, EQ_MAX_Q)
        )
    }
    return if (parsed.size == 12) parsed.sortedBy { it.index } else defaultFlatBands()
}

fun formatFrequencyHz(freqHz: Float): String {
    return when {
        freqHz >= 1000f -> {
            val k = freqHz / 1000f
            val rounded = kotlin.math.round(k * 10f) / 10f
            if (rounded % 1f == 0f) "${rounded.toInt()}k" else "${rounded}k"
        }
        else -> freqHz.toInt().toString()
    }
}

fun formatGainDb(gainDb: Float): String {
    val rounded = kotlin.math.round(gainDb * 10f) / 10f
    return when {
        rounded > 0.05f -> "+%.1f".format(rounded)
        rounded < -0.05f -> "%.1f".format(rounded)
        else -> "0.0"
    }
}

/**
 * Computes exact digital biquad coefficients matching TwelveBandDspProcessor
 * so the Parametric frequency-response canvas mirrors actual real-time DSP output.
 */
@Immutable
data class BiquadCoefficients(
    val b0: Double = 1.0,
    val b1: Double = 0.0,
    val b2: Double = 0.0,
    val a1: Double = 0.0,
    val a2: Double = 0.0
)

object BiquadMath {

    fun clampFrequency(freqHz: Double, sampleRate: Int): Double {
        val maxFreq = (sampleRate * 0.45).coerceAtLeast(1000.0)
        return freqHz.coerceIn(20.0, maxFreq)
    }

    /**
     * Zero-allocation in-place coefficient design for real-time audio thread use.
     * Writes [b0, b1, b2, a1, a2] into [out] (must have size >= 5).
     */
    fun designBandFilterInto(
        freqHz: Double,
        gainDb: Double,
        qFactor: Double,
        sampleRate: Int,
        out: DoubleArray
    ) {
        if (kotlin.math.abs(gainDb) < 0.01) {
            out[0] = 1.0; out[1] = 0.0; out[2] = 0.0; out[3] = 0.0; out[4] = 0.0
            return
        }
        val fs = sampleRate.coerceAtLeast(8000).toDouble()
        val safeQ = qFactor.coerceIn(EQ_MIN_Q.toDouble(), EQ_MAX_Q.toDouble())

        if (freqHz > 0.42 * fs) {
            designHighShelfInto(
                freqHz = 0.39 * fs,
                gainDb = gainDb,
                qFactor = 0.707,
                sampleRate = sampleRate,
                out = out
            )
            return
        }

        val fc = clampFrequency(freqHz, sampleRate)
        val w0 = 2.0 * PI * fc / fs
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val a = 10.0.pow(gainDb / 40.0)

        val nyquistRatio = fc / (fs * 0.5)
        val bwScale = (1.0 - 0.35 * nyquistRatio * nyquistRatio).coerceIn(0.45, 1.0)
        val alpha = (sinW0 / (2.0 * safeQ)) * bwScale

        val b0 = 1.0 + alpha * a
        val b1 = -2.0 * cosW0
        val b2 = 1.0 - alpha * a
        val a0 = 1.0 + alpha / a
        val a1 = -2.0 * cosW0
        val a2 = 1.0 - alpha / a

        if (kotlin.math.abs(a0) < 1e-12) {
            out[0] = 1.0; out[1] = 0.0; out[2] = 0.0; out[3] = 0.0; out[4] = 0.0
            return
        }
        val invA0 = 1.0 / a0
        out[0] = b0 * invA0
        out[1] = b1 * invA0
        out[2] = b2 * invA0
        out[3] = a1 * invA0
        out[4] = a2 * invA0
    }

    fun designLowShelfInto(
        freqHz: Double,
        gainDb: Double,
        qFactor: Double = 0.707,
        sampleRate: Int,
        out: DoubleArray
    ) {
        if (kotlin.math.abs(gainDb) < 0.01) {
            out[0] = 1.0; out[1] = 0.0; out[2] = 0.0; out[3] = 0.0; out[4] = 0.0
            return
        }
        val fs = sampleRate.coerceAtLeast(8000).toDouble()
        val fc = clampFrequency(freqHz, sampleRate)
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * fc / fs
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * qFactor)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

        val b0 = a * ((a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha)
        val b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)
        val b2 = a * ((a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha)
        val a0 = (a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha
        val a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW0)
        val a2 = (a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha

        if (kotlin.math.abs(a0) < 1e-12) {
            out[0] = 1.0; out[1] = 0.0; out[2] = 0.0; out[3] = 0.0; out[4] = 0.0
            return
        }
        val invA0 = 1.0 / a0
        out[0] = b0 * invA0
        out[1] = b1 * invA0
        out[2] = b2 * invA0
        out[3] = a1 * invA0
        out[4] = a2 * invA0
    }

    fun designHighShelfInto(
        freqHz: Double,
        gainDb: Double,
        qFactor: Double = 0.707,
        sampleRate: Int,
        out: DoubleArray
    ) {
        if (kotlin.math.abs(gainDb) < 0.01) {
            out[0] = 1.0; out[1] = 0.0; out[2] = 0.0; out[3] = 0.0; out[4] = 0.0
            return
        }
        val fs = sampleRate.coerceAtLeast(8000).toDouble()
        val fc = clampFrequency(freqHz, sampleRate)
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * fc / fs
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / (2.0 * qFactor)
        val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha

        val b0 = a * ((a + 1.0) + (a - 1.0) * cosW0 + twoSqrtAAlpha)
        val b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)
        val b2 = a * ((a + 1.0) + (a - 1.0) * cosW0 - twoSqrtAAlpha)
        val a0 = (a + 1.0) - (a - 1.0) * cosW0 + twoSqrtAAlpha
        val a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0)
        val a2 = (a + 1.0) - (a - 1.0) * cosW0 - twoSqrtAAlpha

        if (kotlin.math.abs(a0) < 1e-12) {
            out[0] = 1.0; out[1] = 0.0; out[2] = 0.0; out[3] = 0.0; out[4] = 0.0
            return
        }
        val invA0 = 1.0 / a0
        out[0] = b0 * invA0
        out[1] = b1 * invA0
        out[2] = b2 * invA0
        out[3] = a1 * invA0
        out[4] = a2 * invA0
    }

    /**
     * Nyquist-safe peaking filter:
     * - Automatically transitions ultra-high bands (fc > 0.42 * fs, e.g., 20kHz @ 44.1kHz)
     *   into a smooth high-shelf at 0.39 * fs so poles stay safely inside the unit circle.
     * - Below 0.42 * fs, computes an Orfanidis / matched-Z peaking biquad with finite Nyquist gain.
     */
    fun designBandFilter(
        freqHz: Double,
        gainDb: Double,
        qFactor: Double,
        sampleRate: Int
    ): BiquadCoefficients {
        val out = DoubleArray(5)
        designBandFilterInto(freqHz, gainDb, qFactor, sampleRate, out)
        return BiquadCoefficients(out[0], out[1], out[2], out[3], out[4])
    }

    fun designLowShelf(
        freqHz: Double,
        gainDb: Double,
        qFactor: Double = 0.707,
        sampleRate: Int
    ): BiquadCoefficients {
        val out = DoubleArray(5)
        designLowShelfInto(freqHz, gainDb, qFactor, sampleRate, out)
        return BiquadCoefficients(out[0], out[1], out[2], out[3], out[4])
    }

    fun designHighShelf(
        freqHz: Double,
        gainDb: Double,
        qFactor: Double = 0.707,
        sampleRate: Int
    ): BiquadCoefficients {
        val out = DoubleArray(5)
        designHighShelfInto(freqHz, gainDb, qFactor, sampleRate, out)
        return BiquadCoefficients(out[0], out[1], out[2], out[3], out[4])
    }

    fun magnitudeDbAt(coeffs: BiquadCoefficients, freqHz: Double, sampleRate: Int): Double {
        return magnitudeDbAtRaw(coeffs.b0, coeffs.b1, coeffs.b2, coeffs.a1, coeffs.a2, freqHz, sampleRate)
    }

    private fun magnitudeDbAtRaw(
        b0: Double,
        b1: Double,
        b2: Double,
        a1: Double,
        a2: Double,
        freqHz: Double,
        sampleRate: Int
    ): Double {
        val fs = sampleRate.coerceAtLeast(8000).toDouble()
        val w = 2.0 * PI * freqHz / fs
        val cosW = cos(w)
        val sinW = sin(w)
        val cos2W = 2.0 * cosW * cosW - 1.0
        val sin2W = 2.0 * sinW * cosW

        val numRe = b0 + b1 * cosW + b2 * cos2W
        val numIm = -(b1 * sinW + b2 * sin2W)
        val denRe = 1.0 + a1 * cosW + a2 * cos2W
        val denIm = -(a1 * sinW + a2 * sin2W)

        val numMagSq = numRe * numRe + numIm * numIm
        val denMagSq = (denRe * denRe + denIm * denIm).coerceAtLeast(1e-24)
        return 10.0 * log10((numMagSq / denMagSq).coerceAtLeast(1e-12))
    }

    fun computeCombinedResponseDb(
        freqHz: Double,
        bands: List<EqBand>,
        sampleRate: Int
    ): Float {
        var totalDb = 0.0
        val tmp = DoubleArray(5)
        for (i in bands.indices) {
            val band = bands[i]
            if (kotlin.math.abs(band.gainDb) >= 0.01f) {
                designBandFilterInto(
                    freqHz = band.frequencyHz.toDouble(),
                    gainDb = band.gainDb.toDouble(),
                    qFactor = band.qFactor.toDouble(),
                    sampleRate = sampleRate,
                    out = tmp
                )
                totalDb += magnitudeDbAtRaw(tmp[0], tmp[1], tmp[2], tmp[3], tmp[4], freqHz, sampleRate)
            }
        }
        return totalDb.toFloat().coerceIn(-18f, 18f)
    }

    /**
     * Designs each active band ONCE (<= 12 filters) and evaluates the full combined curve
     * across [outDb]. Eliminates the 85x redundant filter design work in the Parametric canvas.
     */
    fun computeResponseCurveInto(
        bands: List<EqBand>,
        sampleRate: Int,
        outDb: FloatArray,
        minHz: Float = 20f,
        maxHz: Float = 20000f
    ) {
        val sampleCount = outDb.size
        if (sampleCount == 0) return

        // Precompute biquads once for active bands only
        val maxBands = bands.size
        val activeB0 = DoubleArray(maxBands)
        val activeB1 = DoubleArray(maxBands)
        val activeB2 = DoubleArray(maxBands)
        val activeA1 = DoubleArray(maxBands)
        val activeA2 = DoubleArray(maxBands)
        val tmp = DoubleArray(5)
        var activeCount = 0

        for (i in 0 until maxBands) {
            val band = bands[i]
            if (kotlin.math.abs(band.gainDb) >= 0.01f) {
                designBandFilterInto(
                    freqHz = band.frequencyHz.toDouble(),
                    gainDb = band.gainDb.toDouble(),
                    qFactor = band.qFactor.toDouble(),
                    sampleRate = sampleRate,
                    out = tmp
                )
                activeB0[activeCount] = tmp[0]
                activeB1[activeCount] = tmp[1]
                activeB2[activeCount] = tmp[2]
                activeA1[activeCount] = tmp[3]
                activeA2[activeCount] = tmp[4]
                activeCount++
            }
        }

        if (activeCount == 0) {
            outDb.fill(0f)
            return
        }

        val fs = sampleRate.coerceAtLeast(8000).toDouble()
        val twoPiOverFs = 2.0 * PI / fs
        val ratio = (maxHz / minHz).toDouble()
        val denom = (sampleCount - 1).coerceAtLeast(1).toDouble()

        for (step in 0 until sampleCount) {
            val norm = step.toDouble() / denom
            val freqHz = minHz * ratio.pow(norm)
            val w = twoPiOverFs * freqHz
            val cosW = cos(w)
            val sinW = sin(w)
            val cos2W = 2.0 * cosW * cosW - 1.0
            val sin2W = 2.0 * sinW * cosW

            var totalDb = 0.0
            for (b in 0 until activeCount) {
                val b0 = activeB0[b]
                val b1 = activeB1[b]
                val b2 = activeB2[b]
                val a1 = activeA1[b]
                val a2 = activeA2[b]
                val numRe = b0 + b1 * cosW + b2 * cos2W
                val numIm = -(b1 * sinW + b2 * sin2W)
                val denRe = 1.0 + a1 * cosW + a2 * cos2W
                val denIm = -(a1 * sinW + a2 * sin2W)
                val numMagSq = numRe * numRe + numIm * numIm
                val denMagSq = (denRe * denRe + denIm * denIm).coerceAtLeast(1e-24)
                totalDb += 10.0 * log10((numMagSq / denMagSq).coerceAtLeast(1e-12))
            }
            outDb[step] = totalDb.toFloat().coerceIn(-18f, 18f)
        }
    }

    fun frequencyToLogNorm(freqHz: Float, minHz: Float = 20f, maxHz: Float = 20000f): Float {
        val clamped = freqHz.coerceIn(minHz, maxHz)
        return (ln(clamped / minHz) / ln(maxHz / minHz)).coerceIn(0f, 1f)
    }

    fun logNormToFrequency(norm: Float, minHz: Float = 20f, maxHz: Float = 20000f): Float {
        val clamped = norm.coerceIn(0f, 1f)
        return (minHz * (maxHz / minHz).pow(clamped)).coerceIn(minHz, maxHz)
    }
}

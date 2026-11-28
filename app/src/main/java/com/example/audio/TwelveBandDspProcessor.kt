package com.example.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Real-time 12-band graphic/parametric stereo DSP AudioProcessor for Media3 ExoPlayer.
 *
 * Audio-thread performance guarantees (Phase 6):
 * - Zero heap allocations, zero boxing, zero lambdas, and zero logging inside [queueInput].
 * - Preallocated channel scratch arrays and in-place biquad coefficient writes.
 * - Snapshot-revision & settled fast-path: skips all smoothing and biquad trig math once
 *   parameters converge, recalculating only when [DspParameterSnapshot.revision], ReplayGain,
 *   or sample rate changes.
 * - 4x decimated RMS / 3-band waveform energy accumulation into ping-pong [StudioDspBridge] buffers.
 * - Transposed Direct Form II (TDF-II) biquads with denormal protection, Nyquist-safe 20kHz guard,
 *   ReplayGain pre-amp stage before soft-clipping limiter, and 7ms click-free parameter smoothing.
 */
@OptIn(UnstableApi::class)
class TwelveBandDspProcessor : BaseAudioProcessor() {

    private class Tdf2Biquad {
        var b0 = 1.0
        var b1 = 0.0
        var b2 = 0.0
        var a1 = 0.0
        var a2 = 0.0
        var active = false

        private var z1 = DoubleArray(2)
        private var z2 = DoubleArray(2)

        fun ensureChannels(count: Int) {
            if (z1.size < count) {
                z1 = DoubleArray(count)
                z2 = DoubleArray(count)
            }
        }

        fun setCoefficientsFromArray(c: DoubleArray, isActive: Boolean) {
            b0 = c[0]
            b1 = c[1]
            b2 = c[2]
            a1 = c[3]
            a2 = c[4]
            active = isActive
        }

        fun resetState() {
            z1.fill(0.0)
            z2.fill(0.0)
        }

        fun processSample(channel: Int, x: Double): Double {
            val y = b0 * x + z1[channel]
            var nextZ1 = b1 * x - a1 * y + z2[channel]
            var nextZ2 = b2 * x - a2 * y
            if (abs(nextZ1) < 1e-20) nextZ1 = 0.0
            if (abs(nextZ2) < 1e-20) nextZ2 = 0.0
            z1[channel] = nextZ1
            z2[channel] = nextZ2
            return y
        }
    }

    private var sampleRateHz = 44100
    private var channelCount = 2
    private var pcmEncoding = C.ENCODING_PCM_16BIT

    // 12 peaking/shelf bands + Bass low-shelf + Treble high-shelf
    private val bandFilters = Array(12) { Tdf2Biquad() }
    private val bassShelfFilter = Tdf2Biquad()
    private val trebleShelfFilter = Tdf2Biquad()

    // Preallocated scratch buffers (resized only inside onConfigure)
    private var frameSamples = DoubleArray(2)
    private var drySamples = DoubleArray(2)
    private val coeffScratch = DoubleArray(5)

    // Cached target parameters extracted only when revision or replayGain changes
    private val targetBandFreqs = DoubleArray(12) { DEFAULT_EQ_FREQUENCIES[it].toDouble() }
    private val targetBandGains = DoubleArray(12) { 0.0 }
    private val targetBandQs = DoubleArray(12) { EQ_DEFAULT_Q.toDouble() }
    private var targetBassDb = 0.0
    private var targetTrebleDb = 0.0
    private var targetPreAmpLinear = 1.0
    private var targetReplayGainLinear = 1.0
    private var targetStereoWidth = 1.0
    private var targetWetMix = 1.0

    // Smoothed DSP parameters (7ms time constant -> click-free drags)
    private val smoothedBandFreqs = DoubleArray(12) { DEFAULT_EQ_FREQUENCIES[it].toDouble() }
    private val smoothedBandGains = DoubleArray(12) { 0.0 }
    private val smoothedBandQs = DoubleArray(12) { EQ_DEFAULT_Q.toDouble() }
    private var smoothedBassDb = 0.0
    private var smoothedTrebleDb = 0.0
    private var smoothedPreAmpLinear = 1.0
    private var smoothedReplayGainLinear = 1.0
    private var smoothedStereoWidth = 1.0
    private var smoothedWetMix = 1.0

    private var filtersInitialized = false
    private var lastAppliedRevision = Long.MIN_VALUE
    private var lastAppliedReplayGainBits = Int.MIN_VALUE
    private var parametersSettled = false

    // Rolling waveform bars smoothed across audio buffers (zero-alloc publication)
    private val smoothedWaveBars = FloatArray(StudioDspBridge.WAVEFORM_BAR_COUNT) {
        StudioDspBridge.idleBarHeight(it, StudioDspBridge.WAVEFORM_BAR_COUNT)
    }
    private var wavePhase = 0.0

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            return AudioFormat.NOT_SET
        }
        if (inputAudioFormat.channelCount < 1) {
            return AudioFormat.NOT_SET
        }

        val sampleRateChanged = sampleRateHz != inputAudioFormat.sampleRate
        val channelsChanged = channelCount != inputAudioFormat.channelCount

        sampleRateHz = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        pcmEncoding = inputAudioFormat.encoding

        if (frameSamples.size < channelCount) {
            frameSamples = DoubleArray(channelCount)
            drySamples = DoubleArray(channelCount)
        }

        StudioDspBridge.updateSampleRate(sampleRateHz)

        for (i in 0 until 12) {
            bandFilters[i].ensureChannels(channelCount)
            if (sampleRateChanged || channelsChanged) bandFilters[i].resetState()
        }
        bassShelfFilter.ensureChannels(channelCount)
        trebleShelfFilter.ensureChannels(channelCount)
        if (sampleRateChanged || channelsChanged) {
            bassShelfFilter.resetState()
            trebleShelfFilter.resetState()
        }

        syncInitialSmoothedState(StudioDspBridge.currentSnapshot(), forceRecalc = true)
        return inputAudioFormat
    }

    override fun onFlush() {
        for (i in 0 until 12) bandFilters[i].resetState()
        bassShelfFilter.resetState()
        trebleShelfFilter.resetState()
    }

    override fun onReset() {
        onFlush()
        filtersInitialized = false
        lastAppliedRevision = Long.MIN_VALUE
        lastAppliedReplayGainBits = Int.MIN_VALUE
        parametersSettled = false
        hasAnyActiveFilter = false
    }

    private var hasAnyActiveFilter = false

    @Volatile
    internal var lastBufferSkippedBiquads: Boolean = false
        private set

    @Volatile
    internal var lastBufferComputedWaveform: Boolean = false
        private set

    private fun refreshActiveFilterFlag() {
        var any = bassShelfFilter.active || trebleShelfFilter.active
        if (!any) {
            var idx = 0
            while (idx < 12) {
                if (bandFilters[idx].active) {
                    any = true
                    break
                }
                idx++
            }
        }
        hasAnyActiveFilter = any
    }

    private fun extractTargets(snapshot: DspParameterSnapshot, rgBits: Int) {
        val bands = snapshot.bands
        val bandCount = bands.size
        for (i in 0 until 12) {
            if (i < bandCount) {
                val band = bands[i]
                targetBandFreqs[i] = band.frequencyHz.toDouble()
                targetBandGains[i] = band.gainDb.toDouble()
                targetBandQs[i] = band.qFactor.toDouble()
            } else {
                targetBandFreqs[i] = DEFAULT_EQ_FREQUENCIES[i].toDouble()
                targetBandGains[i] = 0.0
                targetBandQs[i] = EQ_DEFAULT_Q.toDouble()
            }
        }
        targetBassDb = snapshot.bassBoost.coerceIn(0f, 1f) * 12.0
        targetTrebleDb = (snapshot.treble.coerceIn(0f, 1f) * 18.0) - 6.0
        targetPreAmpLinear = 10.0.pow(snapshot.preAmpDb.coerceIn(PREAMP_MIN_DB, PREAMP_MAX_DB) / 20.0)
        targetReplayGainLinear = ReplayGainEngine.dbToLinear(java.lang.Float.intBitsToFloat(rgBits))
        targetStereoWidth = snapshot.stereoWidth.coerceIn(0f, 2f).toDouble()
        targetWetMix = if (snapshot.eqEnabled) 1.0 else 0.0
        lastAppliedRevision = snapshot.revision
        lastAppliedReplayGainBits = rgBits
        parametersSettled = false
    }

    private fun syncInitialSmoothedState(snapshot: DspParameterSnapshot, forceRecalc: Boolean) {
        if (!filtersInitialized || forceRecalc) {
            val rgBits = StudioDspBridge.currentReplayGainDbBits()
            extractTargets(snapshot, rgBits)
            for (i in 0 until 12) {
                smoothedBandFreqs[i] = targetBandFreqs[i]
                smoothedBandGains[i] = targetBandGains[i]
                smoothedBandQs[i] = targetBandQs[i]
                val isActive = abs(smoothedBandGains[i]) >= 0.01
                BiquadMath.designBandFilterInto(
                    freqHz = smoothedBandFreqs[i],
                    gainDb = smoothedBandGains[i],
                    qFactor = smoothedBandQs[i],
                    sampleRate = sampleRateHz,
                    out = coeffScratch
                )
                bandFilters[i].setCoefficientsFromArray(coeffScratch, isActive)
            }
            smoothedBassDb = targetBassDb
            smoothedTrebleDb = targetTrebleDb
            smoothedPreAmpLinear = targetPreAmpLinear
            smoothedReplayGainLinear = targetReplayGainLinear
            smoothedStereoWidth = targetStereoWidth
            smoothedWetMix = targetWetMix

            BiquadMath.designLowShelfInto(90.0, smoothedBassDb, 0.707, sampleRateHz, coeffScratch)
            bassShelfFilter.setCoefficientsFromArray(coeffScratch, abs(smoothedBassDb) >= 0.01)

            BiquadMath.designHighShelfInto(10000.0, smoothedTrebleDb, 0.707, sampleRateHz, coeffScratch)
            trebleShelfFilter.setCoefficientsFromArray(coeffScratch, abs(smoothedTrebleDb) >= 0.01)

            refreshActiveFilterFlag()
            filtersInitialized = true
            parametersSettled = true
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remainingBytes = inputBuffer.remaining()
        if (remainingBytes == 0) return

        val isFloat = pcmEncoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (isFloat) 4 else 2
        val chCount = channelCount
        val frameSize = bytesPerSample * chCount
        val totalFrames = remainingBytes / frameSize
        if (totalFrames <= 0) return

        val outputBuffer = replaceOutputBuffer(totalFrames * frameSize)
        val snapshot = StudioDspBridge.currentSnapshot()
        if (!filtersInitialized) {
            syncInitialSmoothedState(snapshot, forceRecalc = true)
        } else {
            val rgBits = StudioDspBridge.currentReplayGainDbBits()
            if (snapshot.revision != lastAppliedRevision || rgBits != lastAppliedReplayGainBits) {
                extractTargets(snapshot, rgBits)
            }
        }

        val computeWaveform = StudioDspBridge.isWaveformAnalysisActive()
        lastBufferComputedWaveform = false
        lastBufferSkippedBiquads = false

        var sumSq = 0.0
        var lowSumSq = 0.0
        var midSumSq = 0.0
        var highSumSq = 0.0
        var prevSampleForDiff = 0.0
        var lpState = 0.0
        var decimatedSamples = 0
        val invChannels = 1.0 / chCount.toDouble()

        val fSamples = frameSamples
        val dSamples = drySamples

        if (parametersSettled) {
            // Fast path: parameters have converged; skip all smoothing and biquad trig recalculations
            val preAmp = smoothedPreAmpLinear
            val rgGain = smoothedReplayGainLinear
            val stereoW = smoothedStereoWidth
            val wet = smoothedWetMix
            val dry = 1.0 - wet
            val applyEq = wet > 0.0001
            val applyStereo = chCount >= 2 && applyEq && abs(stereoW - 1.0) > 0.001
            val bassActive = bassShelfFilter.active
            val trebleActive = trebleShelfFilter.active
            val hasRg = abs(rgGain - 1.0) >= 0.0001
            val hasPreAmp = abs(preAmp - 1.0) >= 0.0001

            // Skip biquad stages entirely when EQ is bypassed OR completely flat with no pre-amp/shelves/ReplayGain/stereo,
            // while ALWAYS keeping the soft-clip limiter active.
            val canUseLimiterOnlyBypass = (!applyEq && !hasRg) ||
                (!hasAnyActiveFilter && !applyStereo && !hasPreAmp && !hasRg)

            if (canUseLimiterOnlyBypass) {
                lastBufferSkippedBiquads = true
                if (!computeWaveform) {
                    val totalSamples = totalFrames * chCount
                    var s = 0
                    if (isFloat) {
                        while (s < totalSamples) {
                            outputBuffer.putFloat(softClip(inputBuffer.float.toDouble()).toFloat())
                            s++
                        }
                    } else {
                        while (s < totalSamples) {
                            val limited = softClip(inputBuffer.short.toDouble() * (1.0 / 32768.0))
                            outputBuffer.putShort((limited * 32767.0).toInt().coerceIn(-32768, 32767).toShort())
                            s++
                        }
                    }
                } else {
                    var f = 0
                    while (f < totalFrames) {
                        var monoOut = 0.0
                        var ch = 0
                        while (ch < chCount) {
                            val sample = if (isFloat) {
                                inputBuffer.float.toDouble()
                            } else {
                                inputBuffer.short.toDouble() * (1.0 / 32768.0)
                            }
                            val limited = softClip(sample)
                            monoOut += limited
                            if (isFloat) {
                                outputBuffer.putFloat(limited.toFloat())
                            } else {
                                outputBuffer.putShort((limited * 32767.0).toInt().coerceIn(-32768, 32767).toShort())
                            }
                            ch++
                        }
                        if ((f and 3) == 0) {
                            monoOut *= invChannels
                            sumSq += monoOut * monoOut
                            lpState += 0.22 * (monoOut - lpState)
                            val high = monoOut - prevSampleForDiff
                            prevSampleForDiff = monoOut
                            val mid = monoOut - lpState - high * 0.5
                            lowSumSq += lpState * lpState
                            midSumSq += mid * mid
                            highSumSq += high * high
                            decimatedSamples++
                        }
                        f++
                    }
                }
            } else {
                val runBiquads = applyEq && hasAnyActiveFilter
                if (!runBiquads) {
                    lastBufferSkippedBiquads = true
                }
                var f = 0
                while (f < totalFrames) {
                    var ch = 0
                    while (ch < chCount) {
                        val sample = if (isFloat) {
                            inputBuffer.float.toDouble()
                        } else {
                            inputBuffer.short.toDouble() * (1.0 / 32768.0)
                        }
                        val leveled = if (hasRg) sample * rgGain else sample
                        dSamples[ch] = leveled
                        var processed = if (hasPreAmp) leveled * preAmp else leveled
                        if (runBiquads) {
                            var b = 0
                            while (b < 12) {
                                val filter = bandFilters[b]
                                if (filter.active) {
                                    processed = filter.processSample(ch, processed)
                                }
                                b++
                            }
                            if (bassActive) {
                                processed = bassShelfFilter.processSample(ch, processed)
                            }
                            if (trebleActive) {
                                processed = trebleShelfFilter.processSample(ch, processed)
                            }
                        }
                        fSamples[ch] = processed
                        ch++
                    }

                    if (applyStereo) {
                        val mid = 0.5 * (fSamples[0] + fSamples[1])
                        val side = 0.5 * (fSamples[0] - fSamples[1]) * stereoW
                        fSamples[0] = mid + side
                        fSamples[1] = mid - side
                    }

                    var monoOut = 0.0
                    ch = 0
                    while (ch < chCount) {
                        val mixed = dSamples[ch] * dry + fSamples[ch] * wet
                        val limited = softClip(mixed)
                        monoOut += limited
                        if (isFloat) {
                            outputBuffer.putFloat(limited.toFloat())
                        } else {
                            val pcm16 = (limited * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
                            outputBuffer.putShort(pcm16)
                        }
                        ch++
                    }

                    // 4x decimated RMS / 3-band energy accumulation ONLY when waveform is active & visible
                    if (computeWaveform && (f and 3) == 0) {
                        monoOut *= invChannels
                        sumSq += monoOut * monoOut
                        lpState += 0.22 * (monoOut - lpState)
                        val high = monoOut - prevSampleForDiff
                        prevSampleForDiff = monoOut
                        val mid = monoOut - lpState - high * 0.5
                        lowSumSq += lpState * lpState
                        midSumSq += mid * mid
                        highSumSq += high * high
                        decimatedSamples++
                    }
                    f++
                }
            }
        } else {
            // Smoothing path: 64-frame sub-blocks with 7ms exponential smoothing, zero heap allocations
            val subBlockFrames = 64
            val tauSeconds = 0.007
            var framesProcessed = 0

            while (framesProcessed < totalFrames) {
                val blockCount = minOf(subBlockFrames, totalFrames - framesProcessed)
                val blockDurationSec = blockCount.toDouble() / sampleRateHz.toDouble()
                val alpha = 1.0 - exp(-blockDurationSec / tauSeconds)

                var anyStillMoving = false

                var i = 0
                while (i < 12) {
                    val tFreq = targetBandFreqs[i]
                    val tGain = targetBandGains[i]
                    val tQ = targetBandQs[i]
                    val dFreq = tFreq - smoothedBandFreqs[i]
                    val dGain = tGain - smoothedBandGains[i]
                    val dQ = tQ - smoothedBandQs[i]

                    if (abs(dFreq) > 0.25 || abs(dGain) > 0.005 || abs(dQ) > 0.005) {
                        if (abs(dFreq) < 0.5) {
                            smoothedBandFreqs[i] = tFreq
                        } else {
                            smoothedBandFreqs[i] += dFreq * alpha
                            anyStillMoving = true
                        }
                        if (abs(dGain) < 0.01) {
                            smoothedBandGains[i] = tGain
                        } else {
                            smoothedBandGains[i] += dGain * alpha
                            anyStillMoving = true
                        }
                        if (abs(dQ) < 0.01) {
                            smoothedBandQs[i] = tQ
                        } else {
                            smoothedBandQs[i] += dQ * alpha
                            anyStillMoving = true
                        }
                        val isActive = abs(smoothedBandGains[i]) >= 0.01
                        BiquadMath.designBandFilterInto(
                            freqHz = smoothedBandFreqs[i],
                            gainDb = smoothedBandGains[i],
                            qFactor = smoothedBandQs[i],
                            sampleRate = sampleRateHz,
                            out = coeffScratch
                        )
                        bandFilters[i].setCoefficientsFromArray(coeffScratch, isActive)
                    }
                    i++
                }

                val dBass = targetBassDb - smoothedBassDb
                if (abs(dBass) > 0.005) {
                    if (abs(dBass) < 0.01) {
                        smoothedBassDb = targetBassDb
                    } else {
                        smoothedBassDb += dBass * alpha
                        anyStillMoving = true
                    }
                    BiquadMath.designLowShelfInto(90.0, smoothedBassDb, 0.707, sampleRateHz, coeffScratch)
                    bassShelfFilter.setCoefficientsFromArray(coeffScratch, abs(smoothedBassDb) >= 0.01)
                }

                val dTreble = targetTrebleDb - smoothedTrebleDb
                if (abs(dTreble) > 0.005) {
                    if (abs(dTreble) < 0.01) {
                        smoothedTrebleDb = targetTrebleDb
                    } else {
                        smoothedTrebleDb += dTreble * alpha
                        anyStillMoving = true
                    }
                    BiquadMath.designHighShelfInto(10000.0, smoothedTrebleDb, 0.707, sampleRateHz, coeffScratch)
                    trebleShelfFilter.setCoefficientsFromArray(coeffScratch, abs(smoothedTrebleDb) >= 0.01)
                }

                val startPreAmp = smoothedPreAmpLinear
                val endPreAmp = if (abs(targetPreAmpLinear - startPreAmp) < 0.0005) {
                    targetPreAmpLinear
                } else {
                    anyStillMoving = true
                    startPreAmp + (targetPreAmpLinear - startPreAmp) * alpha
                }
                smoothedPreAmpLinear = endPreAmp

                val startRg = smoothedReplayGainLinear
                val endRg = if (abs(targetReplayGainLinear - startRg) < 0.0005) {
                    targetReplayGainLinear
                } else {
                    anyStillMoving = true
                    startRg + (targetReplayGainLinear - startRg) * alpha
                }
                smoothedReplayGainLinear = endRg

                val startStereo = smoothedStereoWidth
                val endStereo = if (abs(targetStereoWidth - startStereo) < 0.001) {
                    targetStereoWidth
                } else {
                    anyStillMoving = true
                    startStereo + (targetStereoWidth - startStereo) * alpha
                }
                smoothedStereoWidth = endStereo

                val startWet = smoothedWetMix
                val endWet = if (abs(targetWetMix - startWet) < 0.001) {
                    targetWetMix
                } else {
                    anyStillMoving = true
                    startWet + (targetWetMix - startWet) * alpha
                }
                smoothedWetMix = endWet

                if (!anyStillMoving) {
                    parametersSettled = true
                }
                refreshActiveFilterFlag()

                val invBlock = 1.0 / blockCount.toDouble()
                val bassActive = bassShelfFilter.active
                val trebleActive = trebleShelfFilter.active

                var f = 0
                while (f < blockCount) {
                    val frac = f * invBlock
                    val preAmp = startPreAmp + (endPreAmp - startPreAmp) * frac
                    val rgGain = startRg + (endRg - startRg) * frac
                    val stereoW = startStereo + (endStereo - startStereo) * frac
                    val wet = startWet + (endWet - startWet) * frac
                    val dry = 1.0 - wet
                    val applyEq = wet > 0.0001

                    var ch = 0
                    while (ch < chCount) {
                        val sample = if (isFloat) {
                            inputBuffer.float.toDouble()
                        } else {
                            inputBuffer.short.toDouble() * (1.0 / 32768.0)
                        }
                        val leveled = sample * rgGain
                        dSamples[ch] = leveled
                        var processed = leveled * preAmp
                        if (applyEq) {
                            var b = 0
                            while (b < 12) {
                                val filter = bandFilters[b]
                                if (filter.active) {
                                    processed = filter.processSample(ch, processed)
                                }
                                b++
                            }
                            if (bassActive) {
                                processed = bassShelfFilter.processSample(ch, processed)
                            }
                            if (trebleActive) {
                                processed = trebleShelfFilter.processSample(ch, processed)
                            }
                        }
                        fSamples[ch] = processed
                        ch++
                    }

                    if (chCount >= 2 && applyEq && abs(stereoW - 1.0) > 0.001) {
                        val mid = 0.5 * (fSamples[0] + fSamples[1])
                        val side = 0.5 * (fSamples[0] - fSamples[1]) * stereoW
                        fSamples[0] = mid + side
                        fSamples[1] = mid - side
                    }

                    var monoOut = 0.0
                    ch = 0
                    while (ch < chCount) {
                        val mixed = dSamples[ch] * dry + fSamples[ch] * wet
                        val limited = softClip(mixed)
                        monoOut += limited
                        if (isFloat) {
                            outputBuffer.putFloat(limited.toFloat())
                        } else {
                            val pcm16 = (limited * 32767.0).toInt().coerceIn(-32768, 32767).toShort()
                            outputBuffer.putShort(pcm16)
                        }
                        ch++
                    }

                    if (computeWaveform && ((framesProcessed + f) and 3) == 0) {
                        monoOut *= invChannels
                        sumSq += monoOut * monoOut
                        lpState += 0.22 * (monoOut - lpState)
                        val high = monoOut - prevSampleForDiff
                        prevSampleForDiff = monoOut
                        val mid = monoOut - lpState - high * 0.5
                        lowSumSq += lpState * lpState
                        midSumSq += mid * mid
                        highSumSq += high * high
                        decimatedSamples++
                    }
                    f++
                }
                framesProcessed += blockCount
            }
        }

        if (computeWaveform && decimatedSamples > 0) {
            lastBufferComputedWaveform = true
            val invSamples = 1.0 / decimatedSamples.toDouble()
            val rms = sqrt(sumSq * invSamples).toFloat().coerceIn(0f, 1f)
            val lowEnergy = (sqrt(lowSumSq * invSamples) * 2.6).toFloat().coerceIn(0f, 1f)
            val midEnergy = (sqrt(midSumSq * invSamples) * 3.0).toFloat().coerceIn(0f, 1f)
            val highEnergy = (sqrt(highSumSq * invSamples) * 2.4).toFloat().coerceIn(0f, 1f)
            updateWaveformBars(rms, lowEnergy, midEnergy, highEnergy, totalFrames)
        }

        outputBuffer.flip()
    }

    private fun softClip(sample: Double): Double {
        return when {
            sample > 0.92 -> 0.92 + 0.08 * tanh((sample - 0.92) / 0.08)
            sample < -0.92 -> -0.92 + 0.08 * tanh((sample + 0.92) / 0.08)
            else -> sample
        }
    }

    private fun updateWaveformBars(
        rms: Float,
        low: Float,
        mid: Float,
        high: Float,
        frames: Int
    ) {
        wavePhase += frames.toDouble() / sampleRateHz.toDouble() * 8.5
        val count = smoothedWaveBars.size
        val center = (count - 1) / 2f
        val invCountMinusOne = 1f / (count - 1).toFloat()

        var i = 0
        while (i < count) {
            val normPos = i * invCountMinusOne
            val distFromCenter = abs(i - center) / center
            val envelope = (1.0f - 0.62f * distFromCenter * distFromCenter).coerceIn(0.22f, 1f)

            val bandBlend = when {
                distFromCenter < 0.33f -> low * 0.65f + mid * 0.35f
                distFromCenter < 0.68f -> mid * 0.60f + high * 0.25f + low * 0.15f
                else -> high * 0.70f + mid * 0.30f
            }

            val harmonicRipple = (0.72 + 0.28 * sin(wavePhase + i * 0.65) * cos(wavePhase * 0.43 - normPos * PI)).toFloat()
            val target = (0.12f + (bandBlend * 0.75f + rms * 0.55f) * envelope * harmonicRipple).coerceIn(0.10f, 1.0f)
            val prev = smoothedWaveBars[i]
            smoothedWaveBars[i] = if (target > prev) prev * 0.42f + target * 0.58f else prev * 0.76f + target * 0.24f
            i++
        }

        StudioDspBridge.publishWaveformBars(smoothedWaveBars, rms)
    }
}

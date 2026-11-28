package com.example.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/**
 * Shared same-process singleton bridge connecting EqualizerViewModel, draw-phase
 * waveform visualizers, and TwelveBandDspProcessor directly in memory without
 * routing high-frequency fader/knob drags over MediaSessionService IPC.
 *
 * Audio-thread guarantees:
 * - Zero Float boxing (AtomicInteger bit-packed floats).
 * - Zero FloatArray allocations per audio buffer (preallocated ping-pong buffers).
 * - Lock-free [isWaveformAnalysisActive] flag so DSP skips RMS/3-band waveform math completely
 *   when the app is backgrounded, the screen is off, Reduce Effects is on, or no waveform is visible.
 */
object StudioDspBridge {
    const val WAVEFORM_BAR_COUNT = 28

    private val snapshotRef = AtomicReference(DspParameterSnapshot())
    private val replayGainDbBits = AtomicInteger(java.lang.Float.floatToRawIntBits(0f))
    private val sampleRateRef = AtomicInteger(44100)
    private val peakRmsBits = AtomicInteger(java.lang.Float.floatToRawIntBits(0f))

    // Waveform analysis gating state (updated from UI/Service; read lock-free on audio thread)
    private val appForegroundFlag = AtomicBoolean(true)
    private val screenInteractiveFlag = AtomicBoolean(true)
    private val reduceEffectsFlag = AtomicBoolean(false)
    private val canvasTrackingEnabledFlag = AtomicBoolean(false)
    private val visibleWaveformCanvases = AtomicInteger(0)
    private val waveformAnalysisActiveFlag = AtomicBoolean(true)

    private val _hasVisibleWaveform = MutableStateFlow(false)
    val hasVisibleWaveform: StateFlow<Boolean> = _hasVisibleWaveform.asStateFlow()

    // Double-buffered waveform arrays eliminate per-buffer FloatArray allocations on the audio thread
    private val waveformBuffers = arrayOf(
        FloatArray(WAVEFORM_BAR_COUNT) { idleBarHeight(it, WAVEFORM_BAR_COUNT) },
        FloatArray(WAVEFORM_BAR_COUNT) { idleBarHeight(it, WAVEFORM_BAR_COUNT) }
    )
    private val activeWaveformIdx = AtomicInteger(0)

    private fun recomputeWaveformActive() {
        val visibleCount = visibleWaveformCanvases.get()
        val canvasRequirementMet = !canvasTrackingEnabledFlag.get() || visibleCount > 0
        val active = appForegroundFlag.get() &&
            screenInteractiveFlag.get() &&
            !reduceEffectsFlag.get() &&
            canvasRequirementMet
        waveformAnalysisActiveFlag.set(active)
        _hasVisibleWaveform.value = visibleCount > 0
    }

    /**
     * Lock-free audio-thread check: true ONLY when foregrounded, screen is on,
     * Reduce Effects is off, and at least one waveform canvas is currently visible.
     */
    fun isWaveformAnalysisActive(): Boolean = waveformAnalysisActiveFlag.get()

    fun setAppForeground(foreground: Boolean) {
        appForegroundFlag.set(foreground)
        recomputeWaveformActive()
    }

    fun setScreenInteractive(interactive: Boolean) {
        screenInteractiveFlag.set(interactive)
        recomputeWaveformActive()
    }

    fun setReduceEffects(reduceEffects: Boolean) {
        reduceEffectsFlag.set(reduceEffects)
        recomputeWaveformActive()
    }

    fun enableCanvasVisibilityTracking() {
        canvasTrackingEnabledFlag.set(true)
        recomputeWaveformActive()
    }

    fun registerWaveformCanvas() {
        visibleWaveformCanvases.incrementAndGet()
        recomputeWaveformActive()
    }

    fun unregisterWaveformCanvas() {
        visibleWaveformCanvases.updateAndGet { current -> (current - 1).coerceAtLeast(0) }
        recomputeWaveformActive()
    }

    internal fun resetWaveformGatingForTest(active: Boolean = true) {
        appForegroundFlag.set(active)
        screenInteractiveFlag.set(true)
        reduceEffectsFlag.set(false)
        canvasTrackingEnabledFlag.set(false)
        visibleWaveformCanvases.set(0)
        recomputeWaveformActive()
    }

    fun currentSnapshot(): DspParameterSnapshot = snapshotRef.get()

    fun publishSnapshot(snapshot: DspParameterSnapshot) {
        snapshotRef.set(snapshot)
    }

    fun currentReplayGainDb(): Float = java.lang.Float.intBitsToFloat(replayGainDbBits.get())

    fun currentReplayGainDbBits(): Int = replayGainDbBits.get()

    fun publishReplayGainDb(gainDb: Float) {
        val safe = if (gainDb.isFinite()) gainDb.coerceIn(-24f, 24f) else 0f
        replayGainDbBits.set(java.lang.Float.floatToRawIntBits(safe))
    }

    fun currentSampleRateHz(): Int = sampleRateRef.get()

    fun updateSampleRate(sampleRateHz: Int) {
        if (sampleRateHz > 0) {
            sampleRateRef.set(sampleRateHz)
        }
    }

    fun maxSafeParametricFrequencyHz(): Float {
        return (sampleRateRef.get() * 0.45f).coerceIn(8000f, 20000f)
    }

    /**
     * Read strictly inside Compose's draw phase (Canvas / drawBehind) so
     * waveform animation never triggers Compose recompositions.
     */
    fun latestWaveformBars(): FloatArray = waveformBuffers[activeWaveformIdx.get()]

    fun latestPeakRms(): Float = java.lang.Float.intBitsToFloat(peakRmsBits.get())

    /**
     * Zero-allocation publication from the audio thread into the inactive ping-pong buffer.
     */
    fun publishWaveformBars(source: FloatArray, peakRms: Float) {
        val nextIdx = activeWaveformIdx.get() xor 1
        val dst = waveformBuffers[nextIdx]
        val count = minOf(source.size, dst.size)
        var i = 0
        while (i < count) {
            dst[i] = source[i]
            i++
        }
        activeWaveformIdx.set(nextIdx)
        val clampedRms = peakRms.coerceIn(0f, 1f)
        peakRmsBits.set(java.lang.Float.floatToRawIntBits(clampedRms))
    }

    fun decayWaveformWhenPaused(): Boolean {
        val curIdx = activeWaveformIdx.get()
        val current = waveformBuffers[curIdx]
        val nextIdx = curIdx xor 1
        val next = waveformBuffers[nextIdx]
        var anyAboveIdle = false
        val size = current.size
        var i = 0
        while (i < size) {
            val idleTarget = idleBarHeight(i, size)
            val updated = current[i] * 0.86f + idleTarget * 0.14f
            if (abs(updated - idleTarget) > 0.005f) anyAboveIdle = true
            next[i] = updated
            i++
        }
        if (anyAboveIdle) {
            activeWaveformIdx.set(nextIdx)
            val decayedRms = latestPeakRms() * 0.85f
            peakRmsBits.set(java.lang.Float.floatToRawIntBits(decayedRms))
        }
        return anyAboveIdle
    }

    fun idleBarHeight(index: Int, count: Int): Float {
        val center = (count - 1) / 2f
        val normDist = abs(index - center) / center.coerceAtLeast(1f)
        val bell = (1f - normDist * normDist).coerceIn(0.15f, 1f)
        val pattern = when (index % 4) {
            0 -> 0.55f
            1 -> 0.92f
            2 -> 0.68f
            else -> 0.80f
        }
        return (0.14f + 0.34f * bell * pattern).coerceIn(0.10f, 0.60f)
    }
}

package com.example.audio

import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Single authoritative volume controller for ExoPlayer / MediaController.
 *
 * Consolidates pause/resume 150ms anti-click ramps, crossfade-in, crossfade-out,
 * and sleep-timer fade-out on the main dispatcher with atomic cancellation so
 * overlapping fades never fight over [Player.setVolume] or leak coroutines.
 */
class PlayerVolumeController(
    private val scope: CoroutineScope
) {
    private var activeRampJob: Job? = null
    private var discreteGain: Float = 1f
    private var crossfadeOutGain: Float = 1f
    private var sleepFadeGain: Float = 1f
    private var lastAppliedVolume: Float = -1f

    private fun applyEffectiveVolume(player: Player) {
        val effective = (discreteGain * crossfadeOutGain * sleepFadeGain).coerceIn(0f, 1f)
        if (kotlin.math.abs(effective - lastAppliedVolume) >= 0.002f || effective == 0f || effective == 1f) {
            player.volume = effective
            lastAppliedVolume = effective
        }
    }

    fun setCrossfadeOutGain(player: Player, gain: Float) {
        val clamped = gain.coerceIn(0f, 1f)
        if (kotlin.math.abs(clamped - crossfadeOutGain) < 0.002f) return
        crossfadeOutGain = clamped
        applyEffectiveVolume(player)
    }

    fun setSleepFadeGain(player: Player, gain: Float) {
        val clamped = gain.coerceIn(0f, 1f)
        if (kotlin.math.abs(clamped - sleepFadeGain) < 0.002f) return
        sleepFadeGain = clamped
        applyEffectiveVolume(player)
    }

    fun clearContinuousFades(player: Player?) {
        crossfadeOutGain = 1f
        sleepFadeGain = 1f
        if (player != null) {
            applyEffectiveVolume(player)
        }
    }

    fun resetImmediate(player: Player?) {
        activeRampJob?.cancel()
        activeRampJob = null
        discreteGain = 1f
        crossfadeOutGain = 1f
        sleepFadeGain = 1f
        if (player != null) {
            player.volume = 1f
            lastAppliedVolume = 1f
        } else {
            lastAppliedVolume = -1f
        }
    }

    fun cancelRamp() {
        activeRampJob?.cancel()
        activeRampJob = null
    }

    /**
     * Cancels any active discrete ramp and smoothly transitions [discreteGain] to [targetGain]
     * over [durationMs] on [Dispatchers.Main.immediate].
     */
    fun rampDiscreteGain(
        player: Player,
        fromGain: Float? = null,
        targetGain: Float,
        durationMs: Long,
        onComplete: (() -> Unit)? = null
    ) {
        activeRampJob?.cancel()
        val end = targetGain.coerceIn(0f, 1f)
        if (fromGain != null) {
            discreteGain = fromGain.coerceIn(0f, 1f)
            applyEffectiveVolume(player)
        }
        val start = discreteGain

        if (durationMs <= 16L || kotlin.math.abs(end - start) < 0.004f) {
            discreteGain = end
            applyEffectiveVolume(player)
            onComplete?.invoke()
            return
        }

        activeRampJob = scope.launch(Dispatchers.Main.immediate) {
            val steps = (durationMs / 16L).toInt().coerceIn(4, 90)
            val stepMs = (durationMs / steps).coerceAtLeast(10L)
            for (step in 1..steps) {
                if (!isActive) return@launch
                val t = step.toFloat() / steps.toFloat()
                discreteGain = start + (end - start) * t
                applyEffectiveVolume(player)
                if (step < steps) delay(stepMs)
            }
            discreteGain = end
            applyEffectiveVolume(player)
            onComplete?.invoke()
        }
    }
}

package com.example

import com.example.audio.BiquadMath
import com.example.audio.BuiltInPresets
import com.example.audio.DEFAULT_EQ_FREQUENCIES
import com.example.audio.DspParameterSnapshot
import com.example.audio.StudioDspBridge
import com.example.audio.TwelveBandDspProcessor
import com.example.audio.bandsFromGains
import com.example.audio.decodeBandsPayload
import com.example.audio.encodeBandsPayload
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

class TwelveBandDspTest {

    @Test
    fun twentyKhzBandRemainsStrictlyStableAt44100Hz() {
        val coeffs = BiquadMath.designBandFilter(
            freqHz = 20000.0,
            gainDb = 15.0,
            qFactor = 4.0,
            sampleRate = 44100
        )
        assertFalse(coeffs.b0.isNaN() || coeffs.b0.isInfinite())
        assertFalse(coeffs.a1.isNaN() || coeffs.a1.isInfinite())
        assertFalse(coeffs.a2.isNaN() || coeffs.a2.isInfinite())
        // Pole stability for biquad: |a2| < 1 and |a1| < 1 + a2
        assertTrue(kotlin.math.abs(coeffs.a2) < 1.0)
        assertTrue(kotlin.math.abs(coeffs.a1) < 1.0 + coeffs.a2)
    }

    @Test
    fun dspProcessorHandlesBothPcm16BitAndPcmFloatWithoutNan() {
        val boostSnapshot = DspParameterSnapshot(
            eqEnabled = true,
            bands = bandsFromGains(listOf(12f, 8f, 4f, 0f, -3f, 2f, 4f, 6f, 8f, 10f, 12f, 15f)),
            bassBoost = 0.8f,
            treble = 0.9f,
            preAmpDb = 6f,
            stereoWidth = 1.6f,
            revision = 42L
        )
        StudioDspBridge.publishSnapshot(boostSnapshot)

        val processor = TwelveBandDspProcessor()

        // 1. Test 16-bit PCM at 44.1 kHz
        val fmt16 = AudioProcessor.AudioFormat(44100, 2, C.ENCODING_PCM_16BIT)
        val outFmt16 = processor.configure(fmt16)
        assertEquals(C.ENCODING_PCM_16BIT, outFmt16.encoding)
        processor.flush()

        val frames = 512
        val in16 = ByteBuffer.allocateDirect(frames * 2 * 2).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val s = (sin(2.0 * PI * 440.0 * i / 44100.0) * 16000.0).toInt().toShort()
            in16.putShort(s)
            in16.putShort(s)
        }
        in16.flip()
        processor.queueInput(in16)
        val out16 = processor.output
        assertEquals(frames * 2 * 2, out16.remaining())

        // 2. Reconfigure to 32-bit Float PCM at 48 kHz
        val fmtFloat = AudioProcessor.AudioFormat(48000, 2, C.ENCODING_PCM_FLOAT)
        val outFmtFloat = processor.configure(fmtFloat)
        assertEquals(C.ENCODING_PCM_FLOAT, outFmtFloat.encoding)
        assertEquals(48000, StudioDspBridge.currentSampleRateHz())
        processor.flush()

        val inFloat = ByteBuffer.allocateDirect(frames * 2 * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            val s = (sin(2.0 * PI * 1000.0 * i / 48000.0) * 0.5).toFloat()
            inFloat.putFloat(s)
            inFloat.putFloat(s)
        }
        inFloat.flip()
        processor.queueInput(inFloat)
        val outFloat = processor.output
        assertEquals(frames * 2 * 4, outFloat.remaining())
        while (outFloat.hasRemaining()) {
            val sample = outFloat.float
            assertFalse("DSP output produced NaN", sample.isNaN())
            assertFalse("DSP output produced Infinity", sample.isInfinite())
            assertTrue("Soft-clipper kept sample bounded", sample in -1.05f..1.05f)
        }
    }

    @Test
    fun bandsPayloadEncodeDecodeRoundTripPreservesAllTwelveBands() {
        val original = BuiltInPresets.ALL.first { it.id == BuiltInPresets.AUDIOPHILE_ID }
        val bands = bandsFromGains(original.gainsDb).mapIndexed { i, b ->
            if (i == 5) b.copy(frequencyHz = 1320f, qFactor = 2.75f) else b
        }
        val decoded = decodeBandsPayload(encodeBandsPayload(bands))
        assertEquals(12, decoded.size)
        assertEquals(1320f, decoded[5].frequencyHz, 0.01f)
        assertEquals(2.75f, decoded[5].qFactor, 0.01f)
        assertEquals(DEFAULT_EQ_FREQUENCIES[0], decoded[0].frequencyHz, 0.01f)
    }

    @Test
    fun flatEqSkipsBiquadsWhileKeepingSoftClipLimiterActive() {
        StudioDspBridge.resetWaveformGatingForTest(active = true)
        StudioDspBridge.publishReplayGainDb(0f)
        val flatSnapshot = DspParameterSnapshot(
            eqEnabled = true,
            bands = bandsFromGains(List(12) { 0f }),
            bassBoost = 0f,
            treble = 1f / 3f, // 0 dB treble shelf (1/3 * 18 - 6 = 0 dB)
            preAmpDb = 0f,
            stereoWidth = 1f,
            revision = 101L
        )
        StudioDspBridge.publishSnapshot(flatSnapshot)

        val processor = TwelveBandDspProcessor()
        processor.configure(AudioProcessor.AudioFormat(48000, 2, C.ENCODING_PCM_FLOAT))
        processor.flush()

        val frames = 128
        val input = ByteBuffer.allocateDirect(frames * 2 * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            // Hot input exceeding 0.92 soft-clip threshold
            input.putFloat(1.5f)
            input.putFloat(-1.5f)
        }
        input.flip()

        processor.queueInput(input)
        val out = processor.output
        assertTrue("Flat EQ with 0dB shelves/preamp/RG should skip biquad stages", processor.lastBufferSkippedBiquads)
        assertEquals(frames * 2 * 4, out.remaining())
        while (out.hasRemaining()) {
            val sample = out.float
            assertTrue("Limiter must still clamp hot peaks below 1.0 even on flat bypass", sample in -1.0f..1.0f)
            assertTrue("Soft clip should preserve hot signal energy above 0.92", kotlin.math.abs(sample) > 0.92f)
        }
    }

    @Test
    fun waveformComputationStopsWhenAppBackgroundedOrScreenOff() {
        StudioDspBridge.resetWaveformGatingForTest(active = true)
        StudioDspBridge.setAppForeground(false)
        assertFalse(StudioDspBridge.isWaveformAnalysisActive())

        val flatSnapshot = DspParameterSnapshot(
            eqEnabled = true,
            bands = bandsFromGains(List(12) { 0f }),
            bassBoost = 0f,
            treble = 1f / 3f,
            preAmpDb = 0f,
            stereoWidth = 1f,
            revision = 102L
        )
        StudioDspBridge.publishSnapshot(flatSnapshot)

        val processor = TwelveBandDspProcessor()
        processor.configure(AudioProcessor.AudioFormat(48000, 2, C.ENCODING_PCM_FLOAT))
        processor.flush()

        val frames = 128
        val input = ByteBuffer.allocateDirect(frames * 2 * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames) {
            input.putFloat(0.6f)
            input.putFloat(0.6f)
        }
        input.flip()
        processor.queueInput(input)
        assertFalse("DSP must skip waveform/RMS math when backgrounded", processor.lastBufferComputedWaveform)

        // Re-enable foreground + verify screen-off still gates it off
        StudioDspBridge.setAppForeground(true)
        StudioDspBridge.setScreenInteractive(false)
        assertFalse(StudioDspBridge.isWaveformAnalysisActive())

        // Re-enable screen + verify waveform analysis resumes
        StudioDspBridge.setScreenInteractive(true)
        assertTrue(StudioDspBridge.isWaveformAnalysisActive())
        input.rewind()
        processor.queueInput(input)
        assertTrue("DSP should resume waveform computation when foreground + screen on", processor.lastBufferComputedWaveform)

        StudioDspBridge.resetWaveformGatingForTest(active = true)
    }
}

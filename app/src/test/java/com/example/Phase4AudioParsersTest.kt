package com.example

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import com.example.audio.AutoEqParser
import com.example.audio.DspParameterSnapshot
import com.example.audio.ReplayGainEngine
import com.example.audio.ReplayGainMode
import com.example.audio.StudioDspBridge
import com.example.audio.TwelveBandDspProcessor
import com.example.audio.defaultFlatBands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import kotlin.math.abs

class Phase4AudioParsersTest {

    // --- ReplayGain Tests ---

    @Test
    fun replayGain_dbToLinear_matchesReferenceValues() {
        assertEquals(1.0, ReplayGainEngine.dbToLinear(0f), 1e-6)
        assertEquals(0.501187, ReplayGainEngine.dbToLinear(-6f), 1e-4)
        assertEquals(1.995262, ReplayGainEngine.dbToLinear(6f), 1e-4)
        assertEquals(0.251188, ReplayGainEngine.dbToLinear(-12f), 1e-4)
    }

    @Test
    fun replayGain_parseGainDbValue_handlesUnitsAndWhitespace() {
        assertEquals(-6.24f, ReplayGainEngine.parseGainDbValue("  -6.24 dB  ")!!, 1e-4f)
        assertEquals(1.5f, ReplayGainEngine.parseGainDbValue("+1.5dB")!!, 1e-4f)
        assertEquals(-3.0f, ReplayGainEngine.parseGainDbValue("-3.0")!!, 1e-4f)
        assertNull(ReplayGainEngine.parseGainDbValue("invalid"))
    }

    @Test
    fun replayGain_parsesId3v2TxxxTrackAndAlbumGain() {
        val frame1 = buildId3TxxxFrame("REPLAYGAIN_TRACK_GAIN", "-7.45 dB")
        val frame2 = buildId3TxxxFrame("REPLAYGAIN_ALBUM_GAIN", "-5.10 dB")
        val payload = frame1 + frame2
        val header = ByteArray(10)
        header[0] = 'I'.code.toByte()
        header[1] = 'D'.code.toByte()
        header[2] = '3'.code.toByte()
        header[3] = 3 // ID3v2.3
        header[6] = ((payload.size shr 21) and 0x7F).toByte()
        header[7] = ((payload.size shr 14) and 0x7F).toByte()
        header[8] = ((payload.size shr 7) and 0x7F).toByte()
        header[9] = (payload.size and 0x7F).toByte()

        val tags = ReplayGainEngine.extractFromBytes(header + payload)
        assertEquals(-7.45f, tags.trackGainDb!!, 1e-3f)
        assertEquals(-5.10f, tags.albumGainDb!!, 1e-3f)
        assertEquals(0f, tags.resolveGainDb(ReplayGainMode.OFF), 1e-4f)
        assertEquals(-7.45f, tags.resolveGainDb(ReplayGainMode.TRACK), 1e-3f)
        assertEquals(-5.10f, tags.resolveGainDb(ReplayGainMode.ALBUM), 1e-3f)
    }

    @Test
    fun replayGain_parsesFlacVorbisComments() {
        val flacBytes = buildFlacWithVorbisComments(
            listOf(
                "TITLE=Test Track",
                "REPLAYGAIN_TRACK_GAIN=-4.80 dB",
                "REPLAYGAIN_ALBUM_GAIN=-3.25 dB"
            )
        )
        val tags = ReplayGainEngine.extractFromBytes(flacBytes)
        assertEquals(-4.80f, tags.trackGainDb!!, 1e-3f)
        assertEquals(-3.25f, tags.albumGainDb!!, 1e-3f)
    }

    @Test
    fun replayGain_insideDspPreAmp_staysBoundedBySoftClipLimiter() {
        StudioDspBridge.publishSnapshot(
            DspParameterSnapshot(
                eqEnabled = true,
                bands = defaultFlatBands(),
                bassBoost = 0f,
                treble = 0.3333f,
                preAmpDb = 6f,
                stereoWidth = 1f
            )
        )
        StudioDspBridge.publishReplayGainDb(12f) // Extreme +18dB combined gain -> limiter MUST prevent clipping

        val dsp = TwelveBandDspProcessor()
        dsp.configure(AudioFormat(44100, 2, C.ENCODING_PCM_FLOAT))
        dsp.flush()

        val frames = 256
        val input = ByteBuffer.allocateDirect(frames * 2 * 4).order(ByteOrder.nativeOrder())
        for (i in 0 until frames * 2) {
            input.putFloat(0.75f)
        }
        input.flip()
        dsp.queueInput(input)
        val out = dsp.output
        assertTrue(out.remaining() == frames * 2 * 4)
        while (out.hasRemaining()) {
            val sample = out.float
            assertTrue("Sample must be finite", sample.isFinite())
            assertTrue("Limiter must keep sample <= 1.0f, got $sample", abs(sample) <= 1.0f)
        }
        StudioDspBridge.publishReplayGainDb(0f)
    }

    // --- AutoEq ParametricEQ.txt Parser Tests ---

    @Test
    fun autoEqParser_parsesStandardPeakingShelvesPreampAndIgnoresOff() {
        val text = """
            # AutoEq ParametricEQ
            Preamp:   -6.2   dB
            Filter 1:  ON   LSC   Fc   105 Hz  Gain  4.8 dB  Q  0.71
            Filter 2:  ON   PK    Fc   250 Hz  Gain -2.5 dB  Q  0.70
            Filter 3:  OFF  PK    Fc   500 Hz  Gain  9.5 dB  Q  2.00
            Filter 4:  ON   PK    Fc  3200 Hz  Gain  3.1 dB  Q  1.85
            Filter 5:  ON   HSC   Fc 10000 Hz  Gain -2.4 dB  Q  0.71
        """.trimIndent()

        val result = AutoEqParser.parse(text, "Sennheiser_HD650_ParametricEQ.txt")
        assertNotNull(result)
        val r = result!!
        assertEquals("Sennheiser HD650", r.presetName)
        assertEquals(-6.2f, r.preAmpDb, 1e-3f)
        assertEquals(4, r.activeFilterCount)
        assertEquals(1, r.skippedOffCount)
        assertEquals(12, r.bands.size)

        // Low shelf (+4.8 dB on 0..+12 dB scale -> 0.40)
        assertEquals(4.8f / 12f, r.bassBoost, 1e-3f)
        // High shelf (-2.4 dB on -6..+12 dB scale -> (-2.4 + 6) / 18 = 0.20)
        assertEquals(0.20f, r.treble, 1e-3f)

        // Verify ON PK filters present & OFF 500 Hz +9.5 dB filter NOT present
        assertTrue(r.bands.any { abs(it.frequencyHz - 250f) < 1f && abs(it.gainDb - (-2.5f)) < 0.01f && abs(it.qFactor - 0.70f) < 0.01f })
        assertTrue(r.bands.any { abs(it.frequencyHz - 3200f) < 1f && abs(it.gainDb - 3.1f) < 0.01f && abs(it.qFactor - 1.85f) < 0.01f })
        assertTrue(r.bands.none { abs(it.gainDb - 9.5f) < 0.01f })
    }

    @Test
    fun autoEqParser_handlesUnusualSpacingAndCasingAndReturnsNullForGarbage() {
        val weird = "  preamp:-3.5dB\n\tfilter   10 :  on   pk   fc 1000hz  gain +2.25db   q  1.5  "
        val res = AutoEqParser.parse(weird, "My IEM.txt")
        assertNotNull(res)
        assertEquals(-3.5f, res!!.preAmpDb, 1e-3f)
        assertEquals("My IEM", res.presetName)
        assertTrue(res.bands.any { abs(it.frequencyHz - 1000f) < 1f && abs(it.gainDb - 2.25f) < 0.01f })

        assertNull(AutoEqParser.parse("Not an AutoEq file at all", "random.txt"))
    }

    // --- Helpers ---

    private fun buildId3TxxxFrame(description: String, value: String): ByteArray {
        val descBytes = description.toByteArray(StandardCharsets.UTF_8)
        val valBytes = value.toByteArray(StandardCharsets.UTF_8)
        val bodySize = 1 + descBytes.size + 1 + valBytes.size
        val out = ByteArrayOutputStream()
        out.write("TXXX".toByteArray(StandardCharsets.ISO_8859_1))
        out.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(bodySize).array())
        out.write(byteArrayOf(0, 0)) // flags
        out.write(3) // UTF-8 encoding
        out.write(descBytes)
        out.write(0)
        out.write(valBytes)
        return out.toByteArray()
    }

    private fun buildFlacWithVorbisComments(comments: List<String>): ByteArray {
        val vendor = "KS-Test".toByteArray(StandardCharsets.UTF_8)
        val body = ByteArrayOutputStream()
        body.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(vendor.size).array())
        body.write(vendor)
        body.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(comments.size).array())
        for (c in comments) {
            val bytes = c.toByteArray(StandardCharsets.UTF_8)
            body.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(bytes.size).array())
            body.write(bytes)
        }
        val bodyBytes = body.toByteArray()
        val out = ByteArrayOutputStream()
        out.write("fLaC".toByteArray(StandardCharsets.ISO_8859_1))
        out.write(0x84) // last block + type 4 (VORBIS_COMMENT)
        out.write((bodyBytes.size shr 16) and 0xFF)
        out.write((bodyBytes.size shr 8) and 0xFF)
        out.write(bodyBytes.size and 0xFF)
        out.write(bodyBytes)
        return out.toByteArray()
    }
}

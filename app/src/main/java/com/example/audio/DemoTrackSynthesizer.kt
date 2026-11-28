package com.example.audio

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

data class DemoTrackSpec(
    val key: String,
    val fileName: String,
    val title: String,
    val artist: String,
    val album: String,
    val genre: String,
    val durationMs: Long,
    val artworkResName: String
)

/**
 * Generates 4 seamlessly loopable 20-second 44.1kHz 16-bit stereo WAV studio tracks (~3.5MB each)
 * asynchronously on Dispatchers.Default so cold start stays instantaneous while giving immediate,
 * full-spectrum (31Hz sub-bass through 16kHz-20kHz air) audio for auditioning the 12-band EQ.
 */
class DemoTrackSynthesizer(private val context: Context) {

    companion object {
        private const val SAMPLE_RATE = 44100
        private const val CHANNELS = 2
        private const val DURATION_SEC = 20
        private const val SYNTH_VERSION = "v2"

        val DEMO_SPECS: List<DemoTrackSpec> = listOf(
            DemoTrackSpec(
                key = "demo_echoes",
                fileName = "ks_echoes_in_silence_$SYNTH_VERSION.wav",
                title = "Echoes in Silence",
                artist = "Kaelen Voss",
                album = "Nocturnal Glass",
                genre = "Ethereal Synthwave",
                durationMs = DURATION_SEC * 1000L,
                artworkResName = "img_art_echoes"
            ),
            DemoTrackSpec(
                key = "demo_subterranean",
                fileName = "ks_subterranean_pulse_$SYNTH_VERSION.wav",
                title = "Subterranean Pulse",
                artist = "Nyx & Meridian",
                album = "Low Frequency Architecture",
                genre = "Deep Sub-Bass Electronic",
                durationMs = DURATION_SEC * 1000L,
                artworkResName = "img_art_subterranean"
            ),
            DemoTrackSpec(
                key = "demo_velvet_brass",
                fileName = "ks_velvet_brass_$SYNTH_VERSION.wav",
                title = "Velvet Brass Sessions",
                artist = "The Midnight Quartet",
                album = "Studio B — Late Take",
                genre = "Warm Acoustic Jazz",
                durationMs = DURATION_SEC * 1000L,
                artworkResName = "img_art_velvet_brass"
            ),
            DemoTrackSpec(
                key = "demo_nocturne",
                fileName = "ks_nocturne_in_glass_$SYNTH_VERSION.wav",
                title = "Nocturne in Glass",
                artist = "Elena Sorokina Ensemble",
                album = "Chamber Refractions",
                genre = "Orchestral Chamber",
                durationMs = DURATION_SEC * 1000L,
                artworkResName = "img_art_nocturne_strings"
            )
        )
    }

    private val demoDir: File by lazy {
        File(context.filesDir, "demo_tracks").apply { mkdirs() }
    }

    private val trackJobs = ConcurrentHashMap<String, CompletableDeferred<File>>()

    fun getTrackFile(spec: DemoTrackSpec): File = File(demoDir, spec.fileName)

    fun getTrackUri(spec: DemoTrackSpec): String = Uri.fromFile(getTrackFile(spec)).toString()

    fun startBackgroundSynthesis(scope: CoroutineScope) {
        scope.launch(Dispatchers.Default) {
            for (spec in DEMO_SPECS) {
                ensureTrackReady(spec.key)
            }
        }
    }

    suspend fun ensureTrackReady(key: String): File? {
        val spec = DEMO_SPECS.find { it.key == key } ?: return null
        val target = getTrackFile(spec)
        ensureSidecarLrcFile(spec, target)
        if (target.exists() && target.length() > 44) return target

        val existingDeferred = trackJobs[key]
        if (existingDeferred != null) {
            return existingDeferred.await()
        }

        val deferred = CompletableDeferred<File>()
        val prev = trackJobs.putIfAbsent(key, deferred)
        if (prev != null) {
            return prev.await()
        }

        return withContext(Dispatchers.Default) {
            try {
                if (!target.exists() || target.length() <= 44) {
                    val tempFile = File(demoDir, "${spec.fileName}.tmp")
                    synthesizeWavFile(spec, tempFile)
                    if (target.exists()) target.delete()
                    tempFile.renameTo(target)
                }
                ensureSidecarLrcFile(spec, target)
                deferred.complete(target)
                target
            } catch (t: Throwable) {
                deferred.completeExceptionally(t)
                trackJobs.remove(key)
                null
            }
        }
    }

    private fun ensureSidecarLrcFile(spec: DemoTrackSpec, wavFile: File) {
        val lrcFile = File(wavFile.parentFile, "${wavFile.nameWithoutExtension}.lrc")
        if (lrcFile.exists() && lrcFile.length() > 16) return
        val content = when (spec.key) {
            "demo_echoes" -> """
                [ti:Echoes in Silence]
                [ar:Kaelen Voss]
                [00:00.00]Glass horizon breathing low
                [00:02.50]Sub-bass drifting through the midnight air
                [00:05.00]Silver harmonics begin to glow
                [00:07.50]Echoes suspended everywhere
                [00:10.00]Wide stereo reflections bloom in blue
                [00:12.50]Crystalline arpeggios trace the room
                [00:15.00]Hold the silence while the high notes ring
                [00:17.50]Fading softly back into the dark
            """.trimIndent()
            "demo_subterranean" -> """
                [ti:Subterranean Pulse]
                [ar:Nyx & Meridian]
                [00:00.00]Thirty-six hertz beneath the concrete floor
                [00:02.50]Sidechain shadows breathing in the dark
                [00:05.00]Syncopated sparks cut through the haze
                [00:07.50]Hi-hat shimmer slicing past twelve-k
                [00:10.00]Subterranean rhythm locked in phase
                [00:12.50]Deep architecture rising through the room
                [00:15.00]Feel the low-end pressure hold the line
                [00:17.50]Cycle resets cleanly at the bar
            """.trimIndent()
            "demo_velvet_brass" -> """
                [ti:Velvet Brass Sessions]
                [ar:The Midnight Quartet]
                [00:00.00]Studio B — red recording light is on
                [00:02.50]Upright bass walks easy through D-minor nine
                [00:05.00]Warm Rhodes shimmer panning left and right
                [00:07.50]Brushed ride cymbal floating on the beat
                [00:10.00]Mellow brass leans softly into blue
                [00:12.50]Late-night reverb lingering in wood and air
                [00:15.00]Every overtone balanced in the mix
                [00:17.50]Hold the final chord until the tape loops round
            """.trimIndent()
            else -> """
                [ti:Nocturne in Glass]
                [ar:Elena Sorokina Ensemble]
                [00:00.00]Low cello bows across the quiet hall
                [00:02.50]Twin violins answer in stereo light
                [00:05.00]Glass harp refractions climbing through the mist
                [00:07.50]Warm amber wood beneath crystalline air
                [00:10.00]Chamber resonance swelling bar by bar
                [00:12.50]Delicate harmonics floating past ten-k
                [00:15.00]Strings hold steady in midnight stillness
                [00:17.50]Resolving softly back to the first breath
            """.trimIndent()
        }
        try {
            lrcFile.writeText(content, Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    private fun synthesizeWavFile(spec: DemoTrackSpec, outputFile: File) {
        val totalFrames = SAMPLE_RATE * DURATION_SEC
        val dataBytes = totalFrames * CHANNELS * 2
        val header = buildWavHeader(dataBytes, SAMPLE_RATE, CHANNELS, 16)

        val chunkFrames = 4096
        val byteBuf = ByteBuffer.allocate(chunkFrames * CHANNELS * 2).order(ByteOrder.LITTLE_ENDIAN)

        BufferedOutputStream(FileOutputStream(outputFile), 65536).use { out ->
            out.write(header)
            var frame = 0
            var noiseSeed = (spec.key.hashCode() * 2654435761L) or 1L

            while (frame < totalFrames) {
                val count = minOf(chunkFrames, totalFrames - frame)
                byteBuf.clear()

                for (i in 0 until count) {
                    val n = frame + i
                    val t = n.toDouble() / SAMPLE_RATE.toDouble()

                    // Fast deterministic LCG white noise for hi-hats, brushed snare, and upper air shimmer
                    noiseSeed = noiseSeed * 6364136223846793005L + 1442695040888963407L
                    val noise = (((noiseSeed ushr 33) and 0x7FFFFFFFL).toDouble() / 0x3FFFFFFFL.toDouble()) - 1.0

                    val (rawL, rawR) = when (spec.key) {
                        "demo_echoes" -> renderEchoes(t, noise)
                        "demo_subterranean" -> renderSubterranean(t, noise)
                        "demo_velvet_brass" -> renderVelvetBrass(t, noise)
                        else -> renderNocturne(t, noise)
                    }

                    // Seamless 20ms loop boundary cross-fade envelope
                    val fadeFrames = (SAMPLE_RATE * 0.020).toInt()
                    val loopEnv = when {
                        n < fadeFrames -> n.toDouble() / fadeFrames
                        n > totalFrames - fadeFrames -> (totalFrames - n).toDouble() / fadeFrames
                        else -> 1.0
                    }

                    val outL = tanh(rawL * loopEnv * 0.85)
                    val outR = tanh(rawR * loopEnv * 0.85)

                    byteBuf.putShort((outL * 32767.0).toInt().coerceIn(-32768, 32767).toShort())
                    byteBuf.putShort((outR * 32767.0).toInt().coerceIn(-32768, 32767).toShort())
                }

                out.write(byteBuf.array(), 0, count * CHANNELS * 2)
                frame += count
            }
            out.flush()
        }
    }

    /**
     * Track 1: Echoes in Silence — 120 BPM Ethereal Synthwave / Ambient
     * Rich sub foundation (49–65Hz), wide stereo supersaw glass pads, crystalline bell arpeggios, silky top shimmer.
     */
    private fun renderEchoes(t: Double, noise: Double): Pair<Double, Double> {
        val beatDur = 0.5 // 120 BPM -> 40 beats in 20s (exact 10 bars -> seamless loop)
        val beatPos = (t % beatDur) / beatDur
        val barIdx = ((t / 2.5).toInt()) % 4 // 4 chords across 10s, loops twice cleanly in 20s

        val roots = doubleArrayOf(55.0, 43.65, 65.41, 49.0) // A1, F1, C2, G1
        val thirds = doubleArrayOf(261.63, 220.0, 329.63, 246.94)
        val fifths = doubleArrayOf(329.63, 261.63, 392.0, 293.66)
        val sevenths = doubleArrayOf(392.0, 329.63, 493.88, 369.99)

        val root = roots[barIdx]
        val sub = sin(2.0 * PI * root * t) * 0.34 + sin(2.0 * PI * root * 2.0 * t) * 0.14

        // Lush detuned wide stereo pad
        val padL = (sin(2.0 * PI * thirds[barIdx] * 0.998 * t) +
            sin(2.0 * PI * fifths[barIdx] * 1.002 * t) +
            0.6 * sin(2.0 * PI * sevenths[barIdx] * 0.999 * t)) * 0.14
        val padR = (sin(2.0 * PI * thirds[barIdx] * 1.002 * t) +
            sin(2.0 * PI * fifths[barIdx] * 0.998 * t) +
            0.6 * sin(2.0 * PI * sevenths[barIdx] * 1.001 * t)) * 0.14

        // Crystalline 8th-note studio arpeggio panning gently L/R
        val eighthIdx = (t / 0.25).toInt()
        val eighthPos = (t % 0.25) / 0.25
        val arpNotes = doubleArrayOf(thirds[barIdx] * 2.0, fifths[barIdx] * 2.0, sevenths[barIdx] * 2.0, fifths[barIdx] * 4.0)
        val arpFreq = arpNotes[eighthIdx % 4]
        val arpEnv = exp(-eighthPos * 5.2) * (1.0 - exp(-eighthPos * 80.0))
        val arpSig = (sin(2.0 * PI * arpFreq * t) + 0.35 * sin(2.0 * PI * arpFreq * 2.0 * t)) * arpEnv * 0.20
        val pan = 0.5 + 0.38 * sin(t * 0.8)

        // Deep warm kick on beats + delicate glassy 16th shimmer
        val kickPitch = 48.0 + 105.0 * exp(-beatPos * 28.0)
        val kick = sin(2.0 * PI * kickPitch * (beatPos * beatDur)) * exp(-beatPos * 9.0) * 0.30
        val hatPos = (t % 0.125) / 0.125
        val hat = noise * exp(-hatPos * 24.0) * (if ((t / 0.125).toInt() % 2 == 1) 0.10 else 0.04) *
            sin(2.0 * PI * 9800.0 * t)

        val l = sub + kick + padL + arpSig * (1.0 - pan) + hat * 1.1
        val r = sub + kick + padR + arpSig * pan + hat * 0.9
        return Pair(l, r)
    }

    /**
     * Track 2: Subterranean Pulse — 120 BPM Deep Sub-Bass Electronic
     * Heavy 36–62Hz sub-bass, punchy club kick, syncopated mid-bass FM stabs, bright 12–16kHz hi-hats.
     */
    private fun renderSubterranean(t: Double, noise: Double): Pair<Double, Double> {
        val beatDur = 0.5
        val beatIdx = (t / beatDur).toInt()
        val beatPos = (t % beatDur) / beatDur
        val sixteenthIdx = (t / 0.125).toInt()
        val sixteenthPos = (t % 0.125) / 0.125

        // Deep 36.7Hz (D1) to 43.65Hz (F1) sub bassline
        val subFreq = when ((beatIdx / 4) % 4) {
            0 -> 36.71
            1 -> 43.65
            2 -> 49.00
            else -> 41.20
        }
        val sidechain = (1.0 - exp(-beatPos * 7.5)).coerceIn(0.15, 1.0)
        val sub = (sin(2.0 * PI * subFreq * t) * 0.42 + sin(2.0 * PI * subFreq * 2.0 * t) * 0.18) * sidechain

        // Tight sub-club kick
        val kickFreq = 42.0 + 140.0 * exp(-beatPos * 35.0)
        val kick = sin(2.0 * PI * kickFreq * (beatPos * beatDur)) * exp(-beatPos * 10.5) * 0.42

        // Stereo syncopated synth pluck (250Hz - 4kHz richness)
        val patternActive = (sixteenthIdx % 8) in setOf(0, 3, 5, 6)
        val pluckFreq = subFreq * (if (sixteenthIdx % 3 == 0) 6.0 else 8.0)
        val pluckEnv = if (patternActive) exp(-sixteenthPos * 7.5) else 0.0
        val fmMod = sin(2.0 * PI * pluckFreq * 2.0 * t) * 1.4 * pluckEnv
        val pluckL = sin(2.0 * PI * pluckFreq * 0.997 * t + fmMod) * pluckEnv * 0.22
        val pluckR = sin(2.0 * PI * pluckFreq * 1.003 * t + fmMod) * pluckEnv * 0.22

        // Crisp clap on beats 2 & 4 + bright metallic hi-hats (8kHz - 16kHz sparkle)
        val clap = if (beatIdx % 2 == 1) noise * exp(-beatPos * 18.0) * 0.20 else 0.0
        val hatAmp = if (sixteenthIdx % 4 == 2) 0.18 else 0.06
        val hat = noise * exp(-sixteenthPos * 28.0) * hatAmp * (0.6 + 0.4 * sin(2.0 * PI * 13200.0 * t))

        return Pair(
            sub + kick + pluckL + clap * 0.9 + hat * 1.15,
            sub + kick + pluckR + clap * 1.1 + hat * 0.85
        )
    }

    /**
     * Track 3: Velvet Brass Sessions — 96 BPM Warm Acoustic Jazz
     * Walking upright bass, warm Rhodes electric piano 9th chords, brushed ride cymbal, mellow brass melody.
     */
    private fun renderVelvetBrass(t: Double, noise: Double): Pair<Double, Double> {
        val beatDur = 0.625 // 96 BPM -> 32 beats = 20.0s exact loop!
        val beatIdx = (t / beatDur).toInt()
        val beatPos = (t % beatDur) / beatDur
        val barIdx = (beatIdx / 4) % 4

        // Walking upright bass (E1-B2 warm woody fundamentals)
        val walkingNotes = doubleArrayOf(
            73.42, 87.31, 98.00, 103.83,
            98.00, 110.00, 123.47, 116.54,
            65.41, 82.41, 98.00, 92.50,
            82.41, 98.00, 110.00, 87.31
        )
        val bassFreq = walkingNotes[beatIdx % walkingNotes.size]
        val bassEnv = exp(-beatPos * 3.8) * (1.0 - exp(-beatPos * 60.0))
        val uprightBass = (sin(2.0 * PI * bassFreq * t) * 0.34 +
            sin(2.0 * PI * bassFreq * 2.0 * t) * 0.14 +
            sin(2.0 * PI * bassFreq * 3.0 * t) * 0.05) * bassEnv

        // Warm Rhodes 9th chords with gentle stereo tremolo
        val chords = arrayOf(
            doubleArrayOf(293.66, 349.23, 440.00, 523.25, 659.25), // Dm9
            doubleArrayOf(246.94, 349.23, 440.00, 493.88, 659.25), // G13
            doubleArrayOf(261.63, 329.63, 392.00, 493.88, 587.33), // Cmaj9
            doubleArrayOf(220.00, 329.63, 392.00, 466.16, 587.33)  // A7b9
        )
        val chord = chords[barIdx]
        val barPos = (t % (beatDur * 4.0)) / (beatDur * 4.0)
        val rhodesEnv = exp(-barPos * 1.4) * (1.0 - exp(-barPos * 45.0))
        var rhodesSum = 0.0
        for (f in chord) {
            rhodesSum += sin(2.0 * PI * f * t) + 0.18 * sin(2.0 * PI * f * 2.0 * t) * exp(-barPos * 4.0)
        }
        rhodesSum *= rhodesEnv * 0.068
        val tremL = 0.78 + 0.22 * sin(2.0 * PI * 3.2 * t)
        val tremR = 0.78 + 0.22 * cos(2.0 * PI * 3.2 * t)

        // Mellow warm brass lead phrase
        val leadNotes = doubleArrayOf(587.33, 659.25, 783.99, 659.25, 523.25, 587.33, 493.88, 440.00)
        val leadIdx = (beatIdx / 2) % leadNotes.size
        val leadPos = (t % (beatDur * 2.0)) / (beatDur * 2.0)
        val leadFreq = leadNotes[leadIdx] * (1.0 + 0.004 * sin(2.0 * PI * 5.2 * t))
        val leadEnv = sin(PI * leadPos.coerceIn(0.0, 1.0)) * exp(-leadPos * 0.8)
        val brass = (sin(2.0 * PI * leadFreq * t) +
            0.45 * sin(2.0 * PI * leadFreq * 2.0 * t) +
            0.22 * sin(2.0 * PI * leadFreq * 3.0 * t)) * leadEnv * 0.13

        // Silky brushed ride cymbal (high frequencies)
        val brushPos = (t % (beatDur * 0.5)) / (beatDur * 0.5)
        val brush = noise * exp(-brushPos * 11.0) * 0.08 * (0.5 + 0.5 * sin(2.0 * PI * 11500.0 * t))

        return Pair(
            uprightBass + rhodesSum * tremL + brass * 0.75 + brush * 1.1,
            uprightBass + rhodesSum * tremR + brass * 1.15 + brush * 0.85
        )
    }

    /**
     * Track 4: Nocturne in Glass — 96 BPM Orchestral Chamber
     * Deep resonant cello, expressive stereo violin duet, crystalline harp/celesta high harmonics.
     */
    private fun renderNocturne(t: Double, noise: Double): Pair<Double, Double> {
        val barDur = 2.5 // 8 bars = 20.0s exact loop
        val barIdx = ((t / barDur).toInt()) % 4
        val barPos = (t % barDur) / barDur

        val celloNotes = doubleArrayOf(65.41, 73.42, 82.41, 55.00) // C2, D2, E2, A1
        val violin1 = doubleArrayOf(523.25, 587.33, 659.25, 493.88)
        val violin2 = doubleArrayOf(392.00, 440.00, 493.88, 329.63)

        val vib = 1.0 + 0.0055 * sin(2.0 * PI * 5.6 * t)
        val swell = sin(PI * barPos) * 0.8 + 0.2

        // Rich bowed cello (low + warm lower-mid harmonics)
        val cF = celloNotes[barIdx] * (1.0 + 0.002 * sin(2.0 * PI * 4.5 * t))
        val cello = (sin(2.0 * PI * cF * t) * 0.30 +
            sin(2.0 * PI * cF * 2.0 * t) * 0.18 +
            sin(2.0 * PI * cF * 3.0 * t) * 0.09 +
            sin(2.0 * PI * cF * 4.0 * t) * 0.04) * swell

        // Stereo bowed violin harmonies
        val v1F = violin1[barIdx] * vib
        val v2F = violin2[barIdx] * vib
        val v1 = (sin(2.0 * PI * v1F * t) + 0.4 * sin(2.0 * PI * v1F * 2.0 * t) + 0.2 * sin(2.0 * PI * v1F * 3.0 * t)) * swell * 0.13
        val v2 = (sin(2.0 * PI * v2F * t) + 0.35 * sin(2.0 * PI * v2F * 2.0 * t)) * swell * 0.13

        // Delicate high-octave celesta / glass harp arpeggios (2kHz - 14kHz clarity)
        val stepDur = 0.3125 // 64 steps in 20.0s exact
        val stepIdx = (t / stepDur).toInt()
        val stepPos = (t % stepDur) / stepDur
        val harpMults = doubleArrayOf(2.0, 3.0, 4.0, 6.0)
        val harpFreq = violin1[barIdx] * harpMults[stepIdx % harpMults.size]
        val harpEnv = exp(-stepPos * 6.5) * (1.0 - exp(-stepPos * 90.0))
        val harp = (sin(2.0 * PI * harpFreq * t) + 0.3 * sin(2.0 * PI * harpFreq * 2.0 * t)) * harpEnv * 0.14

        // Subtle concert hall bow air texture
        val bowAir = noise * 0.015 * swell

        return Pair(
            cello + v1 * 1.15 + v2 * 0.55 + harp * 0.65 + bowAir,
            cello + v1 * 0.55 + v2 * 1.15 + harp * 1.15 + bowAir
        )
    }

    private fun buildWavHeader(
        pcmDataSize: Int,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val chunkSize = 36 + pcmDataSize

        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(chunkSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM fmt chunk size
            putShort(1) // AudioFormat = 1 (PCM)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcmDataSize)
        }.array()
    }
}

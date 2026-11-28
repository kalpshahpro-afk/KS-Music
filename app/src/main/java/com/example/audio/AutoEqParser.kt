package com.example.audio

import kotlin.math.abs

data class AutoEqImportResult(
    val presetName: String,
    val bands: List<EqBand>,
    val preAmpDb: Float,
    val bassBoost: Float,
    val treble: Float,
    val activeFilterCount: Int,
    val skippedOffCount: Int
)

/**
 * Parses AutoEq / Equalizer APO "ParametricEQ.txt" files:
 *   Preamp: -6.2 dB
 *   Filter 1: ON PK Fc 105 Hz Gain -2.5 dB Q 0.70
 *   Filter 2: ON LSC Fc 105 Hz Gain 4.0 dB Q 0.71
 *   Filter 3: ON HSC Fc 10000 Hz Gain -1.8 dB Q 0.71
 *   Filter 4: OFF PK Fc 500 Hz Gain 2.0 dB Q 1.00
 *
 * Maps ON peaking (PK) filters onto the unified 12-band EqBand model,
 * maps LSC/LS low-shelf filters to Bass Boost and HSC/HS high-shelf filters to Treble,
 * and maps Preamp directly to preAmpDb.
 */
object AutoEqParser {

    private val PREAMP_REGEX = Regex(
        """^\s*Preamp\s*:\s*([+-]?\d+(?:\.\d+)?)\s*(?:dB)?\s*$""",
        RegexOption.IGNORE_CASE
    )

    private val FILTER_REGEX = Regex(
        """^\s*Filter\s+\d+\s*:\s*(ON|OFF)\s+([A-Z]+)\s+Fc\s+(\d+(?:\.\d+)?)\s*(?:Hz)?\s+Gain\s+([+-]?\d+(?:\.\d+)?)\s*(?:dB)?(?:\s+Q\s+(\d+(?:\.\d+)?))?.*$""",
        RegexOption.IGNORE_CASE
    )

    private data class RawFilter(
        val type: String,
        val freqHz: Float,
        val gainDb: Float,
        val qFactor: Float
    )

    fun parse(rawContent: String, fileName: String = "AutoEq Profile"): AutoEqImportResult? {
        val normalized = rawContent.replace("\r\n", "\n").replace('\r', '\n')
        var preAmpDb = 0f
        var sawPreamp = false
        val peakingFilters = mutableListOf<RawFilter>()
        val lowShelves = mutableListOf<RawFilter>()
        val highShelves = mutableListOf<RawFilter>()
        var skippedOff = 0

        for (rawLine in normalized.lineSequence()) {
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty()) continue

            val preampMatch = PREAMP_REGEX.matchEntire(line)
            if (preampMatch != null) {
                val db = preampMatch.groupValues[1].toFloatOrNull()
                if (db != null) {
                    preAmpDb = db.coerceIn(PREAMP_MIN_DB, PREAMP_MAX_DB)
                    sawPreamp = true
                }
                continue
            }

            val filterMatch = FILTER_REGEX.matchEntire(line)
            if (filterMatch != null) {
                val state = filterMatch.groupValues[1].uppercase()
                if (state == "OFF") {
                    skippedOff++
                    continue
                }
                val type = filterMatch.groupValues[2].uppercase()
                val freq = filterMatch.groupValues[3].toFloatOrNull() ?: continue
                val gain = filterMatch.groupValues[4].toFloatOrNull() ?: continue
                val q = filterMatch.groupValues[5].toFloatOrNull() ?: EQ_DEFAULT_Q

                val filter = RawFilter(
                    type = type,
                    freqHz = freq.coerceIn(20f, 20000f),
                    gainDb = gain.coerceIn(EQ_MIN_GAIN_DB, EQ_MAX_GAIN_DB),
                    qFactor = q.coerceIn(EQ_MIN_Q, EQ_MAX_Q)
                )

                when (type) {
                    "PK", "PEQ", "PEAKING" -> peakingFilters.add(filter)
                    "LSC", "LS", "LSQ" -> lowShelves.add(filter)
                    "HSC", "HS", "HSQ" -> highShelves.add(filter)
                }
            }
        }

        val totalActive = peakingFilters.size + lowShelves.size + highShelves.size
        if (totalActive == 0 && !sawPreamp) return null

        // Map shelves to Bass Boost (0..1 -> 0..+12dB) and Treble (0..1 -> -6..+12dB, neutral 0.3333f)
        var bassShelfDb = 0f
        for (ls in lowShelves) {
            if (ls.gainDb >= 0f) {
                bassShelfDb += ls.gainDb
            } else {
                // Negative low-shelf cannot be represented by 0..+12dB bass knob; fold into peaking band
                peakingFilters.add(ls.copy(type = "PK"))
            }
        }
        val bassBoost = (bassShelfDb / 12f).coerceIn(0f, 1f)

        val trebleShelfDb = highShelves.sumOf { it.gainDb.toDouble() }.toFloat()
        val treble = if (highShelves.isEmpty()) {
            0.3333f // 0 dB neutral
        } else {
            ((trebleShelfDb + 6f) / 18f).coerceIn(0f, 1f)
        }

        // Map ON peaking filters onto our 12-band unified EqBand model
        val selectedPeaks = if (peakingFilters.size <= 12) {
            peakingFilters
        } else {
            peakingFilters
                .sortedByDescending { abs(it.gainDb) }
                .take(12)
        }.sortedBy { it.freqHz }

        val finalBands = buildTwelveBands(selectedPeaks)
        val cleanName = cleanPresetNameFromFileName(fileName)

        return AutoEqImportResult(
            presetName = cleanName,
            bands = finalBands,
            preAmpDb = preAmpDb,
            bassBoost = bassBoost,
            treble = treble,
            activeFilterCount = totalActive,
            skippedOffCount = skippedOff
        )
    }

    private fun buildTwelveBands(activePeaks: List<RawFilter>): List<EqBand> {
        if (activePeaks.size == 12) {
            return activePeaks.mapIndexed { idx, f ->
                EqBand(index = idx, frequencyHz = f.freqHz, gainDb = f.gainDb, qFactor = f.qFactor)
            }
        }

        // Fill remaining unused slots with neutral 0dB ISO frequencies far from occupied filters
        val combined = mutableListOf<RawFilter>()
        combined.addAll(activePeaks)

        val remainingNeeded = 12 - combined.size
        if (remainingNeeded > 0) {
            val candidateIso = DEFAULT_EQ_FREQUENCIES.sortedByDescending { isoFreq ->
                if (combined.isEmpty()) 1e9f
                else combined.minOf { abs(BiquadMath.frequencyToLogNorm(isoFreq) - BiquadMath.frequencyToLogNorm(it.freqHz)) }
            }
            for (iso in candidateIso.take(remainingNeeded)) {
                combined.add(RawFilter(type = "PK", freqHz = iso, gainDb = 0f, qFactor = EQ_DEFAULT_Q))
            }
        }

        return combined
            .sortedBy { it.freqHz }
            .take(12)
            .mapIndexed { idx, f ->
                EqBand(index = idx, frequencyHz = f.freqHz, gainDb = f.gainDb, qFactor = f.qFactor)
            }
    }

    fun cleanPresetNameFromFileName(fileName: String): String {
        val noExt = fileName.substringBeforeLast('.', fileName).trim()
        val cleaned = noExt
            .replace(Regex("""\s*ParametricEQ\s*""", RegexOption.IGNORE_CASE), " ")
            .replace('_', ' ')
            .replace(Regex("""\s+"""), " ")
            .trim()
        return cleaned.ifBlank { "AutoEq Profile" }
    }
}

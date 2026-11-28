package com.example.backup

import com.example.audio.ReplayGainMode
import com.example.data.TrackEntity
import kotlin.math.abs

const val BACKUP_FORMAT_ID = "ks_music_backup"
const val BACKUP_SCHEMA_VERSION = 1
const val DURATION_MATCH_TOLERANCE_MS = 2_000L

enum class RestoreMode {
    MERGE,
    REPLACE
}

data class BackupTrackRef(
    val contentUri: String?,
    val remoteVideoId: String?,
    val title: String,
    val artist: String,
    val durationMs: Long
) {
    val normalizedTitle: String
        get() = BackupTrackMatcher.normalizeText(title)

    val normalizedArtist: String
        get() = BackupTrackMatcher.normalizeText(artist)

    /**
     * Canonical deduplication key for counting unique matched / unmatched tracks in restore summaries.
     */
    fun canonicalIdentityKey(): String {
        val vid = remoteVideoId?.trim()?.takeIf { it.isNotEmpty() }
        if (vid != null) return "yt:$vid"
        val uri = contentUri?.trim()?.takeIf { it.isNotEmpty() }
        val durBucket = (durationMs / 2000L)
        return "meta:$normalizedTitle|$normalizedArtist|$durBucket|${uri.orEmpty()}"
    }

    companion object {
        fun fromTrack(track: TrackEntity): BackupTrackRef = BackupTrackRef(
            contentUri = track.contentUri.takeIf { it.isNotBlank() },
            remoteVideoId = track.remoteVideoId?.takeIf { it.isNotBlank() },
            title = track.title,
            artist = track.artist,
            durationMs = track.durationMs
        )
    }
}

data class BackupPlaylist(
    val name: String,
    val createdAt: Long,
    val tracks: List<BackupTrackRef>
)

data class BackupEqPreset(
    val originalId: Long,
    val name: String,
    val bandsPayload: String,
    val bassBoost: Float,
    val treble: Float,
    val preAmpDb: Float,
    val stereoWidth: Float,
    val createdAt: Long
)

data class BackupOutputProfile(
    val outputKey: String,
    val outputType: String,
    val displayName: String,
    val presetId: String,
    val presetName: String,
    val updatedAt: Long
)

data class BackupLyricsOffset(
    val track: BackupTrackRef,
    val offsetMs: Long
)

data class BackupPlayStat(
    val track: BackupTrackRef,
    val playCount: Int,
    val lastPlayedAt: Long
)

data class BackupAppSettings(
    val eqEnabled: Boolean,
    val bandsPayload: String,
    val bassBoost: Float,
    val treble: Float,
    val preAmpDb: Float,
    val stereoWidth: Float,
    val activePresetId: String?,
    val shuffleEnabled: Boolean,
    val repeatMode: Int,
    val onlineLyricsEnabled: Boolean,
    val lyricsOverlayEnabled: Boolean,
    val minTrackDurationSec: Int,
    val artistSeparatorsRaw: String,
    val crossfadeDurationSec: Int,
    val crossfadeAutoAdvanceOnly: Boolean,
    val replayGainMode: ReplayGainMode,
    val playbackSpeed: Float,
    val playbackPitch: Float,
    val skipSilenceEnabled: Boolean,
    val reduceEffects: Boolean,
    val autoCheckUpdates: Boolean
)

data class KsMusicBackupPayload(
    val format: String = BACKUP_FORMAT_ID,
    val schemaVersion: Int = BACKUP_SCHEMA_VERSION,
    val appVersion: String,
    val exportedAtMs: Long,
    val playlists: List<BackupPlaylist>,
    val favorites: List<BackupTrackRef>,
    val customEqPresets: List<BackupEqPreset>,
    val outputProfiles: List<BackupOutputProfile>,
    val lyricsOffsets: List<BackupLyricsOffset>,
    val playStats: List<BackupPlayStat>,
    val settings: BackupAppSettings?
)

data class BackupRestoreSummary(
    val playlistsRestored: Int,
    val tracksMatched: Int,
    val tracksUnmatched: Int,
    val presetsRestored: Int,
    val outputProfilesRestored: Int
) {
    fun formatSummaryMessage(): String =
        "Restored $playlistsRestored playlists, $tracksMatched tracks matched, $tracksUnmatched unmatched"
}

sealed class BackupParseResult {
    data class Valid(val payload: KsMusicBackupPayload) : BackupParseResult()
    data class Invalid(val friendlyMessage: String) : BackupParseResult()
}

/**
 * Deterministic 3-tier track matcher:
 * 1. Exact contentUri
 * 2. Exact remoteVideoId
 * 3. Normalized title + normalized artist + duration within +/-2s
 */
object BackupTrackMatcher {
    private val NON_ALNUM_REGEX = Regex("[^\\p{L}\\p{N}\\s]+")
    private val MULTISPACE_REGEX = Regex("\\s+")

    fun normalizeText(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw
            .lowercase()
            .replace(NON_ALNUM_REGEX, " ")
            .replace(MULTISPACE_REGEX, " ")
            .trim()
    }

    fun matchTrack(
        ref: BackupTrackRef,
        candidates: List<TrackEntity>
    ): TrackEntity? {
        if (candidates.isEmpty()) return null

        // Tier 1: exact contentUri
        val targetUri = ref.contentUri?.trim()
        if (!targetUri.isNullOrEmpty()) {
            candidates.firstOrNull { it.contentUri == targetUri }?.let { return it }
        }

        // Tier 2: exact remoteVideoId
        val targetVideoId = ref.remoteVideoId?.trim()
        if (!targetVideoId.isNullOrEmpty()) {
            candidates.firstOrNull {
                !it.remoteVideoId.isNullOrBlank() && it.remoteVideoId == targetVideoId
            }?.let { return it }
        }

        // Tier 3: normalized title + artist + duration (+/- 2s)
        val normTitle = ref.normalizedTitle
        val normArtist = ref.normalizedArtist
        if (normTitle.isEmpty()) return null

        val matchingMeta = candidates.filter { track ->
            normalizeText(track.title) == normTitle &&
                normalizeText(track.artist) == normArtist &&
                abs(track.durationMs - ref.durationMs) <= DURATION_MATCH_TOLERANCE_MS
        }
        return matchingMeta.minByOrNull { abs(it.durationMs - ref.durationMs) }
    }

    /**
     * Indexed matcher for fast O(1) lookup during large backup restores.
     */
    class IndexedMatcher(candidates: List<TrackEntity>) {
        private val byUri: Map<String, TrackEntity> = candidates.associateBy { it.contentUri }
        private val byVideoId: Map<String, TrackEntity> = candidates
            .filter { !it.remoteVideoId.isNullOrBlank() }
            .associateBy { it.remoteVideoId!! }
        private val byNormalizedMeta: Map<Pair<String, String>, List<TrackEntity>> = candidates
            .groupBy { normalizeText(it.title) to normalizeText(it.artist) }

        fun findMatch(ref: BackupTrackRef): TrackEntity? {
            val uri = ref.contentUri?.trim()
            if (!uri.isNullOrEmpty()) {
                byUri[uri]?.let { return it }
            }
            val vid = ref.remoteVideoId?.trim()
            if (!vid.isNullOrEmpty()) {
                byVideoId[vid]?.let { return it }
            }
            val normTitle = ref.normalizedTitle
            if (normTitle.isEmpty()) return null
            val bucket = byNormalizedMeta[normTitle to ref.normalizedArtist] ?: return null
            return bucket
                .filter { abs(it.durationMs - ref.durationMs) <= DURATION_MATCH_TOLERANCE_MS }
                .minByOrNull { abs(it.durationMs - ref.durationMs) }
        }
    }
}

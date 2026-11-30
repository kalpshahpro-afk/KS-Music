package com.example.data

import android.app.ActivityManager
import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.audio.BuiltInPresets
import com.example.audio.DspParameterSnapshot
import com.example.audio.ReplayGainMode
import com.example.audio.bandsFromGains
import com.example.audio.decodeBandsPayload
import com.example.audio.encodeBandsPayload
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.audioPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "ks_music_studio_prefs"
)

const val DEFAULT_ARTIST_SEPARATORS = "feat., ft., &, ;, /"

@Immutable
data class PersistedAudioSettings(
    val snapshot: DspParameterSnapshot,
    val activePresetId: String?,
    val shuffleEnabled: Boolean,
    val repeatMode: Int,
    val lastTrackId: Long,
    val queueIndex: Int,
    val queuePositionMs: Long,
    val onlineLyricsEnabled: Boolean,
    val lyricsOverlayEnabled: Boolean,
    val minTrackDurationSec: Int,
    val artistSeparatorsRaw: String,
    // Phase 4 Playback Polish settings
    val crossfadeDurationSec: Int = 0,
    val crossfadeAutoAdvanceOnly: Boolean = true,
    val replayGainMode: ReplayGainMode = ReplayGainMode.OFF,
    val playbackSpeed: Float = 1.0f,
    val playbackPitch: Float = 1.0f,
    val skipSilenceEnabled: Boolean = false,
    // Phase 5 Experimental YouTube Music opt-in (default OFF)
    val youtubeMusicEnabled: Boolean = false,
    val youtubeMusicDisclaimerAccepted: Boolean = false,
    // Phase 6 Performance fallback (defaults ON on low-RAM devices)
    val reduceEffects: Boolean = false,
    // Phase 7 In-app update check preferences (default ON, max once per 12h in foreground)
    val autoCheckUpdates: Boolean = true,
    val lastUpdateCheckMs: Long = 0L
) {
    val parsedArtistSeparators: List<String>
        get() = artistSeparatorsRaw
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf("feat.", "ft.", "&", ";", "/") }
}

class AudioSettingsStore(private val context: Context) {

    private val defaultReduceEffects: Boolean by lazy {
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.isLowRamDevice == true
        }.getOrDefault(false)
    }

    private object Keys {
        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val BANDS_PAYLOAD = stringPreferencesKey("bands_payload")
        val BASS_BOOST = floatPreferencesKey("bass_boost")
        val TREBLE = floatPreferencesKey("treble")
        val PREAMP_DB = floatPreferencesKey("preamp_db")
        val STEREO_WIDTH = floatPreferencesKey("stereo_width")
        val ACTIVE_PRESET_ID = stringPreferencesKey("active_preset_id")
        val SHUFFLE_ENABLED = booleanPreferencesKey("shuffle_enabled")
        val REPEAT_MODE = intPreferencesKey("repeat_mode")
        val LAST_TRACK_ID = longPreferencesKey("last_track_id")
        val QUEUE_INDEX = intPreferencesKey("queue_index")
        val QUEUE_POSITION_MS = longPreferencesKey("queue_position_ms")
        val ONLINE_LYRICS_ENABLED = booleanPreferencesKey("online_lyrics_enabled")
        val LYRICS_OVERLAY_ENABLED = booleanPreferencesKey("lyrics_overlay_enabled")
        val MIN_TRACK_DURATION_SEC = intPreferencesKey("min_track_duration_sec")
        val ARTIST_SEPARATORS = stringPreferencesKey("artist_separators")
        val CROSSFADE_DURATION_SEC = intPreferencesKey("crossfade_duration_sec")
        val CROSSFADE_AUTO_ADVANCE_ONLY = booleanPreferencesKey("crossfade_auto_advance_only")
        val REPLAYGAIN_MODE = stringPreferencesKey("replaygain_mode")
        val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        val PLAYBACK_PITCH = floatPreferencesKey("playback_pitch")
        val SKIP_SILENCE_ENABLED = booleanPreferencesKey("skip_silence_enabled")
        val YOUTUBE_MUSIC_ENABLED = booleanPreferencesKey("youtube_music_enabled")
        val YOUTUBE_MUSIC_DISCLAIMER_ACCEPTED = booleanPreferencesKey("youtube_music_disclaimer_accepted")
        val REDUCE_EFFECTS = booleanPreferencesKey("reduce_effects")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        val LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_ms")
    }

    val settingsFlow: Flow<PersistedAudioSettings> = context.audioPrefsDataStore.data.map { prefs ->
        val defaultPreset = BuiltInPresets.ALL.first { it.id == BuiltInPresets.AUDIOPHILE_ID }
        val payload = prefs[Keys.BANDS_PAYLOAD]
        val bands = if (payload != null) {
            decodeBandsPayload(payload)
        } else {
            bandsFromGains(defaultPreset.gainsDb)
        }

        val snapshot = DspParameterSnapshot(
            eqEnabled = prefs[Keys.EQ_ENABLED] ?: true,
            bands = bands,
            bassBoost = prefs[Keys.BASS_BOOST] ?: defaultPreset.bassBoost,
            treble = prefs[Keys.TREBLE] ?: defaultPreset.treble,
            preAmpDb = prefs[Keys.PREAMP_DB] ?: defaultPreset.preAmpDb,
            stereoWidth = prefs[Keys.STEREO_WIDTH] ?: defaultPreset.stereoWidth,
            revision = 1L
        )
        val rgMode = prefs[Keys.REPLAYGAIN_MODE]?.let { raw ->
            runCatching { ReplayGainMode.valueOf(raw) }.getOrNull()
        } ?: ReplayGainMode.OFF

        PersistedAudioSettings(
            snapshot = snapshot,
            activePresetId = prefs[Keys.ACTIVE_PRESET_ID] ?: BuiltInPresets.AUDIOPHILE_ID,
            shuffleEnabled = prefs[Keys.SHUFFLE_ENABLED] ?: false,
            repeatMode = prefs[Keys.REPEAT_MODE] ?: 0,
            lastTrackId = prefs[Keys.LAST_TRACK_ID] ?: -1L,
            queueIndex = prefs[Keys.QUEUE_INDEX] ?: 0,
            queuePositionMs = prefs[Keys.QUEUE_POSITION_MS] ?: 0L,
            onlineLyricsEnabled = prefs[Keys.ONLINE_LYRICS_ENABLED] ?: false,
            lyricsOverlayEnabled = prefs[Keys.LYRICS_OVERLAY_ENABLED] ?: false,
            minTrackDurationSec = prefs[Keys.MIN_TRACK_DURATION_SEC] ?: 0,
            artistSeparatorsRaw = prefs[Keys.ARTIST_SEPARATORS] ?: DEFAULT_ARTIST_SEPARATORS,
            crossfadeDurationSec = (prefs[Keys.CROSSFADE_DURATION_SEC] ?: 0).coerceIn(0, 12),
            crossfadeAutoAdvanceOnly = prefs[Keys.CROSSFADE_AUTO_ADVANCE_ONLY] ?: true,
            replayGainMode = rgMode,
            playbackSpeed = (prefs[Keys.PLAYBACK_SPEED] ?: 1.0f).coerceIn(0.5f, 2.0f),
            playbackPitch = (prefs[Keys.PLAYBACK_PITCH] ?: 1.0f).coerceIn(0.5f, 2.0f),
            skipSilenceEnabled = prefs[Keys.SKIP_SILENCE_ENABLED] ?: false,
            youtubeMusicEnabled = false, // YouTube features do not exist in the Google Play edition
            youtubeMusicDisclaimerAccepted = prefs[Keys.YOUTUBE_MUSIC_DISCLAIMER_ACCEPTED] ?: false,
            reduceEffects = prefs[Keys.REDUCE_EFFECTS] ?: defaultReduceEffects,
            autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
            lastUpdateCheckMs = prefs[Keys.LAST_UPDATE_CHECK_MS] ?: 0L
        )
    }

    suspend fun saveEqualizerState(snapshot: DspParameterSnapshot, activePresetId: String?) {
        context.audioPrefsDataStore.edit { prefs ->
            prefs[Keys.EQ_ENABLED] = snapshot.eqEnabled
            prefs[Keys.BANDS_PAYLOAD] = encodeBandsPayload(snapshot.bands)
            prefs[Keys.BASS_BOOST] = snapshot.bassBoost
            prefs[Keys.TREBLE] = snapshot.treble
            prefs[Keys.PREAMP_DB] = snapshot.preAmpDb
            prefs[Keys.STEREO_WIDTH] = snapshot.stereoWidth
            if (activePresetId != null) {
                prefs[Keys.ACTIVE_PRESET_ID] = activePresetId
            } else {
                prefs.remove(Keys.ACTIVE_PRESET_ID)
            }
        }
    }

    suspend fun savePlaybackPreferences(
        shuffle: Boolean,
        repeatMode: Int,
        lastTrackId: Long,
        queueIndex: Int = 0,
        queuePositionMs: Long = 0L
    ) {
        context.audioPrefsDataStore.edit { prefs ->
            prefs[Keys.SHUFFLE_ENABLED] = shuffle
            prefs[Keys.REPEAT_MODE] = repeatMode
            if (lastTrackId > 0L) {
                prefs[Keys.LAST_TRACK_ID] = lastTrackId
            }
            prefs[Keys.QUEUE_INDEX] = queueIndex.coerceAtLeast(0)
            prefs[Keys.QUEUE_POSITION_MS] = queuePositionMs.coerceAtLeast(0L)
        }
    }

    suspend fun saveQueuePosition(queueIndex: Int, positionMs: Long) {
        context.audioPrefsDataStore.edit { prefs ->
            prefs[Keys.QUEUE_INDEX] = queueIndex.coerceAtLeast(0)
            prefs[Keys.QUEUE_POSITION_MS] = positionMs.coerceAtLeast(0L)
        }
    }

    suspend fun setOnlineLyricsEnabled(enabled: Boolean) {
        context.audioPrefsDataStore.edit { prefs ->
            prefs[Keys.ONLINE_LYRICS_ENABLED] = enabled
        }
    }

    suspend fun setLyricsOverlayEnabled(enabled: Boolean) {
        context.audioPrefsDataStore.edit { prefs ->
            prefs[Keys.LYRICS_OVERLAY_ENABLED] = enabled
        }
    }

    suspend fun setMinTrackDurationSec(seconds: Int) {
        context.audioPrefsDataStore.edit { prefs ->
            prefs[Keys.MIN_TRACK_DURATION_SEC] = seconds.coerceIn(0, 600)
        }
    }

    suspend fun setArtistSeparators(separatorsRaw: String) {
        context.audioPrefsDataStore.edit { prefs ->
            prefs[Keys.ARTIST_SEPARATORS] = separatorsRaw.ifBlank { DEFAULT_ARTIST_SEPARATORS }
        }
    }

    suspend fun setCrossfadeDurationSec(seconds: Int) {
        context.audioPrefsDataStore.edit { prefs ->
            prefs[Keys.CROSSFADE_DURATION_SEC] = seconds.coerceIn(0, 12)
        }
    }

    suspend fun setCrossfadeAutoAdvanceOnly(autoOnly: Boolean) {
        context.audioPrefsDataStore.edit { prefs ->
            prefs[Keys.CROSSFADE_AUTO_ADVANCE_ONLY] = autoOnly
        }
    }

    suspend fun setReplayGainMode(mode: ReplayGainMode) {
        context.audioPrefsDataStore.edit { prefs ->
            prefs[Keys.REPLAYGAIN_MODE] = mode.name
        }
    }

    suspend fun setPlaybackSpeedPitch(speed: Float, pitch: Float) {
        context.audioPrefsDataStore.edit { prefs ->
            prefs[Keys.PLAYBACK_SPEED] = speed.coerceIn(0.5f, 2.0f)
            prefs[Keys.PLAYBACK_PITCH] = pitch.coerceIn(0.5f, 2.0f)
        }
    }

    suspend fun setSkipSilenceEnabled(enabled: Boolean) {
        context.audioPrefsDataStore.edit { prefs ->
            prefs[Keys.SKIP_SILENCE_ENABLED] = enabled
        }
    }

    suspend fun setYoutubeMusicEnabled(enabled: Boolean) {
        context.audioPrefsDataStore.edit { prefs ->
            prefs[Keys.YOUTUBE_MUSIC_ENABLED] = enabled
        }
    }

    suspend fun setYoutubeMusicDisclaimerAccepted(accepted: Boolean) {
        context.audioPrefsDataStore.edit { prefs ->
            prefs[Keys.YOUTUBE_MUSIC_DISCLAIMER_ACCEPTED] = accepted
        }
    }

    suspend fun setReduceEffects(enabled: Boolean) {
        context.audioPrefsDataStore.edit { prefs ->
            prefs[Keys.REDUCE_EFFECTS] = enabled
        }
    }

    suspend fun setAutoCheckUpdates(enabled: Boolean) {
        context.audioPrefsDataStore.edit { prefs ->
            prefs[Keys.AUTO_CHECK_UPDATES] = enabled
        }
    }

    suspend fun setLastUpdateCheckMs(timestampMs: Long) {
        context.audioPrefsDataStore.edit { prefs ->
            prefs[Keys.LAST_UPDATE_CHECK_MS] = timestampMs.coerceAtLeast(0L)
        }
    }

    /**
     * Applies settings restored from a KS Music backup file.
     * Security/Policy rule: NEVER auto-enables YouTube Music or modifies the YT Music disclaimer flag.
     */
    suspend fun applyRestoredSettings(
        eqEnabled: Boolean,
        bandsPayload: String,
        bassBoost: Float,
        treble: Float,
        preAmpDb: Float,
        stereoWidth: Float,
        activePresetId: String?,
        shuffleEnabled: Boolean,
        repeatMode: Int,
        onlineLyricsEnabled: Boolean,
        lyricsOverlayEnabled: Boolean,
        minTrackDurationSec: Int,
        artistSeparatorsRaw: String,
        crossfadeDurationSec: Int,
        crossfadeAutoAdvanceOnly: Boolean,
        replayGainMode: ReplayGainMode,
        playbackSpeed: Float,
        playbackPitch: Float,
        skipSilenceEnabled: Boolean,
        reduceEffects: Boolean,
        autoCheckUpdates: Boolean
    ) {
        context.audioPrefsDataStore.edit { prefs ->
            prefs[Keys.EQ_ENABLED] = eqEnabled
            prefs[Keys.BANDS_PAYLOAD] = bandsPayload
            prefs[Keys.BASS_BOOST] = bassBoost.coerceIn(0f, 1f)
            prefs[Keys.TREBLE] = treble.coerceIn(0f, 1f)
            prefs[Keys.PREAMP_DB] = preAmpDb.coerceIn(-12f, 12f)
            prefs[Keys.STEREO_WIDTH] = stereoWidth.coerceIn(0f, 2f)
            if (activePresetId != null) {
                prefs[Keys.ACTIVE_PRESET_ID] = activePresetId
            } else {
                prefs.remove(Keys.ACTIVE_PRESET_ID)
            }
            prefs[Keys.SHUFFLE_ENABLED] = shuffleEnabled
            prefs[Keys.REPEAT_MODE] = repeatMode
            prefs[Keys.ONLINE_LYRICS_ENABLED] = onlineLyricsEnabled
            prefs[Keys.LYRICS_OVERLAY_ENABLED] = lyricsOverlayEnabled
            prefs[Keys.MIN_TRACK_DURATION_SEC] = minTrackDurationSec.coerceIn(0, 600)
            prefs[Keys.ARTIST_SEPARATORS] = artistSeparatorsRaw.ifBlank { DEFAULT_ARTIST_SEPARATORS }
            prefs[Keys.CROSSFADE_DURATION_SEC] = crossfadeDurationSec.coerceIn(0, 12)
            prefs[Keys.CROSSFADE_AUTO_ADVANCE_ONLY] = crossfadeAutoAdvanceOnly
            prefs[Keys.REPLAYGAIN_MODE] = replayGainMode.name
            prefs[Keys.PLAYBACK_SPEED] = playbackSpeed.coerceIn(0.5f, 2.0f)
            prefs[Keys.PLAYBACK_PITCH] = playbackPitch.coerceIn(0.5f, 2.0f)
            prefs[Keys.SKIP_SILENCE_ENABLED] = skipSilenceEnabled
            prefs[Keys.REDUCE_EFFECTS] = reduceEffects
            prefs[Keys.AUTO_CHECK_UPDATES] = autoCheckUpdates
            // Explicitly NEVER enable Keys.YOUTUBE_MUSIC_ENABLED on restore.
        }
    }
}


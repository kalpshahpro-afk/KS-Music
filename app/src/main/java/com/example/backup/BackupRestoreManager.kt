package com.example.backup

import androidx.room.withTransaction
import com.example.BuildConfig
import com.example.audio.ReplayGainMode
import com.example.audio.encodeBandsPayload
import com.example.data.AudioSettingsStore
import com.example.data.DEFAULT_ARTIST_SEPARATORS
import com.example.data.EqPresetEntity
import com.example.data.KsMusicDatabase
import com.example.data.LyricsEntity
import com.example.data.OutputProfileEntity
import com.example.data.PendingBackupEntryEntity
import com.example.data.PlaylistEntity
import com.example.data.PlaylistTrackCrossRef
import com.example.data.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

object BackupJsonCodec {

    fun encode(payload: KsMusicBackupPayload): String {
        val root = JSONObject().apply {
            put("format", payload.format)
            put("schemaVersion", payload.schemaVersion)
            put("appVersion", payload.appVersion)
            put("exportedAtMs", payload.exportedAtMs)

            put("playlists", JSONArray().apply {
                payload.playlists.forEach { pl ->
                    put(JSONObject().apply {
                        put("name", pl.name)
                        put("createdAt", pl.createdAt)
                        put("tracks", JSONArray().apply {
                            pl.tracks.forEach { put(encodeTrackRef(it)) }
                        })
                    })
                }
            })

            put("favorites", JSONArray().apply {
                payload.favorites.forEach { put(encodeTrackRef(it)) }
            })

            put("customEqPresets", JSONArray().apply {
                payload.customEqPresets.forEach { preset ->
                    put(JSONObject().apply {
                        put("originalId", preset.originalId)
                        put("name", preset.name)
                        put("bandsPayload", preset.bandsPayload)
                        put("bassBoost", preset.bassBoost.toDouble())
                        put("treble", preset.treble.toDouble())
                        put("preAmpDb", preset.preAmpDb.toDouble())
                        put("stereoWidth", preset.stereoWidth.toDouble())
                        put("createdAt", preset.createdAt)
                    })
                }
            })

            put("outputProfiles", JSONArray().apply {
                payload.outputProfiles.forEach { profile ->
                    put(JSONObject().apply {
                        put("outputKey", profile.outputKey)
                        put("outputType", profile.outputType)
                        put("displayName", profile.displayName)
                        put("presetId", profile.presetId)
                        put("presetName", profile.presetName)
                        put("updatedAt", profile.updatedAt)
                    })
                }
            })

            put("lyricsOffsets", JSONArray().apply {
                payload.lyricsOffsets.forEach { entry ->
                    put(JSONObject().apply {
                        put("track", encodeTrackRef(entry.track))
                        put("offsetMs", entry.offsetMs)
                    })
                }
            })

            put("playStats", JSONArray().apply {
                payload.playStats.forEach { stat ->
                    put(JSONObject().apply {
                        put("track", encodeTrackRef(stat.track))
                        put("playCount", stat.playCount)
                        put("lastPlayedAt", stat.lastPlayedAt)
                    })
                }
            })

            payload.settings?.let { s ->
                put("settings", JSONObject().apply {
                    put("eqEnabled", s.eqEnabled)
                    put("bandsPayload", s.bandsPayload)
                    put("bassBoost", s.bassBoost.toDouble())
                    put("treble", s.treble.toDouble())
                    put("preAmpDb", s.preAmpDb.toDouble())
                    put("stereoWidth", s.stereoWidth.toDouble())
                    if (s.activePresetId != null) {
                        put("activePresetId", s.activePresetId)
                    } else {
                        put("activePresetId", JSONObject.NULL)
                    }
                    put("shuffleEnabled", s.shuffleEnabled)
                    put("repeatMode", s.repeatMode)
                    put("onlineLyricsEnabled", s.onlineLyricsEnabled)
                    put("lyricsOverlayEnabled", s.lyricsOverlayEnabled)
                    put("minTrackDurationSec", s.minTrackDurationSec)
                    put("artistSeparatorsRaw", s.artistSeparatorsRaw)
                    put("crossfadeDurationSec", s.crossfadeDurationSec)
                    put("crossfadeAutoAdvanceOnly", s.crossfadeAutoAdvanceOnly)
                    put("replayGainMode", s.replayGainMode.name)
                    put("playbackSpeed", s.playbackSpeed.toDouble())
                    put("playbackPitch", s.playbackPitch.toDouble())
                    put("skipSilenceEnabled", s.skipSilenceEnabled)
                    put("reduceEffects", s.reduceEffects)
                    put("autoCheckUpdates", s.autoCheckUpdates)
                    // Intentionally excludes youtubeMusicEnabled so YT Music is never auto-enabled on restore.
                })
            }
        }
        return root.toString(2)
    }

    fun decodeAndValidate(rawJson: String): BackupParseResult {
        if (rawJson.isBlank()) {
            return BackupParseResult.Invalid("Backup file is empty.")
        }
        val root = try {
            JSONObject(rawJson)
        } catch (_: Exception) {
            return BackupParseResult.Invalid("Corrupt backup file — could not parse JSON.")
        }

        val format = root.optString("format", "")
        if (format != BACKUP_FORMAT_ID) {
            return BackupParseResult.Invalid("This file is not a valid KS Music backup.")
        }

        if (!root.has("schemaVersion")) {
            return BackupParseResult.Invalid("Backup file is missing its schema version.")
        }
        val schemaVersion = root.optInt("schemaVersion", -1)
        if (schemaVersion < 1) {
            return BackupParseResult.Invalid("Invalid backup schema version.")
        }
        if (schemaVersion > BACKUP_SCHEMA_VERSION) {
            return BackupParseResult.Invalid(
                "This backup uses a newer format (v$schemaVersion). Update KS Music to restore it."
            )
        }

        return try {
            val appVersion = root.optString("appVersion", "1.0")
            val exportedAtMs = root.optLong("exportedAtMs", 0L)

            val playlists = parseArray(root.optJSONArray("playlists")) { obj ->
                val name = obj.optString("name", "").trim()
                if (name.isEmpty()) return@parseArray null
                val tracks = parseArray(obj.optJSONArray("tracks")) { decodeTrackRef(it) }
                BackupPlaylist(
                    name = name,
                    createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                    tracks = tracks
                )
            }

            val favorites = parseArray(root.optJSONArray("favorites")) { decodeTrackRef(it) }

            val customEqPresets = parseArray(root.optJSONArray("customEqPresets")) { obj ->
                val name = obj.optString("name", "").trim()
                val payload = obj.optString("bandsPayload", "")
                if (name.isEmpty() || payload.isEmpty()) return@parseArray null
                BackupEqPreset(
                    originalId = obj.optLong("originalId", 0L),
                    name = name,
                    bandsPayload = payload,
                    bassBoost = obj.optDouble("bassBoost", 0.0).toFloat().coerceIn(0f, 1f),
                    treble = obj.optDouble("treble", 0.3333).toFloat().coerceIn(0f, 1f),
                    preAmpDb = obj.optDouble("preAmpDb", 0.0).toFloat().coerceIn(-12f, 12f),
                    stereoWidth = obj.optDouble("stereoWidth", 1.0).toFloat().coerceIn(0f, 2f),
                    createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                )
            }

            val outputProfiles = parseArray(root.optJSONArray("outputProfiles")) { obj ->
                val outputKey = obj.optString("outputKey", "").trim()
                val presetId = obj.optString("presetId", "").trim()
                if (outputKey.isEmpty() || presetId.isEmpty()) return@parseArray null
                BackupOutputProfile(
                    outputKey = outputKey,
                    outputType = obj.optString("outputType", "SPEAKER"),
                    displayName = obj.optString("displayName", outputKey),
                    presetId = presetId,
                    presetName = obj.optString("presetName", "Custom"),
                    updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                )
            }

            val lyricsOffsets = parseArray(root.optJSONArray("lyricsOffsets")) { obj ->
                val trackObj = obj.optJSONObject("track") ?: return@parseArray null
                val trackRef = decodeTrackRef(trackObj) ?: return@parseArray null
                val offsetMs = obj.optLong("offsetMs", 0L)
                if (offsetMs == 0L) return@parseArray null
                BackupLyricsOffset(track = trackRef, offsetMs = offsetMs)
            }

            val playStats = parseArray(root.optJSONArray("playStats")) { obj ->
                val trackObj = obj.optJSONObject("track") ?: return@parseArray null
                val trackRef = decodeTrackRef(trackObj) ?: return@parseArray null
                val playCount = obj.optInt("playCount", 0).coerceAtLeast(0)
                val lastPlayedAt = obj.optLong("lastPlayedAt", 0L).coerceAtLeast(0L)
                if (playCount == 0 && lastPlayedAt == 0L) return@parseArray null
                BackupPlayStat(track = trackRef, playCount = playCount, lastPlayedAt = lastPlayedAt)
            }

            val settings = root.optJSONObject("settings")?.let { s ->
                val rgMode = runCatching {
                    ReplayGainMode.valueOf(s.optString("replayGainMode", ReplayGainMode.OFF.name))
                }.getOrDefault(ReplayGainMode.OFF)
                val activePresetId = if (s.isNull("activePresetId")) {
                    null
                } else {
                    s.optString("activePresetId", "").takeIf { it.isNotBlank() }
                }
                BackupAppSettings(
                    eqEnabled = s.optBoolean("eqEnabled", true),
                    bandsPayload = s.optString("bandsPayload", ""),
                    bassBoost = s.optDouble("bassBoost", 0.25).toFloat().coerceIn(0f, 1f),
                    treble = s.optDouble("treble", 0.50).toFloat().coerceIn(0f, 1f),
                    preAmpDb = s.optDouble("preAmpDb", 0.0).toFloat().coerceIn(-12f, 12f),
                    stereoWidth = s.optDouble("stereoWidth", 1.0).toFloat().coerceIn(0f, 2f),
                    activePresetId = activePresetId,
                    shuffleEnabled = s.optBoolean("shuffleEnabled", false),
                    repeatMode = s.optInt("repeatMode", 0),
                    onlineLyricsEnabled = s.optBoolean("onlineLyricsEnabled", false),
                    lyricsOverlayEnabled = s.optBoolean("lyricsOverlayEnabled", false),
                    minTrackDurationSec = s.optInt("minTrackDurationSec", 0).coerceIn(0, 600),
                    artistSeparatorsRaw = s.optString("artistSeparatorsRaw", DEFAULT_ARTIST_SEPARATORS),
                    crossfadeDurationSec = s.optInt("crossfadeDurationSec", 0).coerceIn(0, 12),
                    crossfadeAutoAdvanceOnly = s.optBoolean("crossfadeAutoAdvanceOnly", true),
                    replayGainMode = rgMode,
                    playbackSpeed = s.optDouble("playbackSpeed", 1.0).toFloat().coerceIn(0.5f, 2.0f),
                    playbackPitch = s.optDouble("playbackPitch", 1.0).toFloat().coerceIn(0.5f, 2.0f),
                    skipSilenceEnabled = s.optBoolean("skipSilenceEnabled", false),
                    reduceEffects = s.optBoolean("reduceEffects", false),
                    autoCheckUpdates = s.optBoolean("autoCheckUpdates", true)
                )
            }

            BackupParseResult.Valid(
                KsMusicBackupPayload(
                    format = format,
                    schemaVersion = schemaVersion,
                    appVersion = appVersion,
                    exportedAtMs = exportedAtMs,
                    playlists = playlists,
                    favorites = favorites,
                    customEqPresets = customEqPresets,
                    outputProfiles = outputProfiles,
                    lyricsOffsets = lyricsOffsets,
                    playStats = playStats,
                    settings = settings
                )
            )
        } catch (_: Exception) {
            BackupParseResult.Invalid("Backup file is corrupted or incomplete.")
        }
    }

    private fun encodeTrackRef(ref: BackupTrackRef): JSONObject = JSONObject().apply {
        if (!ref.contentUri.isNullOrBlank()) put("contentUri", ref.contentUri)
        if (!ref.remoteVideoId.isNullOrBlank()) put("remoteVideoId", ref.remoteVideoId)
        put("title", ref.title)
        put("artist", ref.artist)
        put("durationMs", ref.durationMs)
    }

    private fun decodeTrackRef(obj: JSONObject): BackupTrackRef? {
        val title = obj.optString("title", "").trim()
        val uri = obj.optString("contentUri", "").takeIf { it.isNotBlank() }
        val vid = obj.optString("remoteVideoId", "").takeIf { it.isNotBlank() }
        if (title.isEmpty() && uri == null && vid == null) return null
        return BackupTrackRef(
            contentUri = uri,
            remoteVideoId = vid,
            title = title,
            artist = obj.optString("artist", ""),
            durationMs = obj.optLong("durationMs", 0L).coerceAtLeast(0L)
        )
    }

    private inline fun <T> parseArray(arr: JSONArray?, transform: (JSONObject) -> T?): List<T> {
        if (arr == null) return emptyList()
        val out = ArrayList<T>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            transform(obj)?.let { out.add(it) }
        }
        return out
    }
}

/**
 * Exports and restores KS Music playlists, favorites, custom EQ presets, output profiles,
 * per-track lyrics offsets, play stats, and DataStore settings (excluding audio files,
 * album art, cached lyrics text, and the active playback queue).
 */
class BackupRestoreManager(
    private val database: KsMusicDatabase,
    private val settingsStore: AudioSettingsStore?
) {
    companion object {
        const val ENTRY_PLAYLIST_TRACK = "PLAYLIST_TRACK"
        const val ENTRY_FAVORITE = "FAVORITE"
        const val ENTRY_PLAY_STAT = "PLAY_STAT"
        const val ENTRY_LYRICS_OFFSET = "LYRICS_OFFSET"
    }

    suspend fun exportBackupJson(appVersion: String = BuildConfig.VERSION_NAME): String =
        withContext(Dispatchers.IO) {
            val tracks = database.trackDao().getAllTracksSnapshot()
            val trackById = tracks.associateBy { it.id }

            val playlistsRaw = database.playlistDao().getAllPlaylistsSnapshot()
            val crossRefsByPlaylist = database.playlistDao()
                .getAllCrossRefsSnapshot()
                .groupBy { it.playlistId }

            val pendingEntries = database.pendingBackupDao().getAllPending()
            val pendingByPlaylist = pendingEntries
                .filter { it.entryType == ENTRY_PLAYLIST_TRACK && it.playlistId != null }
                .groupBy { it.playlistId!! }

            val backupPlaylists = playlistsRaw.map { playlist ->
                // Preserve exact ordering of both matched tracks and still-pending unmatched entries
                val combined = mutableListOf<Pair<Int, BackupTrackRef>>()
                crossRefsByPlaylist[playlist.id].orEmpty().forEach { ref ->
                    trackById[ref.trackId]?.let { t ->
                        combined.add(ref.sortOrder to BackupTrackRef.fromTrack(t))
                    }
                }
                pendingByPlaylist[playlist.id].orEmpty().forEach { p ->
                    combined.add(
                        p.sortOrder to BackupTrackRef(
                            contentUri = p.contentUri,
                            remoteVideoId = p.remoteVideoId,
                            title = p.normalizedTitle,
                            artist = p.normalizedArtist,
                            durationMs = p.durationMs
                        )
                    )
                }
                BackupPlaylist(
                    name = playlist.name,
                    createdAt = playlist.createdAt,
                    tracks = combined.sortedBy { it.first }.map { it.second }
                )
            }

            val favorites = tracks
                .filter { it.isFavorite }
                .map { BackupTrackRef.fromTrack(it) } +
                pendingEntries
                    .filter { it.entryType == ENTRY_FAVORITE && it.isFavorite }
                    .map { it.toTrackRef() }

            val presets = database.eqPresetDao().getAllPresetsSnapshot().map { p ->
                BackupEqPreset(
                    originalId = p.id,
                    name = p.name,
                    bandsPayload = p.bandsPayload,
                    bassBoost = p.bassBoost,
                    treble = p.treble,
                    preAmpDb = p.preAmpDb,
                    stereoWidth = p.stereoWidth,
                    createdAt = p.createdAt
                )
            }

            val profiles = database.outputProfileDao().getAllProfilesSnapshot().map { op ->
                BackupOutputProfile(
                    outputKey = op.outputKey,
                    outputType = op.outputType,
                    displayName = op.displayName,
                    presetId = op.presetId,
                    presetName = op.presetName,
                    updatedAt = op.updatedAt
                )
            }

            val lyricsOffsets = database.lyricsDao().getAllNonZeroOffsetLyrics().mapNotNull { l ->
                val track = trackById[l.trackId] ?: return@mapNotNull null
                BackupLyricsOffset(track = BackupTrackRef.fromTrack(track), offsetMs = l.offsetMs)
            } + pendingEntries
                .filter { it.entryType == ENTRY_LYRICS_OFFSET && it.lyricsOffsetMs != 0L }
                .map { BackupLyricsOffset(track = it.toTrackRef(), offsetMs = it.lyricsOffsetMs) }

            val playStats = tracks
                .filter { it.playCount > 0 || it.lastPlayedAt > 0L }
                .map { t ->
                    BackupPlayStat(
                        track = BackupTrackRef.fromTrack(t),
                        playCount = t.playCount,
                        lastPlayedAt = t.lastPlayedAt
                    )
                } + pendingEntries
                .filter { it.entryType == ENTRY_PLAY_STAT && (it.playCount > 0 || it.lastPlayedAt > 0L) }
                .map {
                    BackupPlayStat(
                        track = it.toTrackRef(),
                        playCount = it.playCount,
                        lastPlayedAt = it.lastPlayedAt
                    )
                }

            val appSettings = settingsStore?.let { store ->
                val persisted = store.settingsFlow.first()
                BackupAppSettings(
                    eqEnabled = persisted.snapshot.eqEnabled,
                    bandsPayload = encodeBandsPayload(persisted.snapshot.bands),
                    bassBoost = persisted.snapshot.bassBoost,
                    treble = persisted.snapshot.treble,
                    preAmpDb = persisted.snapshot.preAmpDb,
                    stereoWidth = persisted.snapshot.stereoWidth,
                    activePresetId = persisted.activePresetId,
                    shuffleEnabled = persisted.shuffleEnabled,
                    repeatMode = persisted.repeatMode,
                    onlineLyricsEnabled = persisted.onlineLyricsEnabled,
                    lyricsOverlayEnabled = persisted.lyricsOverlayEnabled,
                    minTrackDurationSec = persisted.minTrackDurationSec,
                    artistSeparatorsRaw = persisted.artistSeparatorsRaw,
                    crossfadeDurationSec = persisted.crossfadeDurationSec,
                    crossfadeAutoAdvanceOnly = persisted.crossfadeAutoAdvanceOnly,
                    replayGainMode = persisted.replayGainMode,
                    playbackSpeed = persisted.playbackSpeed,
                    playbackPitch = persisted.playbackPitch,
                    skipSilenceEnabled = persisted.skipSilenceEnabled,
                    reduceEffects = persisted.reduceEffects,
                    autoCheckUpdates = persisted.autoCheckUpdates
                )
            }

            val payload = KsMusicBackupPayload(
                appVersion = appVersion,
                exportedAtMs = System.currentTimeMillis(),
                playlists = backupPlaylists,
                favorites = favorites,
                customEqPresets = presets,
                outputProfiles = profiles,
                lyricsOffsets = lyricsOffsets,
                playStats = playStats,
                settings = appSettings
            )
            BackupJsonCodec.encode(payload)
        }

    fun validateBackupJson(rawJson: String): BackupParseResult =
        BackupJsonCodec.decodeAndValidate(rawJson)

    /**
     * Restores a validated backup in ONE Room transaction on Dispatchers.IO,
     * then updates DataStore settings without ever auto-enabling YouTube Music.
     */
    suspend fun restoreBackup(
        payload: KsMusicBackupPayload,
        mode: RestoreMode
    ): BackupRestoreSummary = withContext(Dispatchers.IO) {
        val trackDao = database.trackDao()
        val presetDao = database.eqPresetDao()
        val outputProfileDao = database.outputProfileDao()
        val playlistDao = database.playlistDao()
        val lyricsDao = database.lyricsDao()
        val pendingDao = database.pendingBackupDao()

        var remappedActivePresetId: String? = payload.settings?.activePresetId
        val matchedTrackKeys = HashSet<String>()
        val unmatchedTrackKeys = HashSet<String>()
        var playlistsRestored = 0
        var presetsRestored = 0
        var profilesRestored = 0

        database.withTransaction {
            val allTracks = trackDao.getAllTracksSnapshot()
            val matcher = BackupTrackMatcher.IndexedMatcher(allTracks)

            if (mode == RestoreMode.REPLACE) {
                playlistDao.deleteAllPlaylists()
                pendingDao.deleteAll()
                presetDao.deleteAllPresets()
                outputProfileDao.deleteAllProfiles()
                trackDao.resetAllUserTrackMetadata()
                lyricsDao.resetAllOffsets()
            }

            // 1. Custom EQ presets (track oldId -> newId for output profiles & activePresetId)
            val existingPresets = presetDao.getAllPresetsSnapshot()
            val presetIdRemap = HashMap<String, String>()
            for (preset in payload.customEqPresets) {
                val duplicate = if (mode == RestoreMode.MERGE) {
                    existingPresets.firstOrNull {
                        it.name.equals(preset.name, ignoreCase = true) &&
                            it.bandsPayload == preset.bandsPayload
                    }
                } else {
                    null
                }
                val resolvedId = if (duplicate != null) {
                    duplicate.id
                } else {
                    presetsRestored++
                    presetDao.insertPreset(
                        EqPresetEntity(
                            name = preset.name,
                            bandsPayload = preset.bandsPayload,
                            bassBoost = preset.bassBoost,
                            treble = preset.treble,
                            preAmpDb = preset.preAmpDb,
                            stereoWidth = preset.stereoWidth,
                            createdAt = preset.createdAt
                        )
                    )
                }
                if (preset.originalId > 0L) {
                    presetIdRemap["custom_${preset.originalId}"] = "custom_$resolvedId"
                }
            }
            if (remappedActivePresetId != null && presetIdRemap.containsKey(remappedActivePresetId)) {
                remappedActivePresetId = presetIdRemap[remappedActivePresetId]
            }

            // 2. Output profiles
            for (profile in payload.outputProfiles) {
                val mappedPresetId = presetIdRemap[profile.presetId] ?: profile.presetId
                outputProfileDao.upsertProfile(
                    OutputProfileEntity(
                        outputKey = profile.outputKey,
                        outputType = profile.outputType,
                        displayName = profile.displayName,
                        presetId = mappedPresetId,
                        presetName = profile.presetName,
                        updatedAt = profile.updatedAt
                    )
                )
                profilesRestored++
            }

            val pendingToInsert = mutableListOf<PendingBackupEntryEntity>()

            // 3. Playlists (preserving track order, keeping unmatched entries for later import)
            val existingPlaylistsByName = playlistDao.getAllPlaylistsSnapshot()
                .associateBy { it.name.lowercase() }
            val now = System.currentTimeMillis()

            for (backupPlaylist in payload.playlists) {
                val existingPl = if (mode == RestoreMode.MERGE) {
                    existingPlaylistsByName[backupPlaylist.name.lowercase()]
                } else {
                    null
                }
                val playlistId = existingPl?.id ?: playlistDao.insertPlaylist(
                    PlaylistEntity(
                        name = backupPlaylist.name,
                        createdAt = backupPlaylist.createdAt
                    )
                )
                playlistsRestored++

                val baseOrder = if (existingPl != null) {
                    playlistDao.getMaxSortOrder(playlistId) + 1
                } else {
                    0
                }
                val refsToUpsert = mutableListOf<PlaylistTrackCrossRef>()
                val seenTrackIdsInPlaylist = HashSet<Long>()

                backupPlaylist.tracks.forEachIndexed { idx, ref ->
                    val matched = matcher.findMatch(ref)
                    val key = ref.canonicalIdentityKey()
                    if (matched != null) {
                        matchedTrackKeys.add(key)
                        if (seenTrackIdsInPlaylist.add(matched.id)) {
                            refsToUpsert.add(
                                PlaylistTrackCrossRef(
                                    playlistId = playlistId,
                                    trackId = matched.id,
                                    sortOrder = baseOrder + idx,
                                    addedAt = now
                                )
                            )
                        }
                    } else {
                        unmatchedTrackKeys.add(key)
                        pendingToInsert.add(
                            PendingBackupEntryEntity(
                                entryType = ENTRY_PLAYLIST_TRACK,
                                playlistId = playlistId,
                                sortOrder = baseOrder + idx,
                                contentUri = ref.contentUri,
                                remoteVideoId = ref.remoteVideoId,
                                normalizedTitle = ref.normalizedTitle,
                                normalizedArtist = ref.normalizedArtist,
                                durationMs = ref.durationMs,
                                createdAt = now
                            )
                        )
                    }
                }
                if (refsToUpsert.isNotEmpty()) {
                    if (existingPl != null) {
                        refsToUpsert.forEach { playlistDao.addTrackToPlaylist(it) }
                    } else {
                        playlistDao.upsertCrossRefs(refsToUpsert)
                    }
                }
            }

            // 4. Favorites
            for (favRef in payload.favorites) {
                val matched = matcher.findMatch(favRef)
                val key = favRef.canonicalIdentityKey()
                if (matched != null) {
                    matchedTrackKeys.add(key)
                    trackDao.setTrackFavorite(matched.id, true)
                } else {
                    unmatchedTrackKeys.add(key)
                    pendingToInsert.add(
                        PendingBackupEntryEntity(
                            entryType = ENTRY_FAVORITE,
                            contentUri = favRef.contentUri,
                            remoteVideoId = favRef.remoteVideoId,
                            normalizedTitle = favRef.normalizedTitle,
                            normalizedArtist = favRef.normalizedArtist,
                            durationMs = favRef.durationMs,
                            isFavorite = true,
                            createdAt = now
                        )
                    )
                }
            }

            // 5. Play counts & last played timestamps
            for (stat in payload.playStats) {
                val matched = matcher.findMatch(stat.track)
                val key = stat.track.canonicalIdentityKey()
                if (matched != null) {
                    matchedTrackKeys.add(key)
                    val newCount = if (mode == RestoreMode.REPLACE) {
                        stat.playCount
                    } else {
                        maxOf(matched.playCount, stat.playCount)
                    }
                    val newLastPlayed = if (mode == RestoreMode.REPLACE) {
                        stat.lastPlayedAt
                    } else {
                        maxOf(matched.lastPlayedAt, stat.lastPlayedAt)
                    }
                    trackDao.updateTrackPlayStats(matched.id, newCount, newLastPlayed)
                } else {
                    unmatchedTrackKeys.add(key)
                    pendingToInsert.add(
                        PendingBackupEntryEntity(
                            entryType = ENTRY_PLAY_STAT,
                            contentUri = stat.track.contentUri,
                            remoteVideoId = stat.track.remoteVideoId,
                            normalizedTitle = stat.track.normalizedTitle,
                            normalizedArtist = stat.track.normalizedArtist,
                            durationMs = stat.track.durationMs,
                            playCount = stat.playCount,
                            lastPlayedAt = stat.lastPlayedAt,
                            createdAt = now
                        )
                    )
                }
            }

            // 6. Per-track lyrics offsets (excluding cached lyrics text)
            for (offsetEntry in payload.lyricsOffsets) {
                val matched = matcher.findMatch(offsetEntry.track)
                val key = offsetEntry.track.canonicalIdentityKey()
                if (matched != null) {
                    matchedTrackKeys.add(key)
                    applyLyricsOffset(lyricsDao, matched.id, offsetEntry.offsetMs)
                } else {
                    unmatchedTrackKeys.add(key)
                    pendingToInsert.add(
                        PendingBackupEntryEntity(
                            entryType = ENTRY_LYRICS_OFFSET,
                            contentUri = offsetEntry.track.contentUri,
                            remoteVideoId = offsetEntry.track.remoteVideoId,
                            normalizedTitle = offsetEntry.track.normalizedTitle,
                            normalizedArtist = offsetEntry.track.normalizedArtist,
                            durationMs = offsetEntry.track.durationMs,
                            lyricsOffsetMs = offsetEntry.offsetMs,
                            createdAt = now
                        )
                    )
                }
            }

            if (pendingToInsert.isNotEmpty()) {
                pendingDao.insertAll(pendingToInsert)
            }
        }

        // 7. DataStore settings (NEVER auto-enables YT Music toggle)
        val restoredSettings = payload.settings
        if (restoredSettings != null && settingsStore != null) {
            settingsStore.applyRestoredSettings(
                eqEnabled = restoredSettings.eqEnabled,
                bandsPayload = restoredSettings.bandsPayload,
                bassBoost = restoredSettings.bassBoost,
                treble = restoredSettings.treble,
                preAmpDb = restoredSettings.preAmpDb,
                stereoWidth = restoredSettings.stereoWidth,
                activePresetId = remappedActivePresetId,
                shuffleEnabled = restoredSettings.shuffleEnabled,
                repeatMode = restoredSettings.repeatMode,
                onlineLyricsEnabled = restoredSettings.onlineLyricsEnabled,
                lyricsOverlayEnabled = restoredSettings.lyricsOverlayEnabled,
                minTrackDurationSec = restoredSettings.minTrackDurationSec,
                artistSeparatorsRaw = restoredSettings.artistSeparatorsRaw,
                crossfadeDurationSec = restoredSettings.crossfadeDurationSec,
                crossfadeAutoAdvanceOnly = restoredSettings.crossfadeAutoAdvanceOnly,
                replayGainMode = restoredSettings.replayGainMode,
                playbackSpeed = restoredSettings.playbackSpeed,
                playbackPitch = restoredSettings.playbackPitch,
                skipSilenceEnabled = restoredSettings.skipSilenceEnabled,
                reduceEffects = restoredSettings.reduceEffects,
                autoCheckUpdates = restoredSettings.autoCheckUpdates
            )
        }

        // Remove any key from unmatched if it somehow matched elsewhere
        unmatchedTrackKeys.removeAll(matchedTrackKeys)

        BackupRestoreSummary(
            playlistsRestored = playlistsRestored,
            tracksMatched = matchedTrackKeys.size,
            tracksUnmatched = unmatchedTrackKeys.size,
            presetsRestored = presetsRestored,
            outputProfilesRestored = profilesRestored
        )
    }

    /**
     * Resolves any previously unmatched backup entries against newly imported tracks.
     * Fast no-op when there are no pending entries.
     */
    suspend fun resolvePendingEntriesAgainstLibrary(): Int = withContext(Dispatchers.IO) {
        val pendingDao = database.pendingBackupDao()
        val pending = pendingDao.getAllPending()
        if (pending.isEmpty()) return@withContext 0

        val allTracks = database.trackDao().getAllTracksSnapshot()
        if (allTracks.isEmpty()) return@withContext 0
        val matcher = BackupTrackMatcher.IndexedMatcher(allTracks)

        val resolvedIds = mutableListOf<Long>()
        database.withTransaction {
            val trackDao = database.trackDao()
            val playlistDao = database.playlistDao()
            val lyricsDao = database.lyricsDao()
            val now = System.currentTimeMillis()

            for (entry in pending) {
                val matched = matcher.findMatch(entry.toTrackRef()) ?: continue
                when (entry.entryType) {
                    ENTRY_PLAYLIST_TRACK -> {
                        val pid = entry.playlistId
                        if (pid != null) {
                            playlistDao.addTrackToPlaylist(
                                PlaylistTrackCrossRef(
                                    playlistId = pid,
                                    trackId = matched.id,
                                    sortOrder = entry.sortOrder,
                                    addedAt = now
                                )
                            )
                        }
                    }
                    ENTRY_FAVORITE -> {
                        if (entry.isFavorite) {
                            trackDao.setTrackFavorite(matched.id, true)
                        }
                    }
                    ENTRY_PLAY_STAT -> {
                        val latest = trackDao.getTrackById(matched.id) ?: matched
                        trackDao.updateTrackPlayStats(
                            trackId = matched.id,
                            playCount = maxOf(latest.playCount, entry.playCount),
                            lastPlayedAt = maxOf(latest.lastPlayedAt, entry.lastPlayedAt)
                        )
                    }
                    ENTRY_LYRICS_OFFSET -> {
                        if (entry.lyricsOffsetMs != 0L) {
                            applyLyricsOffset(lyricsDao, matched.id, entry.lyricsOffsetMs)
                        }
                    }
                }
                resolvedIds.add(entry.id)
            }

            if (resolvedIds.isNotEmpty()) {
                pendingDao.deleteByIds(resolvedIds)
            }
        }
        resolvedIds.size
    }

    private suspend fun applyLyricsOffset(
        lyricsDao: com.example.data.LyricsDao,
        trackId: Long,
        offsetMs: Long
    ) {
        val existing = lyricsDao.getLyricsForTrack(trackId)
        if (existing != null) {
            lyricsDao.updateOffsetMs(trackId, offsetMs)
        } else {
            lyricsDao.upsertLyrics(
                LyricsEntity(
                    trackId = trackId,
                    synced = false,
                    text = "",
                    offsetMs = offsetMs,
                    source = "BackupOffset"
                )
            )
        }
    }

    private fun PendingBackupEntryEntity.toTrackRef(): BackupTrackRef = BackupTrackRef(
        contentUri = contentUri,
        remoteVideoId = remoteVideoId,
        title = normalizedTitle,
        artist = normalizedArtist,
        durationMs = durationMs
    )
}

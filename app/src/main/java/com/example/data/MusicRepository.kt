package com.example.data

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.example.audio.DemoTrackSynthesizer
import com.example.audio.DspParameterSnapshot
import com.example.audio.LocalAudioImporter
import com.example.audio.encodeBandsPayload
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

data class LibraryImportReport(
    val addedCount: Int,
    val duplicateCount: Int,
    val skippedUnsupported: Int
)

class MusicRepository(context: Context) {
    private val appContext = context.applicationContext
    private val database = KsMusicDatabase.getInstance(appContext)
    private val trackDao = database.trackDao()
    private val presetDao = database.eqPresetDao()
    private val queueDao = database.queueDao()
    val lyricsDao = database.lyricsDao()
    private val playlistDao = database.playlistDao()
    private val outputProfileDao = database.outputProfileDao()
    val settingsStore = AudioSettingsStore(appContext)
    val backupManager = com.example.backup.BackupRestoreManager(database, settingsStore)
    val demoSynthesizer = DemoTrackSynthesizer(appContext)
    private val localImporter = LocalAudioImporter(appContext)

    val allTracks: Flow<List<TrackEntity>> = trackDao.observeAllTracks()
    val recentlyPlayed: Flow<List<TrackEntity>> = trackDao.observeRecentlyPlayed()
    val favoriteTracks: Flow<List<TrackEntity>> = trackDao.observeFavoriteTracks()
    val mostPlayedTracks: Flow<List<TrackEntity>> = trackDao.observeMostPlayed()
    val customPresets: Flow<List<EqPresetEntity>> = presetDao.observeCustomPresets()
    val allPlaylists: Flow<List<PlaylistEntity>> = playlistDao.observeAllPlaylists()
    val allPlaylistCrossRefs: Flow<List<PlaylistTrackCrossRef>> = playlistDao.observeAllCrossRefs()
    val outputProfiles: Flow<List<OutputProfileEntity>> = outputProfileDao.observeAllProfiles()

    suspend fun seedDemoTracksAndStartSynthesis(scope: CoroutineScope) {
        val now = System.currentTimeMillis()
        val demoEntities = DemoTrackSynthesizer.DEMO_SPECS.mapIndexed { idx, spec ->
            TrackEntity(
                contentUri = demoSynthesizer.getTrackUri(spec),
                title = spec.title,
                artist = spec.artist,
                album = spec.album,
                durationMs = spec.durationMs,
                audioFormat = "WAV",
                artworkPath = null,
                artworkResName = spec.artworkResName,
                isDemo = true,
                demoKey = spec.key,
                addedAt = now - (idx * 1000L),
                lastPlayedAt = if (idx == 0) now else 0L,
                genre = spec.genre,
                folderName = "Studio Masters",
                isFavorite = idx == 0
            )
        }
        trackDao.insertIgnoreAll(demoEntities)
        // Ensure upgraded v1->v2 installs also get accurate demo genres/folders
        DemoTrackSynthesizer.DEMO_SPECS.forEach { spec ->
            trackDao.updateDemoMetadata(spec.key, spec.genre, "Studio Masters")
        }
        demoSynthesizer.startBackgroundSynthesis(scope)
    }

    suspend fun ensureTrackPlayable(track: TrackEntity): Boolean {
        return if (track.isDemo && track.demoKey != null) {
            demoSynthesizer.ensureTrackReady(track.demoKey) != null
        } else {
            true
        }
    }

    suspend fun importAudioFiles(uris: List<Uri>): LibraryImportReport {
        val extracted = localImporter.extractTracksFromFileUris(uris)
        return insertDeduplicated(extracted.addedTracks, extracted.skippedUnsupported)
    }

    suspend fun importAudioFolder(treeUri: Uri): LibraryImportReport {
        val extracted = localImporter.extractTracksFromFolderTree(treeUri)
        return insertDeduplicated(extracted.addedTracks, extracted.skippedUnsupported)
    }

    private suspend fun insertDeduplicated(
        candidates: List<TrackEntity>,
        skippedUnsupported: Int
    ): LibraryImportReport {
        if (candidates.isEmpty()) {
            return LibraryImportReport(0, 0, skippedUnsupported)
        }
        val rowIds = trackDao.insertIgnoreAll(candidates)
        val added = rowIds.count { it != -1L }
        val duplicates = rowIds.count { it == -1L }
        if (added > 0) {
            backupManager.resolvePendingEntriesAgainstLibrary()
        }
        return LibraryImportReport(
            addedCount = added,
            duplicateCount = duplicates,
            skippedUnsupported = skippedUnsupported
        )
    }

    suspend fun resolvePendingBackupEntries(): Int =
        backupManager.resolvePendingEntriesAgainstLibrary()

    suspend fun markTrackPlayed(trackId: Long) {
        trackDao.markTrackPlayed(trackId, System.currentTimeMillis())
    }

    suspend fun setTrackFavorite(trackId: Long, isFavorite: Boolean) {
        trackDao.setTrackFavorite(trackId, isFavorite)
    }

    suspend fun deleteImportedTrack(trackId: Long) {
        trackDao.deleteImportedTrack(trackId)
    }

    // --- Queue Persistence ---

    suspend fun persistQueue(tracks: List<TrackEntity>, currentIndex: Int, positionMs: Long) {
        val now = System.currentTimeMillis()
        val items = tracks.mapIndexed { idx, track ->
            QueueItemEntity(position = idx, trackId = track.id, addedAt = now)
        }
        queueDao.replaceQueue(items)
        settingsStore.saveQueuePosition(currentIndex, positionMs)
    }

    suspend fun loadPersistedQueue(): List<TrackEntity> {
        val queueItems = queueDao.getQueueSnapshot()
        if (queueItems.isEmpty()) return emptyList()
        val trackMap = trackDao.getAllTracksSnapshot().associateBy { it.id }
        return queueItems.mapNotNull { trackMap[it.trackId] }
    }

    // --- Playlists CRUD ---

    fun observeTracksForPlaylist(playlistId: Long): Flow<List<TrackEntity>> =
        playlistDao.observeTracksForPlaylist(playlistId)

    suspend fun createPlaylist(name: String, initialTrackIds: List<Long> = emptyList()): Long {
        val playlistId = playlistDao.insertPlaylist(
            PlaylistEntity(name = name.trim(), createdAt = System.currentTimeMillis())
        )
        if (initialTrackIds.isNotEmpty()) {
            playlistDao.replacePlaylistOrder(playlistId, initialTrackIds)
        }
        return playlistId
    }

    suspend fun renamePlaylist(playlistId: Long, newName: String) {
        playlistDao.renamePlaylist(playlistId, newName.trim())
    }

    suspend fun deletePlaylist(playlistId: Long) {
        playlistDao.deletePlaylist(playlistId)
    }

    suspend fun addTrackToPlaylist(playlistId: Long, trackId: Long): Boolean {
        val nextOrder = playlistDao.getMaxSortOrder(playlistId) + 1
        val rowId = playlistDao.addTrackToPlaylist(
            PlaylistTrackCrossRef(
                playlistId = playlistId,
                trackId = trackId,
                sortOrder = nextOrder,
                addedAt = System.currentTimeMillis()
            )
        )
        return rowId != -1L
    }

    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: Long) {
        playlistDao.removeTrackFromPlaylist(playlistId, trackId)
    }

    suspend fun reorderPlaylistTracks(playlistId: Long, orderedTrackIds: List<Long>) {
        playlistDao.replacePlaylistOrder(playlistId, orderedTrackIds)
    }

    // --- Custom EQ Presets ---

    suspend fun saveCustomPreset(name: String, snapshot: DspParameterSnapshot): Long {
        val entity = EqPresetEntity(
            name = name.trim(),
            bandsPayload = encodeBandsPayload(snapshot.bands),
            bassBoost = snapshot.bassBoost,
            treble = snapshot.treble,
            preAmpDb = snapshot.preAmpDb,
            stereoWidth = snapshot.stereoWidth,
            createdAt = System.currentTimeMillis()
        )
        return presetDao.insertPreset(entity)
    }

    suspend fun renameCustomPreset(id: Long, newName: String) {
        presetDao.renamePreset(id, newName.trim())
    }

    suspend fun deleteCustomPreset(id: Long) {
        presetDao.deletePresetById(id)
    }

    // --- Per-Output EQ Profiles ---

    suspend fun getOutputProfile(outputKey: String): OutputProfileEntity? =
        outputProfileDao.getProfileForOutput(outputKey)

    suspend fun linkOutputProfile(
        outputKey: String,
        outputType: String,
        displayName: String,
        presetId: String,
        presetName: String
    ) {
        outputProfileDao.upsertProfile(
            OutputProfileEntity(
                outputKey = outputKey,
                outputType = outputType,
                displayName = displayName,
                presetId = presetId,
                presetName = presetName,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun unlinkOutputProfile(outputKey: String) {
        outputProfileDao.deleteProfile(outputKey)
    }

    // --- Experimental YouTube Music Remote Metadata Tracks ---

    suspend fun upsertRemoteTrack(song: com.example.ytmusic.YtSongResult): TrackEntity {
        trackDao.getTrackByVideoId(song.videoId)?.let { return it }
        val ytUri = com.example.ytmusic.YouTubeMusicExtractorService.buildYtMediaUri(song.videoId)
        trackDao.getTrackByContentUri(ytUri)?.let { return it }

        val entity = TrackEntity(
            contentUri = ytUri,
            title = song.title,
            artist = song.artist,
            album = song.album.ifBlank { "YouTube Music" },
            durationMs = song.durationMs,
            audioFormat = "YT",
            artworkPath = null,
            artworkResName = null,
            isDemo = false,
            genre = "YouTube Music",
            folderName = "YT Music",
            isRemote = true,
            remoteVideoId = song.videoId,
            thumbnailUrl = song.thumbnailUrl
        )
        val insertedId = trackDao.insertIgnore(entity)
        return if (insertedId > 0L) {
            backupManager.resolvePendingEntriesAgainstLibrary()
            trackDao.getTrackById(insertedId) ?: entity.copy(id = insertedId)
        } else {
            trackDao.getTrackByContentUri(ytUri) ?: entity
        }
    }

    /**
     * Inserts/deduplicates remote YouTube Music metadata tracks by videoId and attaches them
     * in order to a new or existing playlist inside a single Room transaction on Dispatchers.IO.
     */
    suspend fun importRemoteSongsIntoPlaylist(
        playlistName: String,
        songs: List<com.example.ytmusic.YtSongResult>,
        existingPlaylistId: Long? = null
    ): Pair<Long, List<TrackEntity>> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        var targetPlaylistId = existingPlaylistId ?: -1L
        val resolvedTracks = ArrayList<TrackEntity>(songs.size)

        database.withTransaction {
            if (targetPlaylistId <= 0L) {
                targetPlaylistId = playlistDao.insertPlaylist(
                    PlaylistEntity(
                        name = playlistName.trim().ifBlank { "YouTube Playlist" },
                        createdAt = now
                    )
                )
            }
            var nextSortOrder = playlistDao.getMaxSortOrder(targetPlaylistId) + 1
            val seenVideoIds = HashSet<String>()

            for (song in songs) {
                if (!seenVideoIds.add(song.videoId)) continue
                val ytUri = com.example.ytmusic.YouTubeMusicExtractorService.buildYtMediaUri(song.videoId)
                val existing = trackDao.getTrackByVideoId(song.videoId)
                    ?: trackDao.getTrackByContentUri(ytUri)
                val resolved = if (existing != null) {
                    existing
                } else {
                    val entity = TrackEntity(
                        contentUri = ytUri,
                        title = song.title,
                        artist = song.artist,
                        album = song.album.ifBlank { playlistName.ifBlank { "YouTube Music" } },
                        durationMs = song.durationMs,
                        audioFormat = "YT",
                        artworkPath = null,
                        artworkResName = null,
                        isDemo = false,
                        genre = "YouTube Music",
                        folderName = "YT Music",
                        isRemote = true,
                        remoteVideoId = song.videoId,
                        thumbnailUrl = song.thumbnailUrl
                    )
                    val insertedId = trackDao.insertIgnore(entity)
                    if (insertedId > 0L) {
                        entity.copy(id = insertedId)
                    } else {
                        trackDao.getTrackByContentUri(ytUri) ?: entity
                    }
                }
                if (resolved.id > 0L) {
                    playlistDao.addTrackToPlaylist(
                        PlaylistTrackCrossRef(
                            playlistId = targetPlaylistId,
                            trackId = resolved.id,
                            sortOrder = nextSortOrder++,
                            addedAt = now
                        )
                    )
                    resolvedTracks.add(resolved)
                }
            }
        }
        if (resolvedTracks.isNotEmpty()) {
            backupManager.resolvePendingEntriesAgainstLibrary()
        }
        targetPlaylistId to resolvedTracks
    }
}

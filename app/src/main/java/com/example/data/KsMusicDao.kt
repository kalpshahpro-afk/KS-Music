package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks ORDER BY isDemo DESC, addedAt DESC")
    fun observeAllTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE lastPlayedAt > 0 ORDER BY lastPlayedAt DESC LIMIT 16")
    fun observeRecentlyPlayed(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE isFavorite = 1 ORDER BY lastPlayedAt DESC, title ASC")
    fun observeFavoriteTracks(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE playCount > 0 ORDER BY playCount DESC, lastPlayedAt DESC LIMIT 20")
    fun observeMostPlayed(): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE id = :id LIMIT 1")
    suspend fun getTrackById(id: Long): TrackEntity?

    @Query("SELECT * FROM tracks WHERE remoteVideoId = :videoId LIMIT 1")
    suspend fun getTrackByVideoId(videoId: String): TrackEntity?

    @Query("SELECT * FROM tracks WHERE contentUri = :contentUri LIMIT 1")
    suspend fun getTrackByContentUri(contentUri: String): TrackEntity?

    @Query("SELECT * FROM tracks")
    suspend fun getAllTracksSnapshot(): List<TrackEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(track: TrackEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnoreAll(tracks: List<TrackEntity>): List<Long>

    @Query("UPDATE tracks SET lastPlayedAt = :timestamp, playCount = playCount + 1 WHERE id = :trackId")
    suspend fun markTrackPlayed(trackId: Long, timestamp: Long)

    @Query("UPDATE tracks SET isFavorite = :favorite WHERE id = :trackId")
    suspend fun setTrackFavorite(trackId: Long, favorite: Boolean)

    @Query("UPDATE tracks SET genre = :genre, folderName = :folderName WHERE demoKey = :demoKey")
    suspend fun updateDemoMetadata(demoKey: String, genre: String, folderName: String)

    @Query(
        """
        UPDATE tracks
        SET contentUri = :localUri,
            isRemote = 0,
            audioFormat = :audioFormat,
            artworkPath = :artworkPath,
            folderName = :folderName
        WHERE id = :trackId
        """
    )
    suspend fun markRemoteTrackDownloaded(
        trackId: Long,
        localUri: String,
        audioFormat: String,
        artworkPath: String?,
        folderName: String
    )

    @Query("UPDATE tracks SET playCount = :playCount, lastPlayedAt = :lastPlayedAt WHERE id = :trackId")
    suspend fun updateTrackPlayStats(trackId: Long, playCount: Int, lastPlayedAt: Long)

    @Query("UPDATE tracks SET isFavorite = 0, playCount = 0, lastPlayedAt = 0")
    suspend fun resetAllUserTrackMetadata()

    @Query("DELETE FROM tracks WHERE id = :trackId AND isDemo = 0")
    suspend fun deleteImportedTrack(trackId: Long)
}

@Dao
interface EqPresetDao {
    @Query("SELECT * FROM eq_presets ORDER BY createdAt DESC")
    fun observeCustomPresets(): Flow<List<EqPresetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPreset(preset: EqPresetEntity): Long

    @Query("UPDATE eq_presets SET name = :newName WHERE id = :id")
    suspend fun renamePreset(id: Long, newName: String)

    @Query("SELECT * FROM eq_presets ORDER BY createdAt DESC")
    suspend fun getAllPresetsSnapshot(): List<EqPresetEntity>

    @Query("DELETE FROM eq_presets")
    suspend fun deleteAllPresets()

    @Query("DELETE FROM eq_presets WHERE id = :id")
    suspend fun deletePresetById(id: Long)
}

@Dao
interface QueueDao {
    @Query("SELECT * FROM queue_items ORDER BY position ASC")
    suspend fun getQueueSnapshot(): List<QueueItemEntity>

    @Query("DELETE FROM queue_items")
    suspend fun clearQueue()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertQueueItems(items: List<QueueItemEntity>)

    @Transaction
    suspend fun replaceQueue(items: List<QueueItemEntity>) {
        clearQueue()
        if (items.isNotEmpty()) {
            insertQueueItems(items)
        }
    }
}

@Dao
interface LyricsDao {
    @Query("SELECT * FROM lyrics WHERE trackId = :trackId LIMIT 1")
    fun observeLyricsForTrack(trackId: Long): Flow<LyricsEntity?>

    @Query("SELECT * FROM lyrics WHERE trackId = :trackId LIMIT 1")
    suspend fun getLyricsForTrack(trackId: Long): LyricsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLyrics(lyrics: LyricsEntity)

    @Query("UPDATE lyrics SET offsetMs = :offsetMs WHERE trackId = :trackId")
    suspend fun updateOffsetMs(trackId: Long, offsetMs: Long)

    @Query("SELECT * FROM lyrics WHERE offsetMs != 0")
    suspend fun getAllNonZeroOffsetLyrics(): List<LyricsEntity>

    @Query("UPDATE lyrics SET offsetMs = 0")
    suspend fun resetAllOffsets()

    @Query("DELETE FROM lyrics WHERE trackId = :trackId")
    suspend fun deleteLyrics(trackId: Long)
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun observeAllPlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlist_track_cross_ref ORDER BY playlistId ASC, sortOrder ASC")
    fun observeAllCrossRefs(): Flow<List<PlaylistTrackCrossRef>>

    @Query(
        """
        SELECT tracks.* FROM tracks
        INNER JOIN playlist_track_cross_ref ON tracks.id = playlist_track_cross_ref.trackId
        WHERE playlist_track_cross_ref.playlistId = :playlistId
        ORDER BY playlist_track_cross_ref.sortOrder ASC
        """
    )
    fun observeTracksForPlaylist(playlistId: Long): Flow<List<TrackEntity>>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM playlist_track_cross_ref WHERE playlistId = :playlistId")
    suspend fun getMaxSortOrder(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :newName WHERE id = :id")
    suspend fun renamePlaylist(id: Long, newName: String)

    @Query("SELECT * FROM playlists ORDER BY createdAt ASC")
    suspend fun getAllPlaylistsSnapshot(): List<PlaylistEntity>

    @Query("SELECT * FROM playlist_track_cross_ref ORDER BY playlistId ASC, sortOrder ASC")
    suspend fun getAllCrossRefsSnapshot(): List<PlaylistTrackCrossRef>

    @Query("DELETE FROM playlists")
    suspend fun deleteAllPlaylists()

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTrackToPlaylist(ref: PlaylistTrackCrossRef): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCrossRefs(refs: List<PlaylistTrackCrossRef>)

    @Query("DELETE FROM playlist_track_cross_ref WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: Long)

    @Query("DELETE FROM playlist_track_cross_ref WHERE playlistId = :playlistId")
    suspend fun clearPlaylistTracks(playlistId: Long)

    @Transaction
    suspend fun replacePlaylistOrder(playlistId: Long, orderedTrackIds: List<Long>) {
        clearPlaylistTracks(playlistId)
        val now = System.currentTimeMillis()
        val refs = orderedTrackIds.distinct().mapIndexed { idx, trackId ->
            PlaylistTrackCrossRef(
                playlistId = playlistId,
                trackId = trackId,
                sortOrder = idx,
                addedAt = now
            )
        }
        if (refs.isNotEmpty()) {
            upsertCrossRefs(refs)
        }
    }
}

@Dao
interface OutputProfileDao {
    @Query("SELECT * FROM output_profiles ORDER BY updatedAt DESC")
    fun observeAllProfiles(): Flow<List<OutputProfileEntity>>

    @Query("SELECT * FROM output_profiles WHERE outputKey = :outputKey LIMIT 1")
    suspend fun getProfileForOutput(outputKey: String): OutputProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: OutputProfileEntity)

    @Query("SELECT * FROM output_profiles ORDER BY updatedAt DESC")
    suspend fun getAllProfilesSnapshot(): List<OutputProfileEntity>

    @Query("DELETE FROM output_profiles")
    suspend fun deleteAllProfiles()

    @Query("DELETE FROM output_profiles WHERE outputKey = :outputKey")
    suspend fun deleteProfile(outputKey: String)
}

@Dao
interface PendingBackupDao {
    @Query("SELECT * FROM pending_backup_entries ORDER BY id ASC")
    suspend fun getAllPending(): List<PendingBackupEntryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(entries: List<PendingBackupEntryEntity>)

    @Query("DELETE FROM pending_backup_entries WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("DELETE FROM pending_backup_entries")
    suspend fun deleteAll()
}




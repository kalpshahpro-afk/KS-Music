package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        TrackEntity::class,
        EqPresetEntity::class,
        QueueItemEntity::class,
        LyricsEntity::class,
        PlaylistEntity::class,
        PlaylistTrackCrossRef::class,
        OutputProfileEntity::class,
        PendingBackupEntryEntity::class
    ],
    version = 6,
    exportSchema = false
)
abstract class KsMusicDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun eqPresetDao(): EqPresetDao
    abstract fun queueDao(): QueueDao
    abstract fun lyricsDao(): LyricsDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun outputProfileDao(): OutputProfileDao
    abstract fun pendingBackupDao(): PendingBackupDao

    companion object {
        @Volatile
        private var INSTANCE: KsMusicDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Extend tracks with genre, folderName, parentTreeUri, and isFavorite
                db.execSQL(
                    "ALTER TABLE tracks ADD COLUMN genre TEXT NOT NULL DEFAULT 'Unknown Genre'"
                )
                db.execSQL(
                    "ALTER TABLE tracks ADD COLUMN folderName TEXT NOT NULL DEFAULT 'Studio Masters'"
                )
                db.execSQL(
                    "ALTER TABLE tracks ADD COLUMN parentTreeUri TEXT DEFAULT NULL"
                )
                db.execSQL(
                    "ALTER TABLE tracks ADD COLUMN isFavorite INTEGER NOT NULL DEFAULT 0"
                )

                // Queue persistence table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS queue_items (
                        position INTEGER NOT NULL,
                        trackId INTEGER NOT NULL,
                        addedAt INTEGER NOT NULL,
                        PRIMARY KEY(position)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_queue_items_trackId ON queue_items(trackId)"
                )

                // Cached lyrics table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS lyrics (
                        trackId INTEGER NOT NULL,
                        synced INTEGER NOT NULL,
                        text TEXT NOT NULL,
                        offsetMs INTEGER NOT NULL,
                        source TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        PRIMARY KEY(trackId)
                    )
                    """.trimIndent()
                )

                // Playlists table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS playlists (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        name TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                // Playlist <-> Track join table with ordering and cascade deletes
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS playlist_track_cross_ref (
                        playlistId INTEGER NOT NULL,
                        trackId INTEGER NOT NULL,
                        sortOrder INTEGER NOT NULL,
                        addedAt INTEGER NOT NULL,
                        PRIMARY KEY(playlistId, trackId),
                        FOREIGN KEY(playlistId) REFERENCES playlists(id) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(trackId) REFERENCES tracks(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_playlist_track_cross_ref_playlistId ON playlist_track_cross_ref(playlistId)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_playlist_track_cross_ref_trackId ON playlist_track_cross_ref(trackId)"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS output_profiles (
                        outputKey TEXT NOT NULL,
                        outputType TEXT NOT NULL,
                        displayName TEXT NOT NULL,
                        presetId TEXT NOT NULL,
                        presetName TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        PRIMARY KEY(outputKey)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE tracks ADD COLUMN isRemote INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE tracks ADD COLUMN remoteVideoId TEXT DEFAULT NULL"
                )
                db.execSQL(
                    "ALTER TABLE tracks ADD COLUMN thumbnailUrl TEXT DEFAULT NULL"
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_lastPlayedAt ON tracks(lastPlayedAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_playCount ON tracks(playCount)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_addedAt ON tracks(addedAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_album ON tracks(album)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_artist ON tracks(artist)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tracks_remoteVideoId ON tracks(remoteVideoId)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS pending_backup_entries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        entryType TEXT NOT NULL,
                        playlistId INTEGER DEFAULT NULL,
                        sortOrder INTEGER NOT NULL,
                        contentUri TEXT DEFAULT NULL,
                        remoteVideoId TEXT DEFAULT NULL,
                        normalizedTitle TEXT NOT NULL,
                        normalizedArtist TEXT NOT NULL,
                        durationMs INTEGER NOT NULL,
                        isFavorite INTEGER NOT NULL,
                        playCount INTEGER NOT NULL,
                        lastPlayedAt INTEGER NOT NULL,
                        lyricsOffsetMs INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL,
                        FOREIGN KEY(playlistId) REFERENCES playlists(id) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_pending_backup_entries_playlistId ON pending_backup_entries(playlistId)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_pending_backup_entries_contentUri ON pending_backup_entries(contentUri)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_pending_backup_entries_remoteVideoId ON pending_backup_entries(remoteVideoId)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_pending_backup_entries_normalizedTitle_normalizedArtist ON pending_backup_entries(normalizedTitle, normalizedArtist)"
                )
            }
        }

        fun getInstance(context: Context): KsMusicDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    KsMusicDatabase::class.java,
                    "ks_music_offline.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6
                    )
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

package com.example.data

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Immutable
@Entity(
    tableName = "queue_items",
    indices = [Index(value = ["trackId"])]
)
data class QueueItemEntity(
    @PrimaryKey val position: Int,
    val trackId: Long,
    val addedAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(
    tableName = "lyrics"
)
data class LyricsEntity(
    @PrimaryKey val trackId: Long,
    val synced: Boolean,
    val text: String,
    val offsetMs: Long = 0L,
    val source: String,
    val updatedAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(
    tableName = "playlist_track_cross_ref",
    primaryKeys = ["playlistId", "trackId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["playlistId"]),
        Index(value = ["trackId"])
    ]
)
data class PlaylistTrackCrossRef(
    val playlistId: Long,
    val trackId: Long,
    val sortOrder: Int,
    val addedAt: Long = System.currentTimeMillis()
)

@Immutable
@Entity(tableName = "output_profiles")
data class OutputProfileEntity(
    @PrimaryKey val outputKey: String,
    val outputType: String,
    val displayName: String,
    val presetId: String,
    val presetName: String,
    val updatedAt: Long = System.currentTimeMillis()
)



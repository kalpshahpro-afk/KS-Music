package com.example.data

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Immutable
@Entity(
    tableName = "tracks",
    indices = [
        Index(value = ["contentUri"], unique = true),
        Index(value = ["lastPlayedAt"]),
        Index(value = ["playCount"]),
        Index(value = ["addedAt"]),
        Index(value = ["album"]),
        Index(value = ["artist"]),
        Index(value = ["remoteVideoId"])
    ]
)
data class TrackEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val contentUri: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val audioFormat: String,
    val artworkPath: String? = null,
    val artworkResName: String? = null,
    val isDemo: Boolean = false,
    val demoKey: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
    val lastPlayedAt: Long = 0L,
    val playCount: Int = 0,
    val genre: String = "Unknown Genre",
    val folderName: String = "Studio Masters",
    val parentTreeUri: String? = null,
    val isFavorite: Boolean = false,
    val isRemote: Boolean = false,
    val remoteVideoId: String? = null,
    val thumbnailUrl: String? = null
)

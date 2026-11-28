package com.example.data

import androidx.compose.runtime.Immutable
import androidx.room.Entity
import androidx.room.PrimaryKey

@Immutable
@Entity(tableName = "eq_presets")
data class EqPresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val bandsPayload: String,
    val bassBoost: Float,
    val treble: Float,
    val preAmpDb: Float,
    val stereoWidth: Float,
    val createdAt: Long = System.currentTimeMillis()
)

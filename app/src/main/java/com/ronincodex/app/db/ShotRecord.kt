package com.ronincodex.app.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "shot_records")
data class ShotRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMillis: Long,
    val weapon: String,
    val bodyPart: String,
    val damage: Int
)

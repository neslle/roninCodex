package com.ronincodex.app.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface ShotDao {

    @Insert
    suspend fun insert(record: ShotRecord)

    @Query(
        """
        SELECT weapon, bodyPart,
               COUNT(*) AS shots,
               AVG(damage) AS avgDamage,
               MIN(damage) AS minDamage,
               MAX(damage) AS maxDamage
        FROM shot_records
        GROUP BY weapon, bodyPart
        ORDER BY weapon, bodyPart
        """
    )
    suspend fun aggregates(): List<ShotAggregate>

    @Query("SELECT * FROM shot_records ORDER BY timestampMillis ASC")
    suspend fun all(): List<ShotRecord>
}

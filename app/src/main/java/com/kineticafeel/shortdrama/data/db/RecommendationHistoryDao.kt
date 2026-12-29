package com.kineticafeel.shortdrama.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/** Separate from expiring response caches and ordinary Feed playback history. */
@Entity(tableName = "recommendation_history", primaryKeys = ["owner", "dramaId"])
data class RecommendationHistoryEntity(
    val owner: String,
    val dramaId: String,
    val startedAt: Long,
)

@Dao
interface RecommendationHistoryDao {
    @Query("SELECT dramaId FROM recommendation_history WHERE owner = :owner")
    suspend fun startedIds(owner: String): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entry: RecommendationHistoryEntity)
}

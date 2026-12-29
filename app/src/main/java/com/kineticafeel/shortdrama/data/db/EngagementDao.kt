package com.kineticafeel.shortdrama.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** One row per favorite or episode like; also a durable desired-state outbox. */
@Entity(tableName = "engagement_state")
data class EngagementEntity(
    @PrimaryKey val key: String,
    val dramaId: String,
    /** 0 = whole-drama favorite; positive = episode number for likes. */
    val episodeIndex: Int,
    val episodeId: String? = null,
    val selected: Boolean,
    val count: Long? = null,
    val pending: Boolean = false,
    /** Local choices (including legacy favorites) survive remote reads. */
    val localChoice: Boolean = false,
    val revision: Long = 0,
    val changedAt: Long = 0,
)

@Dao
interface EngagementDao {
    @Query("SELECT * FROM engagement_state WHERE `key` = :key")
    suspend fun get(key: String): EngagementEntity?

    @Query("SELECT * FROM engagement_state WHERE `key` = :key")
    fun observe(key: String): Flow<EngagementEntity?>

    @Query("SELECT * FROM engagement_state WHERE pending = 1 ORDER BY changedAt ASC")
    suspend fun pending(): List<EngagementEntity>

    @Upsert
    suspend fun put(row: EngagementEntity)
}

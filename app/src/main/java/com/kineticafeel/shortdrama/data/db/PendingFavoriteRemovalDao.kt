package com.kineticafeel.shortdrama.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.kineticafeel.shortdrama.data.Drama
import kotlinx.coroutines.flow.Flow

/** A reversible UI removal. The real favorite and its sort timestamp remain untouched. */
@Entity(tableName = "pending_favorite_removal")
data class PendingFavoriteRemoval(
    @PrimaryKey val dramaId: String,
    val title: String,
    val cover: String,
    val totalEpisodes: Int,
    val deadline: Long,
) {
    fun toDrama() = Drama(dramaId, title, totalEpisodes, cover, "", isFavorited = true)
}

@Dao
interface PendingFavoriteRemovalDao {
    @Query("SELECT * FROM pending_favorite_removal ORDER BY deadline ASC, dramaId ASC")
    fun observeAll(): Flow<List<PendingFavoriteRemoval>>

    @Query("SELECT * FROM pending_favorite_removal WHERE dramaId = :id")
    suspend fun get(id: String): PendingFavoriteRemoval?

    @Query("SELECT * FROM pending_favorite_removal WHERE deadline <= :now")
    suspend fun due(now: Long): List<PendingFavoriteRemoval>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(removal: PendingFavoriteRemoval)

    @Query("DELETE FROM pending_favorite_removal WHERE dramaId = :id")
    suspend fun delete(id: String)
}

package com.kineticafeel.shortdrama.data.db

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

data class SavedDramaEntry(
    @Embedded val drama: DramaStateEntity,
    val removalDeadline: Long?,
)

data class WatchedDramaEntry(
    @Embedded val drama: DramaStateEntity,
    val positionMs: Long,
    val durationMs: Long,
)

/** drama_state / episode_progress 两表的读写入口。 */
@Dao
interface PlaybackDao {

    /* ----------------------------- drama_state ----------------------------- */

    @Query("SELECT * FROM drama_state WHERE dramaId = :dramaId")
    suspend fun getDramaState(dramaId: String): DramaStateEntity?

    @Query("SELECT * FROM drama_state WHERE dramaId = :dramaId")
    fun observeDramaState(dramaId: String): Flow<DramaStateEntity?>

    /** 个人页用：收藏过的剧（最近优先）。 */
    @Query("SELECT * FROM drama_state WHERE favorited = 1 ORDER BY updatedAt DESC")
    fun observeFavorited(): Flow<List<DramaStateEntity>>

    /** One snapshot prevents a committed card flashing back between two independent flows. */
    @Query("""SELECT d.*, p.deadline AS removalDeadline FROM drama_state d
        LEFT JOIN pending_favorite_removal p ON p.dramaId = d.dramaId
        WHERE d.favorited = 1 ORDER BY d.updatedAt DESC, d.dramaId ASC""")
    fun observeSavedWithPendingRemovals(): Flow<List<SavedDramaEntry>>

    /** 个人页用：点赞过的剧（最近优先）。 */
    @Query("""SELECT * FROM drama_state WHERE liked = 1 OR EXISTS (
        SELECT 1 FROM engagement_state e WHERE e.dramaId = drama_state.dramaId
        AND e.episodeIndex > 0 AND e.selected = 1) ORDER BY updatedAt DESC""")
    fun observeLiked(): Flow<List<DramaStateEntity>>

    /** 个人页用：看过的剧（最近优先）。 */
    @Query("SELECT * FROM drama_state WHERE watched = 1 ORDER BY updatedAt DESC")
    fun observeWatched(): Flow<List<DramaStateEntity>>

    /** 最近观看的那一集的播放进度，与历史条目一起读取，避免集数和进度错配。 */
    @Query("""SELECT d.*, COALESCE(p.positionMs, 0) AS positionMs,
        COALESCE(p.durationMs, 0) AS durationMs FROM drama_state d
        LEFT JOIN episode_progress p ON p.dramaId = d.dramaId
            AND p.episodeIndex = d.lastEpisodeIndex
        WHERE d.watched = 1 ORDER BY d.updatedAt DESC""")
    fun observeWatchedWithProgress(): Flow<List<WatchedDramaEntry>>

    /** Reminder selection is independent of collection edits and periodic position saves. */
    @Query("SELECT * FROM drama_state WHERE watched = 1 ORDER BY lastWatchedAt DESC, dramaId ASC LIMIT 1")
    suspend fun latestWatchedForReminder(): DramaStateEntity?

    @Query("UPDATE drama_state SET lastWatchedAt = MAX(lastWatchedAt, :watchedAt) WHERE dramaId = :dramaId AND watched = 1")
    suspend fun recordWatchedAt(dramaId: String, watchedAt: Long)

    @Upsert
    suspend fun upsertDramaState(state: DramaStateEntity)

    /* --------------------------- episode_progress -------------------------- */

    @Query("SELECT * FROM episode_progress WHERE dramaId = :dramaId AND episodeIndex = :index")
    suspend fun getEpisodeProgress(dramaId: String, index: Int): EpisodeProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEpisodeProgress(progress: EpisodeProgressEntity)
}

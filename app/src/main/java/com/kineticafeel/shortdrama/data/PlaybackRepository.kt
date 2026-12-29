package com.kineticafeel.shortdrama.data

import android.content.Context
import androidx.room.withTransaction
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.data.db.AppDatabase
import com.kineticafeel.shortdrama.data.db.DramaStateEntity
import com.kineticafeel.shortdrama.data.db.EpisodeProgressEntity
import com.kineticafeel.shortdrama.data.db.PlaybackDao
import com.kineticafeel.shortdrama.data.economy.TaskProgressRepository
import kotlinx.coroutines.flow.Flow

/** drama_state 表的内存视图（看到哪一集 + 已解锁到第几集 + 收藏 / 点赞）。 */
data class DramaState(
    val lastEpisodeIndex: Int = 1,
    val maxUnlockedIndex: Int = 1,
    val favorited: Boolean = false,
    val liked: Boolean = false,
    val watched: Boolean = false,
)

/** 某一集用于恢复播放与进度条的完整缓存快照。 */
data class EpisodePlaybackProgress(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
) {
    val fraction: Float
        get() = if (durationMs > 0L) {
            (positionMs.toDouble() / durationMs).coerceIn(0.0, 1.0).toFloat()
        } else {
            0f
        }
}

private fun DramaStateEntity?.toState(): DramaState =
    if (this == null) DramaState()
    else DramaState(lastEpisodeIndex, maxUnlockedIndex, favorited, liked, watched)

/**
 * 播放相关的本地持久化（Room）。
 *
 * 维护两张表：drama_state（观看/解锁进度 + 收藏 + 点赞 + 短剧展示快照）与
 * episode_progress（集内视频进度）。写收藏/点赞/进集时一并落短剧快照（title/cover/总集数），
 * 这样个人页列表可直接用 Room 行渲染，无需逐条回查网络。
 */
class PlaybackRepository private constructor(
    private val dao: PlaybackDao,
    private val database: AppDatabase,
    /** 播放记录推进时同步累计解锁集数。 */
    private val taskProgress: TaskProgressRepository? = null,
) {

    /* ----------------------------- drama_state ----------------------------- */

    suspend fun loadDrama(dramaId: String): DramaState = dao.getDramaState(dramaId).toState()

    fun observeDrama(dramaId: String): Flow<DramaStateEntity?> = dao.observeDramaState(dramaId)

    fun observeFavorited(): Flow<List<DramaStateEntity>> = dao.observeFavorited()
    fun observeSavedWithPendingRemovals() = dao.observeSavedWithPendingRemovals()
    fun observeLiked(): Flow<List<DramaStateEntity>> = dao.observeLiked()
    fun observeWatched(): Flow<List<DramaStateEntity>> = dao.observeWatched()
    fun observeWatchedWithProgress() = dao.observeWatchedWithProgress()

    /** 取已有行并合并短剧展示快照（title/cover/总集数），无行则新建。 */
    private suspend fun baseRow(drama: Drama): DramaStateEntity {
        val prev = dao.getDramaState(drama.id)
        return (prev ?: DramaStateEntity(drama.id)).copy(
            title = drama.title,
            cover = drama.cover,
            totalEpisodes = drama.episodes,
        )
    }

    /**
     * 记录「看到第 index 集」，解锁集数推进到 max(原值, index)，并标记看过。
     *
     * 解锁任务沿用最高集数增量。累计观看由实际播放采样单独推进。
     *
     * 注：看剧现金奖励仍由播放器右上角环形进度条独立发放，不参与观看集数统计。
     */
    suspend fun saveLastEpisode(drama: Drama, index: Int) {
        val previousMax = database.withTransaction {
            val row = baseRow(drama)
            dao.upsertDramaState(row.copy(
                lastEpisodeIndex = index,
                maxUnlockedIndex = maxOf(row.maxUnlockedIndex, index),
                watched = true,
                updatedAt = now(),
                lastWatchedAt = now(),
            ))
            row.maxUnlockedIndex
        }
        val newlyReached = (index - previousMax).coerceAtLeast(0)
        if (newlyReached > 0) {
            ((previousMax + 1)..index).forEach { episode ->
                ReelPerksAnalytics.episodeUnlock(dramaId = drama.id, episodeIndex = episode)
            }
            taskProgress?.recordEpisodesUnlocked(newlyReached)
        }
    }

    internal suspend fun wasCreditedBeforeWatchTimeChange(dramaId: String, index: Int): Boolean =
        index in 2..(dao.getDramaState(dramaId)?.legacyWatchMaxEpisode ?: 0)

    /** Actual playback/resume only: saving a paused/background position is not a new watch. */
    suspend fun recordWatchedAt(dramaId: String, watchedAt: Long) = dao.recordWatchedAt(dramaId, watchedAt)

    /* --------------------------- episode_progress -------------------------- */

    /** 读取某集缓存的播放位置与总时长；完整播完时位置归零，但保留时长供 UI 初始化。 */
    suspend fun loadProgress(dramaId: String, index: Int): EpisodePlaybackProgress {
        val progress = dao.getEpisodeProgress(dramaId, index) ?: return EpisodePlaybackProgress()
        val position = if (progress.durationMs > 0 && progress.positionMs >= progress.durationMs) {
            0L
        } else {
            progress.positionMs
        }
        return EpisodePlaybackProgress(
            positionMs = position.coerceAtLeast(0L),
            durationMs = progress.durationMs.coerceAtLeast(0L),
        )
    }

    /** 兼容仅需要起播位置的调用。 */
    suspend fun loadPosition(dramaId: String, index: Int): Long =
        loadProgress(dramaId, index).positionMs

    /** 保存某集播放进度；仅完整播完时清零，接近片尾仍保留实际位置。 */
    suspend fun savePosition(dramaId: String, index: Int, positionMs: Long, durationMs: Long) {
        val pos = if (durationMs > 0 && positionMs >= durationMs) 0L else positionMs
        dao.upsertEpisodeProgress(
            EpisodeProgressEntity(
                dramaId = dramaId,
                episodeIndex = index,
                positionMs = pos,
                durationMs = durationMs,
                updatedAt = now(),
            )
        )
    }

    private fun now() = System.currentTimeMillis()

    companion object {
        fun create(context: Context): PlaybackRepository =
            PlaybackRepository(
                dao = AppDatabase.get(context).playbackDao(),
                database = AppDatabase.get(context),
                taskProgress = TaskProgressRepository.get(context),
            )
    }
}

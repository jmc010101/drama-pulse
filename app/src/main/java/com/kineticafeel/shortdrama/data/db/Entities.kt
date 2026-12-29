package com.kineticafeel.shortdrama.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 表 drama_state：每部剧一行，记录观看 / 解锁进度与收藏、点赞状态。
 *
 * 额外存了短剧的展示快照（title/cover/totalEpisodes），这样个人页
 * History/Favorites/Likes 列表能直接用 Room 行渲染，无需对每条再发详情请求。
 *
 * @param dramaId          主键，对应 [com.kineticafeel.shortdrama.data.Drama.id]（UUID）
 * @param title            标题快照
 * @param cover            封面 URL 快照
 * @param totalEpisodes    总集数快照
 * @param lastEpisodeIndex 看到哪一集（1-based）
 * @param maxUnlockedIndex 已解锁到第几集（垂直滑动 / 剧集弹框的门控边界）
 * @param favorited        是否收藏
 * @param liked            是否点赞
 * @param watched          是否看过（进入过播放页即记，用于个人页 History）
 * @param updatedAt        最近更新时间戳（个人页按它倒序展示）
 * @param lastWatchedAt    最近观看时间，仅由播放行为更新，用于继续观看提醒
 */
@Entity(tableName = "drama_state")
data class DramaStateEntity(
    @PrimaryKey val dramaId: String,
    val title: String = "",
    val cover: String = "",
    val totalEpisodes: Int = 0,
    val lastEpisodeIndex: Int = 1,
    val maxUnlockedIndex: Int = 1,
    val favorited: Boolean = false,
    val liked: Boolean = false,
    val watched: Boolean = false,
    val updatedAt: Long = 0L,
    @ColumnInfo(defaultValue = "0") val lastWatchedAt: Long = 0L,
    @ColumnInfo(defaultValue = "0") val legacyWatchMaxEpisode: Int = 0,
)

/**
 * 表 episode_progress：每「剧 + 集」一行，记录该集的视频进度。
 *
 * 复合主键 [dramaId] + [episodeIndex]。
 *
 * @param positionMs 视频进度（毫秒）
 * @param durationMs 该集总时长（毫秒）
 * @param updatedAt  最近更新时间戳
 */
@Entity(tableName = "episode_progress", primaryKeys = ["dramaId", "episodeIndex"])
data class EpisodeProgressEntity(
    val dramaId: String,
    val episodeIndex: Int,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedAt: Long = 0L,
)

/**
 * 表 search_history：搜索页的历史关键词，每个关键词一行。
 *
 * 以 [keyword]（已 trim）作主键：重复搜同一词只 upsert 刷新 [updatedAt]，天然去重并置顶。
 * 列表按 [updatedAt] 倒序取最近若干条（数量上限在仓库侧 trim）。
 *
 * @param keyword   搜索关键词（trim 后的原文，保留大小写用于展示）
 * @param updatedAt 最近一次搜索的时间戳（倒序展示）
 */
@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val keyword: String,
    val updatedAt: Long = 0L,
)

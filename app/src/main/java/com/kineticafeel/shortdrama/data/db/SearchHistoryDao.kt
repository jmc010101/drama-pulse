package com.kineticafeel.shortdrama.data.db

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** search_history 表的读写入口（搜索历史关键词）。 */
@Dao
interface SearchHistoryDao {

    /** 最近搜索（按时间倒序，最多 [limit] 条）。 */
    @Query("SELECT * FROM search_history ORDER BY updatedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<SearchHistoryEntity>>

    /** 写入/更新一个关键词；主键冲突即同词，仅刷新时间戳置顶。 */
    @Upsert
    suspend fun upsert(entity: SearchHistoryEntity)

    /** 清空全部历史。 */
    @Query("DELETE FROM search_history")
    suspend fun clear()

    /** 仅保留最近 [keep] 条，超出的旧记录删除（控制表无限增长）。 */
    @Query(
        "DELETE FROM search_history WHERE keyword NOT IN " +
            "(SELECT keyword FROM search_history ORDER BY updatedAt DESC LIMIT :keep)"
    )
    suspend fun trim(keep: Int)
}

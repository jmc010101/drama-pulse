package com.kineticafeel.shortdrama.data

import android.content.Context
import com.kineticafeel.shortdrama.data.db.AppDatabase
import com.kineticafeel.shortdrama.data.db.SearchHistoryDao
import com.kineticafeel.shortdrama.data.db.SearchHistoryEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * 搜索历史的本地持久化（Room，search_history 表）。
 *
 * 仅暴露给搜索页：观察最近关键词、记录一次搜索、清空。记录时按 [MAX_ENTRIES] 截断，
 * 同词靠主键去重并刷新时间戳置顶（见 [SearchHistoryEntity]）。
 */
class SearchHistoryRepository private constructor(private val dao: SearchHistoryDao) {

    /** 最近搜索关键词（倒序，最多 [MAX_ENTRIES] 条）。 */
    fun observeRecent(): Flow<List<String>> =
        dao.observeRecent(MAX_ENTRIES).map { rows -> rows.map(SearchHistoryEntity::keyword) }

    /** 记录一次搜索；空白词忽略。写入后截断到 [MAX_ENTRIES]。 */
    suspend fun record(keyword: String) {
        val k = keyword.trim()
        if (k.isEmpty()) return
        dao.upsert(SearchHistoryEntity(keyword = k, updatedAt = System.currentTimeMillis()))
        dao.trim(MAX_ENTRIES)
    }

    /** 清空全部历史。 */
    suspend fun clear() = dao.clear()

    companion object {
        private const val MAX_ENTRIES = 20

        fun create(context: Context): SearchHistoryRepository =
            SearchHistoryRepository(AppDatabase.get(context).searchHistoryDao())
    }
}

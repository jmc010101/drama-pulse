package com.kineticafeel.shortdrama.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** 内容 Room 数据库（播放进度 / 收藏 / 点赞 / 搜索历史）。 */
@Database(
    entities = [DramaStateEntity::class, EpisodeProgressEntity::class, SearchHistoryEntity::class, EngagementEntity::class, PendingFavoriteRemoval::class, RecommendationHistoryEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun playbackDao(): PlaybackDao
    abstract fun engagementDao(): EngagementDao
    abstract fun pendingFavoriteRemovalDao(): PendingFavoriteRemovalDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun recommendationHistoryDao(): RecommendationHistoryDao

    companion object {
        private val migrateWatchHighWater = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE drama_state ADD COLUMN legacyWatchMaxEpisode INTEGER NOT NULL DEFAULT 0")
                // The old counter credited 2 through the highest episode reached.
                db.execSQL("UPDATE drama_state SET legacyWatchMaxEpisode = maxUnlockedIndex WHERE watched = 1")
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "short_drama.db",
                ).addMigrations(migrateWatchHighWater).build().also { instance = it }
            }
    }
}

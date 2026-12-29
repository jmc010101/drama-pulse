package com.kineticafeel.shortdrama.data.economy

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.kineticafeel.shortdrama.config.CashPrizePoolConfig

/**
 * 金钱 / 任务相关的本地数据库（余额、累计任务计数、每日签到）。
 *
 * 独立于播放进度库 [com.kineticafeel.shortdrama.data.db.AppDatabase]：金钱功能可整体由
 * money_config.json 开关，单独建库便于后续替换为后端，也避免动到已有播放进度表的 schema。
 */
@Database(
    entities = [
        BalanceEntity::class,
        TaskCounterEntity::class,
        EpisodeWatchEntity::class,
        CheckInEntity::class,
        AdRevenueEntity::class,
        WithdrawStateEntity::class,
        WithdrawWatchCycleEntity::class,
        WithdrawalRecordEntity::class,
        CoinBalanceEntity::class,
        RewardEntryEntity::class,
        ExchangeSpinOpportunity::class,
        ChestClaimState::class,
        WatchRingState::class,
        CashPoolPeriodEntity::class,
        CashPoolEpisodeEntity::class,
        CashPoolTaskEntity::class,
        CashPoolDailyTaskEntity::class,
        CashPoolTaskRoundEntity::class,
        CashPoolActionEntity::class,
        OkSpinPayoutEntity::class,
        PlaybackReportEntity::class,
    ],
    version = 5,
    exportSchema = false,
)
abstract class EconomyDatabase : RoomDatabase() {
    abstract fun economyDao(): EconomyDao
    internal fun rewardLedgerDao(): RewardLedgerDao = economyDao()
    internal abstract fun cashPoolDao(): CashPoolDao
    internal abstract fun okSpinPayoutDao(): OkSpinPayoutDao

    companion object {
        private val migrateEpisodeWatch = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS episode_watch (dramaId TEXT NOT NULL, episodeIndex INTEGER NOT NULL, elapsedMillis INTEGER NOT NULL, PRIMARY KEY(dramaId, episodeIndex))")
                db.execSQL("ALTER TABLE cash_pool_episode ADD COLUMN elapsedMillis INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val migrateCashPoolJoin = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cash_pool_period ADD COLUMN joinedAtMillis INTEGER")
                val previouslyJoined = mutableListOf<String>()
                db.query("SELECT id, qualifiedEpisodes, configJson, finalPrize FROM cash_pool_period").use { periods ->
                    while (periods.moveToNext()) {
                        val threshold = CashPrizePoolConfig.fromJson(periods.getString(2))?.qualifyingEpisodes
                        if (!periods.isNull(3) || (threshold != null && periods.getInt(1) >= threshold)) {
                            previouslyJoined += periods.getString(0)
                        }
                    }
                }
                for (periodId in previouslyJoined) {
                    // 旧版未记录确切的参与时刻，沿用本期起点保证已存在的期内进度仍然有效。
                    db.execSQL("UPDATE cash_pool_period SET joinedAtMillis = startsAtMillis WHERE id = ?", arrayOf(periodId))
                }
            }
        }

        private val migratePlaybackReports = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE episode_watch ADD COLUMN coverage TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE episode_watch ADD COLUMN naturalEndPositionMillis INTEGER")
                db.execSQL("ALTER TABLE episode_watch ADD COLUMN counted INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE episode_watch ADD COLUMN effectiveWatch INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE episode_watch ADD COLUMN contentComplete INTEGER NOT NULL DEFAULT 0")
                // 旧版的 30001 是已计数标志，无法还原当时的累计播放耗时和覆盖区间。
                db.execSQL("UPDATE episode_watch SET counted = 1, elapsedMillis = 0 WHERE elapsedMillis >= 30001")
                db.execSQL("ALTER TABLE cash_pool_episode ADD COLUMN naturalEndPositionMillis INTEGER")
                db.execSQL("ALTER TABLE cash_pool_episode ADD COLUMN contentComplete INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE TABLE IF NOT EXISTS playback_report (id TEXT NOT NULL, eventName TEXT NOT NULL, dramaId TEXT NOT NULL, episodeIndex INTEGER NOT NULL, episodeDurationMillis INTEGER NOT NULL, watchDurationMillis INTEGER NOT NULL, coverageDurationMillis INTEGER NOT NULL, naturalEnd INTEGER NOT NULL, ruleVersion INTEGER NOT NULL, createdAtMillis INTEGER NOT NULL, marketKey TEXT NOT NULL, languageTag TEXT, analyticsPending INTEGER NOT NULL, payoutPending INTEGER NOT NULL, payoutRetryCount INTEGER NOT NULL, payoutNextAttemptAtMillis INTEGER NOT NULL, payoutInFlight INTEGER NOT NULL, PRIMARY KEY(id))")
            }
        }

        private val migratePlaybackTiming = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cash_pool_episode ADD COLUMN watchThresholdAtMillis INTEGER")
                db.execSQL("ALTER TABLE cash_pool_episode ADD COLUMN naturalEndAtMillis INTEGER")
                db.execSQL("ALTER TABLE playback_report ADD COLUMN firebasePending INTEGER NOT NULL DEFAULT 1")
                // v4 一次分发给两端，已有风控待发记录不能重新触发埋点。
                db.execSQL("UPDATE playback_report SET firebasePending = analyticsPending")
            }
        }

        @Volatile
        private var instance: EconomyDatabase? = null

        fun get(context: Context): EconomyDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    EconomyDatabase::class.java,
                    "short_drama_economy.db",
                )
                    .addMigrations(migrateEpisodeWatch, migrateCashPoolJoin, migratePlaybackReports, migratePlaybackTiming)
                    .build().also { instance = it }
            }
    }
}

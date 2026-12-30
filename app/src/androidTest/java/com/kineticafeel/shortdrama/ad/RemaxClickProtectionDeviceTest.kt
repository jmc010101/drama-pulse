package com.kineticafeel.shortdrama.ad

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.util.UUID

/** 在隔离的 SQLite 文件中复刻旧版 Room 停播记录，不改动应用数据库或真实配置。 */
class RemaxClickProtectionDeviceTest {
    @Test fun upgradeRestoresOnlyAnActiveBlockForTodayWithoutChangingTheOldDatabase() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test.click.${UUID.randomUUID()}"
        val file = File(context.cacheDir, "$name.db")
        val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        val date = LocalDate.of(2026, 1, 1)
        fun restore() = RemaxClickProtection(
            preferences = preferences,
            readValue = { null },
            report = { _, _ -> error("恢复历史状态不应重新上报") },
            today = { date },
            legacyDatabase = file,
            onBlocked = { error("恢复历史状态不应重复通知") },
        )

        try {
            // 新装不会创建旧库。旧用户先验证昨日的停播记录和当日已解封记录。
            assertFalse(restore().isBlocked)
            assertFalse(file.exists())
            SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                db.execSQL(
                    "CREATE TABLE ad_block_status (id INTEGER PRIMARY KEY, is_blocked INTEGER NOT NULL, " +
                        "blocked_date TEXT NOT NULL, last_reset_date TEXT NOT NULL)",
                )
                db.execSQL("INSERT INTO ad_block_status VALUES (1, 1, '2025-12-31', '2025-12-31')")
            }
            assertFalse(restore().isBlocked)
            SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                db.execSQL("UPDATE ad_block_status SET is_blocked = 0, blocked_date = '2026-01-01'")
            }
            assertFalse(restore().isBlocked)
            SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                db.execSQL("UPDATE ad_block_status SET is_blocked = 1")
            }
            // 只读恢复当天封禁后，移除测试旧库仍应从独立的宿主存储恢复。
            val before = file.readBytes()
            assertTrue(restore().isBlocked)
            assertArrayEquals(before, file.readBytes())
            assertTrue(SQLiteDatabase.deleteDatabase(file))
            assertTrue(restore().isBlocked)
        } finally {
            SQLiteDatabase.deleteDatabase(file)
            context.deleteSharedPreferences(name)
        }
    }
}

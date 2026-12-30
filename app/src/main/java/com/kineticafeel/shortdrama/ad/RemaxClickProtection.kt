package com.kineticafeel.shortdrama.ad

import android.app.Application
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.widget.Toast
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.i18n.appLocalizedContext
import net.corekit.core.ext.kv
import net.corekit.core.log.CoreLogger
import net.corekit.core.report.ReportDataManager
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

/**
 * 接续旧版重复点击保护。初始化和点击计数都在后台执行，EventSink 串行投递点击。
 * 同一广告只在本进程本次展示内有效，跨进程只需恢复当天的停播状态。
 */
internal class RemaxClickProtection(
    private val preferences: SharedPreferences,
    private val readValue: (String) -> String?,
    private val report: (String, Map<String, Any>) -> Unit,
    private val today: () -> LocalDate = { LocalDate.now() },
    legacyDatabase: File? = null,
    private val onBlocked: () -> Unit,
) {
    constructor(application: Application, onBlocked: () -> Unit) : this(
        kv,
        RemaxAds::readValue,
        ReportDataManager::reportData,
        legacyDatabase = application.getDatabasePath("ad_click_protection.db"),
        onBlocked = {
            onBlocked()
            // 沿用旧版首次异常点击的提示与延迟退出。升级或重启仅恢复停播，绝不再次执行退出。
            val main = Handler(Looper.getMainLooper())
            main.post {
                val text = application.appLocalizedContext().getString(R.string.ad_abnormal_click_exit)
                Toast.makeText(application, text, Toast.LENGTH_SHORT).show()
                main.postDelayed({ Process.killProcess(Process.myPid()) }, 3_000L)
            }
        },
    )

    private var countDate = today().toString()
    private val counts = mutableMapOf<String, Int>()
    private var cached = preferences.getString(CACHED_CONFIG, null)
    private var policy = parse(cached)

    @Volatile
    private var blockedDate = preferences.getString(BLOCKED_DATE, null)

    init {
        // 升级日只读旧 Room 的日期状态，忽略没有日期、可能已经过期的全局开关。
        if (blockedDate != countDate && legacyDatabase != null && blockedInLegacyDatabase(legacyDatabase, countDate)) {
            persistBlock(countDate)
        }
    }

    /** 主线程只比较内存日期，跨过当地零点后立即恢复资格。 */
    val isBlocked: Boolean get() = blockedDate == today().toString()

    /** 常规点击仍由 EventSink 原样上报。这里只补第 2 次起的重复事件和首次达到门槛的异常事件。 */
    fun click(fields: Map<String, Any>, paid: Boolean) {
        val date = today().toString()
        if (blockedDate == date) return
        if (countDate != date) {
            counts.clear()
            countDate = date
        }
        val threshold = threshold(paid) ?: return
        val id = (fields["ad_unique_id"] as? String)?.takeIf { it.isNotBlank() } ?: run {
            // 横幅刷新复用容器，必须按每帧会话和单元分开，不能共用 banner_session_id。
            val session = (fields["session_id"] as? String)?.takeIf { it.isNotBlank() } ?: return
            val unit = (fields["ad_unit_name"] as? String)?.takeIf { it.isNotBlank() } ?: return
            "${session}_$unit"
        }
        val count = (counts[id] ?: 0) + 1
        counts[id] = count
        val params = mapOf("ad_unique_id" to id, "click_count" to count, "threshold" to threshold)
        if (count >= 2) emit("ad_repeat_click", params)
        if (count >= threshold) {
            // 先持久化再通知宿主停播，恢复历史封禁时不会重复通知或上报。
            persistBlock(date)
            emit("ad_abnormal_click", params)
            onBlocked()
        }
    }

    /** 复用旧版已激活值的缓存键，线上解析失败时不覆盖上一份有效策略。 */
    private fun threshold(paid: Boolean): Int? {
        val remote = readValue("adClickProtectionConfig")
        if (remote != cached) {
            parse(remote)?.let {
                policy = it
                cached = remote
                preferences.edit().putString(CACHED_CONFIG, remote).apply()
            }
        }
        return if (paid) policy?.paid else policy?.natural
    }

    /** 无配置沿用包内关闭状态。有效线上配置的缺省渠道和缺省开关沿用 Bill 模型的开启状态。 */
    private data class Policy(val natural: Int?, val paid: Int?)

    private fun parse(raw: String?): Policy? {
        val root = raw.adConfigJsonValue() as? JSONObject ?: return null
        return runCatching {
            fun channel(key: String): Int? {
                if (!root.has(key)) return DEFAULT_THRESHOLD
                val group = root.getJSONObject(key)
                if (group.has("protection_enabled") && !group.getBoolean("protection_enabled")) return null
                // 远端明确启用却省略次数时，沿用旧模型构造器的 3 次。兼容字符串和整型。
                if (!group.has("threshold")) return DEFAULT_THRESHOLD
                return group.get("threshold").toString().toInt().also { require(it > 0) }
            }
            // 此键的自然渠道名为 natural，与广告位开关的 organic 不同。
            require(root.has("natural") || root.has("paid"))
            Policy(channel("natural"), channel("paid"))
        }.getOrNull()
    }

    private fun persistBlock(date: String) {
        blockedDate = date
        // 后台同步写入，进程立即重启也能恢复；存储失败时本次进程仍停播。
        if (!preferences.edit().putString(BLOCKED_DATE, date).commit()) {
            CoreLogger.w("ReMax 当日点击保护状态写入失败")
        }
    }

    private fun emit(name: String, fields: Map<String, Any>) {
        try {
            report(name, fields)
        } catch (error: Exception) {
            // 埋点通道失败不能影响停播和后续回调。
            CoreLogger.w("ReMax 点击保护事件投递失败 $name", error)
        }
    }

    private companion object {
        const val CACHED_CONFIG = "adClickProtectionConfigRemote"
        const val BLOCKED_DATE = "remax_ad_click_blocked_date"
        const val DEFAULT_THRESHOLD = 3
    }
}

/** 不初始化旧版 Room，也不创建、迁移或清理旧库。库损坏时禁用框架默认的删库恢复。 */
private fun blockedInLegacyDatabase(file: File, date: String): Boolean {
    if (!file.isFile) return false
    return try {
        SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY) {
            // 损坏的旧库留给原库的拥有者处理。
        }.use { db ->
            db.rawQuery(
                "SELECT 1 FROM ad_block_status WHERE id = 1 AND is_blocked = 1 AND blocked_date = ?",
                arrayOf(date),
            ).use { it.moveToFirst() }
        }
    } catch (error: Exception) {
        CoreLogger.w("ReMax 无法读取旧版点击保护状态", error)
        false
    }
}

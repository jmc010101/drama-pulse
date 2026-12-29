package com.kineticafeel.shortdrama.ui.screens.withdraw

import android.content.Context
import com.kineticafeel.shortdrama.i18n.AppLanguage
import java.io.IOException

/** dev 未配置固定测试身份时，按语言持久化带后缀的登录身份；prod 不使用此存储。 */
internal class PayoutDeviceIdStore(
    private val read: (String) -> String? = { null },
    private val write: (String, String) -> Unit = { _, _ -> },
) {
    private val cached = mutableMapOf<String, String>()

    @Synchronized
    fun get(androidId: String, language: AppLanguage): String {
        val key = language.tag
        cached[key]?.let { return it }
        val stored = read(key)?.takeIf { it.isNotBlank() }
        val deviceId = stored ?: "${androidId.ifBlank { "unknown" }}_$key".also {
            // 先持久化再用于登录；失败时不能发送一个未保存的身份。
            write(key, it)
        }
        cached[key] = deviceId
        return deviceId
    }

    companion object {
        fun create(context: Context): PayoutDeviceIdStore {
            val prefs = context.getSharedPreferences("payout_device_ids_by_language", Context.MODE_PRIVATE)
            return PayoutDeviceIdStore(
                read = { prefs.getString(it, null) },
                write = { key, value ->
                    if (!prefs.edit().putString(key, value).commit()) {
                        throw IOException("Unable to persist payout device identity")
                    }
                },
            )
        }
    }
}

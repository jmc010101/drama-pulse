package com.kineticafeel.shortdrama.mmup

import org.json.JSONObject

internal data class MmupConfig(
    val appId: String,
    val edgeUrl: String,
    val eventUrl: String,
) {
    companion object {
        const val REMOTE_KEY = "MMUPConfig"

        /** 缺失、关闭或不完整的配置均禁用 SDK；不使用文档里的 QA 参数兜底。 */
        fun parse(raw: String): MmupConfig? = runCatching {
            val json = JSONObject(raw)
            if (json.optString("enable") != "1") return null
            val appId = json.optString("app_id").trim()
            val edgeUrl = json.optString("edge_url").trim()
            val eventUrl = json.optString("event_url").trim()
            if (listOf(appId, edgeUrl, eventUrl).any { it.isBlank() || it == "null" }) return null
            MmupConfig(appId, edgeUrl, eventUrl)
        }.getOrNull()
    }
}

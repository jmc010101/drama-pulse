package com.kineticafeel.shortdrama.ui.screens.withdraw

import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** 新支付服务返回 HTTP 或 Result 业务错误。 */
class PayoutServiceException(
    val httpCode: Int?,
    val result: Int?,
    val serverMessage: String?,
    message: String,
    val retryAfterMillis: Long? = null,
) : IOException(message)

/** Retry-After 支持秒数或 HTTP 日期；无法解析时由上报入口使用默认退避。 */
internal fun payoutRetryAfterMillis(value: String?, nowMillis: Long): Long? {
    val raw = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    raw.toLongOrNull()?.let { seconds ->
        return seconds.takeIf { it >= 0 && it <= Long.MAX_VALUE / 1_000L }?.times(1_000L)
    }
    return runCatching {
        (ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME)
            .toInstant().toEpochMilli() - nowMillis).coerceAtLeast(0L)
    }.getOrNull()
}

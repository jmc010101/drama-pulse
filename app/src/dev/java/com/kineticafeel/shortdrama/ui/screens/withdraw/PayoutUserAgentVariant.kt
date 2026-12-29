package com.kineticafeel.shortdrama.ui.screens.withdraw

import com.kineticafeel.shortdrama.BuildConfig
import kotlin.random.Random

private val payoutUserAgentSuffix = ('a'.code + Random.nextInt(26)).toChar()

/** 仅 dev 开启 SHOW_LOG 时追加随机字母；同一进程内固定，确保登录、提现和重登录的 UA 一致。 */
internal fun payoutRequestUserAgentForBuild(userAgent: String?): String? {
    if (!BuildConfig.SHOW_LOG || userAgent.isNullOrBlank()) return userAgent
    return "${userAgent.trimEnd()} $payoutUserAgentSuffix"
}

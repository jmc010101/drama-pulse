package com.kineticafeel.shortdrama.ui.screens.withdraw

/** 登录和提现在线上包中均保留原始 UserAgent；prod 源集不包含任何随机变体实现。 */
internal fun payoutRequestUserAgentForBuild(userAgent: String?): String? = userAgent

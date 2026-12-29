package com.kineticafeel.shortdrama.ui.screens.withdraw

import com.kineticafeel.shortdrama.i18n.AppLanguage

/** dev 测试身份只用于登录，不覆盖按语言持久化的设备身份。 */
internal fun payoutLoginDeviceIdForBuild(language: AppLanguage): String? = when (language) {
    AppLanguage.ENGLISH -> "4bcc8dea1d9b291f_en"
    AppLanguage.PORTUGUESE_BR -> "4bcc8dea1d9b291f_768634"
    AppLanguage.INDONESIAN -> "4bcc8dea1d9b291f_202195"
    else -> null
}

package com.kineticafeel.shortdrama.config

import androidx.compose.runtime.Composable
import com.kineticafeel.shortdrama.i18n.AppLanguage
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage

/** 特殊提现档相关推广入口的统一开关：首页、播放器、新人引导和挽留共用。 */
object SpecialWithdrawGate {
    fun isEnabled(appLanguage: AppLanguage): Boolean = AppMarket.fromLanguage(appLanguage).supportsSpecialWithdraw
}

@Composable
fun specialWithdrawEnabled(): Boolean = AppMarket.current(LocalAppLanguage.current).supportsSpecialWithdraw

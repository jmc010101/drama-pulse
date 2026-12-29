package com.kineticafeel.shortdrama.analytics

import com.kineticafeel.shortdrama.ui.screens.withdraw.localWithdrawalProfile
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.push.PushReportEvents
import com.kineticafeel.shortdrama.i18n.AppLanguage
import com.kineticafeel.shortdrama.ui.screens.withdraw.IndonesiaTargetOrg
import com.kineticafeel.shortdrama.ui.screens.withdraw.PaymentAccount
import com.kineticafeel.shortdrama.ui.screens.withdraw.PixKeyType
import com.kineticafeel.shortdrama.ui.screens.withdraw.WithdrawPaymentMethod
import java.util.Locale

/** 业务市场由运行时国家解析传入，语言独立。既有金额字段仍为 USD 基准值。 */
internal fun regionalAnalyticsValues(
    eventName: String,
    values: Map<String, Any>,
    language: AppLanguage,
    market: AppMarket = AppMarket.fromLanguage(language),
    deviceLocale: Locale = Locale.getDefault(),
): Map<String, Any> = values.toMutableMap().apply {
    put("app_language", language.tag)
    put("app_market", market.key)
    put("display_currency", market.currencyCode)
    if (eventName == "withdraw_tier_view") {
        put("amount_currency", market.currencyCode)
        put("ad_revenue_currency", "USD")
    } else if (eventName == "check_in" && values["check_in_type"] == "coin") {
        // 普通签到改发金币，D2/D7 的旧抽奖解锁事件继续使用原口径。
        put("amount_currency", "COIN")
    } else if (eventName in setOf("reward_claim", "lottery_spin", "coin_exchange_result", "new_user_reward_grant") &&
        values["currency"] != null) {
        put("amount_currency", checkNotNull(values["currency"]))
    } else if (values.keys.any { it in usdAmountKeys }) put("amount_currency", "USD")

    if (eventName == "exit_intercept_show") {
        val scene = values["intercept_scene"] as? String
        exitSceneTypes[scene]?.let { put("intercept_scene_type", it) }
        if (market != AppMarket.BRAZIL && scene?.startsWith("br_") == true) {
            put("intercept_scene", scene.replaceFirst("br_", "special_"))
        }
    }

    if (eventName in pushLifecycleEvents) {
        // 点击旧通知时，按通知发送时的市场解释文案，不能套用当前 App 语言。
        val pushLanguage = (values["push_language"] as? String)?.takeIf { it.isNotBlank() }
        val pushMarket = pushLanguage?.let { AppMarket.resolve(deviceLocale, AppLanguage.entries.firstOrNull { option -> option.tag == it }
            ?: AppLanguage.fromDeviceLocale(Locale.forLanguageTag(it))) }
        if (pushMarket != null) put("push_market", pushMarket.key)
        if (values["copy_variant"] == "brazil_special" && (pushMarket ?: market) != AppMarket.BRAZIL) {
            put("copy_variant", "special_withdraw")
        }
    }
}

/** 只提取收款类型，不包含姓名、账号等个人信息。 */
internal fun paymentAccountAnalyticsValues(account: PaymentAccount, isEdit: Boolean): Map<String, Any> {
    val method = paymentMethodAnalyticsValue(account.method, account)
    val legacyKeyType = if (account.method == WithdrawPaymentMethod.PIX) {
        if (account.keyType == PixKeyType.RANDOM_KEY) "random" else account.keyType.wire
    } else method
    return mapOf("key_type" to legacyKeyType, "payment_method" to method, "is_edit" to isEdit)
}

/** 与绑定事件共用收款方式标识；未绑定钱包时只记录地区渠道。 */
internal fun paymentMethodAnalyticsValue(method: WithdrawPaymentMethod, account: PaymentAccount? = null): String =
    when (method) {
        WithdrawPaymentMethod.PIX -> "pix"
        WithdrawPaymentMethod.LOCAL -> account?.marketKey?.let(AppMarket::fromCountry)
            ?.takeIf { !it.supportsSpecialWithdraw }?.localWithdrawalProfile()?.channel
            ?.lowercase(Locale.ROOT)?.replace(Regex("[^a-z0-9]+"), "_")?.trim('_') ?: "local"
        WithdrawPaymentMethod.PAYPAL -> "paypal"
        WithdrawPaymentMethod.TREMENDOUS -> "tremendous"
        WithdrawPaymentMethod.INDONESIA_WALLET -> when (account?.targetOrg) {
            IndonesiaTargetOrg.DANA -> "dana"
            IndonesiaTargetOrg.OVO -> "ovo"
            IndonesiaTargetOrg.SHOPEEPAY -> "shopeepay"
            null -> "indonesia_wallet"
        }
    }

/** 固定属性白名单，不接收邮箱、验证码或服务端错误文本。 */
internal data class EmailVerificationEvent(
    val action: String,
    val result: String,
    val stage: String,
    val errorCode: String? = null,
) {
    fun values(): Map<String, Any> = buildMap {
        put("payment_method", "tremendous")
        put("action", action)
        put("result", result)
        put("stage", stage)
        errorCode?.let { put("error_code", it) }
    }
}

private val usdAmountKeys = setOf("amount", "tier_amount", "prize_amount", "balance", "balance_after", "ad_revenue_balance")
private val pushLifecycleEvents = setOf(PushReportEvents.SEND, PushReportEvents.CLICK, PushReportEvents.INTERCEPT)

private val exitSceneTypes = mapOf(
    "br_day1_100_unmet" to "first_day_balance_unmet",
    "br_day1_01_unmet" to "first_day_special_unmet",
    "br_day1_01_met" to "first_day_special_met",
    "br_day2plus_threshold_unmet" to "later_day_threshold_unmet",
    "br_day2plus_threshold_met" to "later_day_threshold_met",
    "non_br_checkin_unclaimed" to "checkin_unclaimed",
    "non_br_chest_unclaimed" to "chest_unclaimed",
    "non_br_task_incomplete" to "task_incomplete",
)

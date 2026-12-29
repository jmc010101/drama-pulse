package com.kineticafeel.shortdrama.config

import android.content.Context
import org.json.JSONObject

/* ------------------------------- 签到 ------------------------------- */

/** 历史签到类型。`cash` 表示普通签到，`unlock` 表示当天还有旧提现抽奖机会。每天都发金币。 */
enum class CheckInType { CASH, UNLOCK;
    companion object {
        fun fromRaw(raw: String?): CheckInType =
            if (raw.equals("unlock", ignoreCase = true)) UNLOCK else CASH
    }
}

/**
 * `reward_config.json` 保留签到天序和旧抽奖类型。历史字段 [amount] 和 [brAmount] 仅为兼容旧格式。
 *
 * `br` 是历史键，对所有支持特殊提现的市场生效。签到金币取 [CoinBaseRewards.checkIn]，抽奖资格取
 * [resolvedType]，抽奖档位金额取 [WithdrawConfigManager] 的生效提现配置。
 *
 * @property day 从 1 开始的签到序号。
 * @property type 当日的通用签到类型。
 * @property amount 旧版普通签到金额，仅兼容旧 JSON。
 * @property brType 特殊提现市场覆盖的签到类型，空值沿用通用类型。
 * @property brAmount 旧版特殊提现市场的签到金额覆盖。
 */
data class CheckInDayConfig(
    val day: Int,
    val type: CheckInType,
    val amount: Double,
    val brType: CheckInType? = null,
    val brAmount: Double? = null,
) {
    /** 当前地区生效类型：特殊档地区优先取 [brType]、缺省回退 [type]；其它地区取 [type]。 */
    fun resolvedType(usesSpecialWithdrawRewards: Boolean): CheckInType =
        if (usesSpecialWithdrawRewards) (brType ?: type) else type

    /** 旧金额格式的地区回退规则。 */
    fun resolvedAmount(usesSpecialWithdrawRewards: Boolean): Double =
        if (usesSpecialWithdrawRewards) (brAmount ?: amount) else amount
}

/**
 * 原退出挽留的现金奖励预估档位。
 *
 * @property maxExclusive 命中该档所允许的余额上界，单位为 USD。null 表示无上界。
 * @property min 该档预估奖励的下界，单位为 USD。
 * @property max 该档预估奖励的上界，单位为 USD。
 */
data class RewardBand(val maxExclusive: Double?, val min: Double, val max: Double)

/** 旧签到转盘使用这里的天序和地区类型，金币数由 CoinEconomyConfig 提供。 */
object RewardConfigLoader {
    private const val FILE_NAME = "reward/reward_config.json"

    fun checkInDays(context: Context): List<CheckInDayConfig> = runCatching {
        parseCheckInDays(readConfig(context).optJSONObject("checkIn"))
    }.getOrDefault(emptyList())

    fun exitRetentionRewardBands(context: Context): List<RewardBand> = runCatching {
        val array = readConfig(context).optJSONObject("dramaReward")?.optJSONArray("bands") ?: return emptyList()
        buildList {
            for (i in 0 until array.length()) {
                val band = array.optJSONObject(i) ?: continue
                val max = if (band.isNull("maxExclusive")) null else band.optDouble("maxExclusive")
                add(RewardBand(max, band.optDouble("min"), band.optDouble("max")))
            }
        }
    }.getOrDefault(emptyList())

    private fun readConfig(context: Context): JSONObject =
        context.assets.open(FILE_NAME).bufferedReader().use { JSONObject(it.readText()) }

    private fun parseCheckInDays(obj: JSONObject?): List<CheckInDayConfig> {
        val arr = obj?.optJSONArray("days") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val d = arr.optJSONObject(i) ?: continue
                val day = d.optInt("day", -1).takeIf { it > 0 } ?: continue
                // 特殊提现市场读取历史 br 覆盖。缺少覆盖时沿用当天的通用类型。
                val br = d.optJSONObject("br")
                add(
                    CheckInDayConfig(
                        day = day,
                        type = CheckInType.fromRaw(d.optString("type")),
                        amount = d.optDouble("amount", 0.0),
                        brType = br?.let { CheckInType.fromRaw(it.optString("type")) },
                        brAmount = br?.let { if (it.has("amount")) it.optDouble("amount") else null },
                    )
                )
            }
        }.sortedBy { it.day }
    }
}

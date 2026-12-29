package com.kineticafeel.shortdrama.config

import android.content.Context
import com.kineticafeel.shortdrama.i18n.AppLanguage
import com.kineticafeel.shortdrama.i18n.currentAppLanguage
import net.corekit.core.log.CoreLogger
import org.json.JSONObject

/** 抽奖奖品类型：[CASH]=现金档（展示金额）；[NONE]=「No price」空奖（展示沮丧表情、无金额）。 */
enum class LotteryPrizeType { CASH, NONE;
    companion object {
        fun fromRaw(raw: String?): LotteryPrizeType =
            if (raw.equals("none", ignoreCase = true)) NONE else CASH
    }
}

/**
 * 抽奖奖品池中的一项。
 *
 * @param id     稳定标识（日志 / 调试用，与展示解耦）。
 * @param type   奖品类型（现金 / 空奖）。
 * @param amount **基准金额**（值同美元）：现金奖品的展示基准，也是「最终奖品」的中奖判定阈值
 *               （当前广告价值 >= 此值即中奖）。空奖为 0。
 * @param prices 区域固定展示价（见 [RegionPrices]），按当前市场取值。空奖为 null。
 * @param weight 非最终现金奖的格子填充权重，越大越容易用于填充。小于等于 0 按 1 处理。
 * @param final  是否表示最终提现档位。达到广告收益门槛时停在此格，未达到时停在空奖格。
 */
data class LotteryPrize(
    val id: String,
    val type: LotteryPrizeType,
    val amount: Double,
    val prices: RegionPrices?,
    val weight: Int,
    val final: Boolean,
)

/**
 * 抽奖总配置（来自 assets/reward/lottery_config.json）。
 *
 * @param cells  格子数（3x3 去中心 Start = 8）。
 * @param prizes 奖品池。
 */
data class LotteryConfig(
    val cells: Int,
    val prizes: List<LotteryPrize>,
) {
    /** 最终奖品（[LotteryPrize.final] = true 的第一项）；缺省时为 null（无最终奖品，调用方需兜底）。 */
    val finalPrize: LotteryPrize? get() = prizes.firstOrNull { it.final }

    companion object {
        /** 解析失败 / 缺字段时的兜底，保证页面不崩（空奖品时调用方自行处理）。 */
        val DEFAULT = LotteryConfig(cells = 8, prizes = emptyList())
    }
}

/** lottery_config.json 加载器。解析失败回退 [LotteryConfig.DEFAULT]。 */
object LotteryConfigLoader {

    private const val FILE_NAME = "reward/lottery_config.json"

    fun load(context: Context, language: AppLanguage = context.currentAppLanguage()): LotteryConfig = runCatching {
        val raw = context.assets.open(FILE_NAME).bufferedReader().use { it.readText() }
        val root = JSONObject(raw)
        val cells = root.optInt("cells", 8).coerceAtLeast(1)
        val arr = root.optJSONArray("prizes")
        val prizes = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val (amount, prices) = parseAmount(obj)
                    add(
                        LotteryPrize(
                            id = obj.optString("id", "").ifBlank { "prize_${i + 1}" },
                            type = LotteryPrizeType.fromRaw(obj.optString("type")),
                            amount = amount,
                            prices = prices,
                            weight = obj.optInt("weight", 1).coerceAtLeast(1),
                            final = obj.optBoolean("final", false),
                        )
                    )
                }
            }
        }
        // D2/D7 最终奖品沿用旧抽奖规则，从生效提现配置取首个带 lottery.gated 的特殊档。
        // 该档美元基准金额用于中奖判断，区域固定价用于展示。
        val lotteryTier = WithdrawConfigManager.load(context, language).tiers.firstOrNull { it.isSpecial && it.lotteryGated }
        LotteryConfig(cells = cells, prizes = prizes.map { prize ->
            if (prize.final && lotteryTier != null) prize.copy(amount = lotteryTier.amount, prices = lotteryTier.prices)
            else prize
        }).also { config ->
            val source = if (lotteryTier != null) "withdraw_config" else FILE_NAME
            CoreLogger.d(
                "Lottery: config loaded market=${AppMarket.current(language).key} source=$source " +
                    "tier=${lotteryTier?.id} winThresholdUsd=${config.finalPrize?.amount}",
            )
        }
    }.onFailure {
        CoreLogger.w("Lottery: config load failed asset=$FILE_NAME", it)
    }.getOrDefault(LotteryConfig.DEFAULT)

    /**
     * 解析一项的 amount：对象形式 `{ "us": x, "br": y }` → 基准 = `us`、区域价 = [RegionPrices]（`br`
     * 缺省回退 `us`）；缺省（空奖）→ 0 与 null。与 [WithdrawConfigLoader] 同口径。
     */
    private fun parseAmount(obj: JSONObject): Pair<Double, RegionPrices?> {
        val amountObj = obj.optJSONObject("amount") ?: return 0.0 to null
        val us = amountObj.optDouble("us", 0.0)
        val br = amountObj.optDouble("br", us)
        return us to RegionPrices(us = us, br = br, regional = amountObj.keys().asSequence().filter { it != "us" && it != "br" }.associateWith { amountObj.getDouble(it) })
    }
}

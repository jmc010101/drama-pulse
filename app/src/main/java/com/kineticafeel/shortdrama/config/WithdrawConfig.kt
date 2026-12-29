package com.kineticafeel.shortdrama.config

import android.content.Context
import com.kineticafeel.shortdrama.BuildConfig
import com.kineticafeel.shortdrama.i18n.AppLanguage
import com.kineticafeel.shortdrama.i18n.currentAppLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import net.corekit.core.log.CoreLogger
import org.json.JSONObject

/**
 * 一档提现的解锁门槛。两类「连续签到」门槛都按历史最高连续签到天数（单调不减）判定，达标即永久生效：
 *  - [watch]         基础观看集数门槛（0 = 不要求，页面走通用兜底文案）。字段名沿用远端配置里的 watch；
 *                    提现页硬校验和首页 / 播放器提示都按“首次到达的新集数”累计观看进度。
 *  - [unlockCheckIn] 需连续签到的天数才「解锁」本档：未达标时档位**仍在列表中展示**，但带外圈
 *                    「Day N Unlock」锁定、不可提现（0 = 无此门槛）。
 *  - [revealCheckIn] 需连续签到的天数本档才出现在列表中，0 表示没有签到展示门槛。
 */
data class WithdrawThreshold(
    val watch: Int,
    val unlockCheckIn: Int = 0,
    val revealCheckIn: Int = 0,
    /**
     * 按“第几次真实提现”配置的观看门槛。老配置缺省为空，始终沿用 [watch]；[watch] 本身代表
     * 第 1 次真实提现，新配置从第 2 次起按 [WithdrawWatchStep.payoutNumber] 直观指定。
     */
    val watchByPayoutNumber: List<WithdrawWatchStep> = emptyList(),
    /**
     * 由外部业务事件显式激活的“激活后天数”观看门槛策略。配置存在只描述阶梯，不会自动生效；
     * 调用方未提供激活天数时始终沿用 [watch]。老配置缺省为空策略，与原行为一致。
     */
    val watchActivationPolicy: WithdrawWatchActivationPolicy = WithdrawWatchActivationPolicy(),
) {
    /**
     * 计算当前实际生效的观看门槛：先按策略激活后的第几天选择基础值，再应用真实提现次数阶梯。
     * 旧配置没有 [watchActivationPolicy] 时与原逻辑完全一致。
     */
    fun effectiveWatch(realPayoutCount: Int, activationDay: Int? = null): Int {
        val activationWatch = watchActivationPolicy.effectiveWatch(activationDay) ?: watch
        val nextPayoutNumber = realPayoutCount.coerceAtLeast(0) + 1
        return watchByPayoutNumber
            .lastOrNull { nextPayoutNumber >= it.payoutNumber }
            ?.watch
            ?: activationWatch
    }
}

/**
 * 本档第 [payoutNumber] 次真实提现使用 [watch] 集门槛。
 * payoutNumber 从 2 开始（第 1 次沿用基础 watch），解析层会按次数升序并去重。
 */
data class WithdrawWatchStep(
    val payoutNumber: Int,
    val watch: Int,
)

/** 策略激活后的第 [day] 天起，本档使用 [watch] 集观看门槛。 */
data class WithdrawWatchActivationStep(
    val day: Int,
    val watch: Int,
)

/**
 * 由外部业务事件激活的“激活后天数”观看门槛策略。[steps] 仅定义激活后的阶梯，配置存在本身不代表
 * 已激活；必须由调用方另外持有激活日。解析层保证有效阶梯从 Day 1 开始。
 */
data class WithdrawWatchActivationPolicy(
    val steps: List<WithdrawWatchActivationStep> = emptyList(),
    val postWatchGate: WithdrawPostWatchGate = WithdrawPostWatchGate(),
) {
    /** null 表示尚未激活或无有效阶梯，调用方应回退基础观看门槛。 */
    fun effectiveWatch(activationDay: Int?): Int? {
        val policyDay = activationDay?.coerceAtLeast(1) ?: return null
        return steps.lastOrNull { policyDay >= it.day }?.watch
    }
}

/** 激活策略达到观看门槛后的额外闸。缺省进入「之后某日签到」循环，type=none 可显式关闭。 */
data class WithdrawPostWatchGate(
    val type: String = TYPE_NEXT_DAY_CHECK_IN_LOOP,
    val resetWatchProgressOnCheckIn: Boolean = true,
) {
    val isNextDayCheckInLoop: Boolean get() = type == TYPE_NEXT_DAY_CHECK_IN_LOOP

    companion object {
        const val TYPE_NONE = "none"
        const val TYPE_NEXT_DAY_CHECK_IN_LOOP = "next_day_check_in_loop"
    }
}

/**
 * 一档的「区域固定展示价」：直接写多少就展示多少，**不走实时汇率换算**（避免 $0.1→R$0,51、
 * $0.3→R$2 这类换算/取整把促销价弄脏）。由 [WithdrawTier.prices] 持有，展示层按当前地区取值：
 * 巴西取 [br]、美元取 [us]，其它地区取 [regional]。
 *
 * @param us 美元地区展示值（美元，与基准 [WithdrawTier.amount] 一致）
 * @param br 巴西地区展示值（雷亚尔，直接展示不换算）
 */
data class RegionPrices(
    val us: Double,
    val br: Double,
    val regional: Map<String, Double> = emptyMap(),
) {
    fun forMarket(market: AppMarket): Double? = when (market) {
        AppMarket.DEFAULT, AppMarket.UNITED_STATES -> us
        AppMarket.BRAZIL -> br
        else -> regional[market.key]
    }
}

/**
 * 特殊档走真正打款接口时的服务端参数。**本对象存在（[WithdrawTier.payout] 非 null）即代表该档为
 * 「特殊档」**——见 [WithdrawTier.isSpecial]。仅当某档广告收益覆盖、确实要发起打款时才用到；
 * 普通档（无 payout）只本地记录，不需要本对象。
 *
 * @param serviceTierIndex 该业务档位在新支付服务区域档位数组中的下标。真正发给接口的 Tier ID 不由
 *                         withdraw_config 或在线参数控制，而由 payout_service_config.json 按当前环境读取。
 */
data class WithdrawPayout(
    val serviceTierIndex: Int,
    /**
     * 按用户日龄配置的“单日真实 API 提现成功受理次数”上限。空列表表示不增加客户端限制，保持旧行为。
     * 解析层按 [WithdrawDailyApiLimit.day] 升序并去重；运行时缺少中间日或超过最后一日时沿用最近配置。
     */
    val dailyApiLimitsByAge: List<WithdrawDailyApiLimit> = emptyList(),
    /** 真实接口成功受理的终身次数上限；null 表示不限。达到上限后不可再提交，不降级成本地提现。 */
    val lifetimeApiLimit: Int? = null,
) {
    /** 当前日龄生效的单日上限；null 表示该日没有配置限制。 */
    fun effectiveDailyApiLimit(userAgeDay: Int): Int? {
        val ageDay = userAgeDay.coerceAtLeast(1)
        return dailyApiLimitsByAge
            .lastOrNull { ageDay >= it.day }
            ?.maxCount
    }
}

/** 用户第 [day] 天，每个特殊档最多允许真实 API 成功受理 [maxCount] 次。 */
data class WithdrawDailyApiLimit(
    val day: Int,
    val maxCount: Int,
)

/**
 * 本档与 Tasks 页「抽奖」的关联（见 [com.kineticafeel.shortdrama.data.economy.LotteryStore]）。
 * 把「抽奖激活」与「激活后隐藏哪些档」绑在一起：隐藏是抽奖出档的**附带行为**，故同挂此对象下。
 *
 * @param gated      本档是否由抽奖动态激活：true 时抽奖完成（[LotteryState.drawn]）前完全不展示
 *                   （[WithdrawController.visibleTiers] 滤掉）、完成后才出现；中奖时在线参数可临时
 *                   覆盖下一次本档提现的 [WithdrawThreshold.watch]（0 = 豁免，正数 = 指定集数）。
 * @param hidesTiers 本档因抽奖**实际出现在列表后**需要隐藏的其它档 [WithdrawTier.id] 列表
 *                   （「抽奖出来的档与原档二选一」互斥展示，如抽奖激活 tier_02 后隐藏 tier_03）。仅当本档
 *                   自身已展示时才生效；本档未展示（抽奖未完成）时被隐藏方自动恢复。缺省空（不隐藏）。
 */
data class WithdrawLottery(
    val gated: Boolean = false,
    val hidesTiers: List<String> = emptyList(),
)

/**
 * 一档提现配置。
 *
 * @param id        档位稳定标识（与金额/区域价解耦，金额或汇率调整后仍不变）。JSON 缺省时由解析层
 *                  按原始数组位置兜底为 `tier_N`，保证非空且当份配置内唯一。
 * @param amount    **基准金额**（值同美元，内部计算 / 余额校验 / 扣减 / 落记录全部以此为准）。
 *                  优先读取 `baseAmountOverrideByRegion` 的当前市场值，缺项时取 `amount.us`。
 * @param threshold 解锁门槛（观看集数 / 连续签到）
 * @param limit     名额次数限制：0 = 不限量（展示 No limit）；>0 = 剩余名额（展示 x spots left）
 * @param prices    区域固定展示价（见 [RegionPrices]）。有对应市场价格时直接取值，否则使用汇率换算。
 * @param payout    特殊档走真正打款接口时的服务端参数（见 [WithdrawPayout]）。**非 null 即「特殊档」**
 *                  （[isSpecial]）：提现先判定广告收益是否覆盖该档金额，覆盖走真正接口、否则仅本地记录。
 *                  为 null（普通档）统一仅本地记录。解析层已按 flavor 选好金额、并对非法配置回退 null。
 * @param lottery   本档与「抽奖」的关联（见 [WithdrawLottery]）：是否由抽奖激活、以及激活出现后隐藏哪些档。
 */
data class WithdrawTier(
    val id: String = "",
    val amount: Double,
    val threshold: WithdrawThreshold,
    val limit: Int,
    val prices: RegionPrices? = null,
    val payout: WithdrawPayout? = null,
    val lottery: WithdrawLottery = WithdrawLottery(),
) {
    /** 是否特殊档：有 [payout] 即特殊档（提现走「广告收益覆盖」判定）；无则普通档（仅本地记录）。 */
    val isSpecial: Boolean get() = payout != null

    /** 是否由抽奖动态激活（见 [WithdrawLottery.gated]）。便利访问，调用方无需穿透 [lottery]。 */
    val lotteryGated: Boolean get() = lottery.gated

    /** 本档因抽奖出现后需隐藏的其它档 id（见 [WithdrawLottery.hidesTiers]）。便利访问。 */
    val hidesTiers: List<String> get() = lottery.hidesTiers
}

/**
 * 计算一档当前运行时观看门槛：先应用 [WithdrawThreshold.watchActivationPolicy]，再应用
 * [WithdrawThreshold.watchByPayoutNumber]，最后让尚未消费的抽奖权益覆盖 lotteryGated 档。
 * 0 表示本次完全豁免；null 表示没有抽奖覆盖。
 */
fun WithdrawTier.withRuntimeWatchThreshold(
    realPayoutCount: Int,
    pendingLotteryWatchThreshold: Int?,
    activationDay: Int? = null,
): WithdrawTier {
    val steppedWatch = threshold.effectiveWatch(realPayoutCount, activationDay)
    val effectiveWatch = if (lotteryGated && pendingLotteryWatchThreshold != null) {
        pendingLotteryWatchThreshold.coerceAtLeast(0)
    } else {
        steppedWatch
    }
    return if (effectiveWatch == threshold.watch) this
    else copy(threshold = threshold.copy(watch = effectiveWatch))
}

/** 提现页总配置（来自 assets/reward/withdraw_config.json，可由 Firebase 在线覆盖）。 */
data class WithdrawConfig(
    val tiers: List<WithdrawTier>,
) {
    companion object {
        /** 解析失败 / 配置缺失时的兜底，保证页面不崩（空档位时页面自行处理）。 */
        val DEFAULT = WithdrawConfig(tiers = emptyList())
    }
}

/**
 * withdraw_config.json 加载与解析器。
 *
 * 两个入口共用同一份解析逻辑 [parse]：
 *  - [load]      读 assets 内置静态配置（离线兜底，必定可用）；
 *  - [parseOrNull] 解析 Firebase Remote Config 下发的同结构 JSON 字符串（在线覆盖）。
 *
 * Firebase key 见 [WithdrawConfigKeys.REMOTE_KEY]。在线解析失败时回退内置配置。
 */
object WithdrawConfigLoader {

    private const val FILE_NAME = "reward/withdraw_config.json"
    private const val TIER_ID_BRAZIL_LOW = "tier_01"
    private const val TIER_ID_BRAZIL_HIGH = "tier_02"
    private const val PAYOUT_TIER_INDEX_BRAZIL_LOW = 0
    private const val PAYOUT_TIER_INDEX_BRAZIL_HIGH = 1
    private val brazilExtraTierIndices = mapOf("br_extra_01" to 2, "br_extra_02" to 3)

    /** 读取内置静态配置。解析失败回退 [WithdrawConfig.DEFAULT]。 */
    fun load(context: Context, appLanguage: AppLanguage = context.currentAppLanguage()): WithdrawConfig = runCatching {
        val raw = context.assets.open(FILE_NAME).bufferedReader().use { it.readText() }
        parse(JSONObject(raw), AppMarket.current())
    }.getOrDefault(WithdrawConfig.DEFAULT)

    /** 解析在线配置 JSON 字符串；为空 / 解析失败 / 无有效档位时返回 null（调用方回退内置）。 */
    fun parseOrNull(
        json: String?,
        appLanguage: AppLanguage,
        regionalDefaultsJson: String? = null,
        market: AppMarket = AppMarket.fromLanguage(appLanguage),
    ): WithdrawConfig? {
        if (json.isNullOrBlank()) return null
        return runCatching {
            val root = JSONObject(json)
            regionalDefaultsJson?.let { mergeRegionalDefaults(root, JSONObject(it)) }
            parse(root, market)
        }
            .getOrNull()
            ?.takeIf { it.tiers.isNotEmpty() }
    }

    /** 旧在线配置缺少新地区字段时，沿用 assets 的地区结算基准、地区价和门槛；在线显式地区值优先。 */
    private fun mergeRegionalDefaults(root: JSONObject, defaults: JSONObject) {
        val fallback = defaults.optJSONArray("tiers") ?: return
        val byId = (0 until fallback.length()).map { fallback.getJSONObject(it) }.associateBy { it.optString("id") }
        val tiers = root.optJSONArray("tiers") ?: return
        for (i in 0 until tiers.length()) {
            val tier = tiers.getJSONObject(i)
            val source = byId[tier.optString("id")] ?: continue
            val baseAmounts = tier.optJSONObject("baseAmountOverrideByRegion")
                ?: JSONObject().also { tier.put("baseAmountOverrideByRegion", it) }
            val fallbackBases = source.optJSONObject("baseAmountOverrideByRegion")
            fallbackBases?.keys()?.asSequence()?.forEach { key ->
                if (!baseAmounts.has(key)) baseAmounts.put(key, fallbackBases.get(key))
            }
            val amount = tier.optJSONObject("amount")
            val fallbackAmount = source.optJSONObject("amount")
            fallbackAmount?.keys()?.asSequence()?.filter { it != "us" && it != "br" }?.forEach { key ->
                if (amount != null && !amount.has(key)) amount.put(key, fallbackAmount.get(key))
            }
            val regional = tier.optJSONObject("thresholdByRegion") ?: JSONObject().also { tier.put("thresholdByRegion", it) }
            val fallbackThresholds = source.optJSONObject("thresholdByRegion")
            fallbackThresholds?.keys()?.asSequence()?.forEach { key ->
                if (!regional.has(key)) regional.put(key, fallbackThresholds.get(key))
            }
        }
    }

    private fun parse(root: JSONObject, market: AppMarket): WithdrawConfig {
        val arr = root.optJSONArray("tiers") ?: return WithdrawConfig.DEFAULT
        val tiers = buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val tierId = obj.optString("id", "").ifBlank { "tier_${i + 1}" }
                // 新巴西档的接口下标只在巴西有定义；即使远端漏写 markets 也不能流入其它市场。
                if (tierId in brazilExtraTierIndices && market != AppMarket.BRAZIL) continue
                if (obj.has("markets")) {
                    val markets = obj.optJSONArray("markets") ?: continue
                    if ((0 until markets.length()).none { markets.optString(it).equals(market.key, ignoreCase = true) }) continue
                }
                val (base, prices) = parseAmount(obj, market) ?: continue
                val threshold = obj.optJSONObject("thresholdByRegion")?.optJSONObject(market.key)
                    ?: obj.optJSONObject("threshold")
                add(
                    WithdrawTier(
                        id = tierId,
                        amount = base,
                        threshold = WithdrawThreshold(
                            watch = threshold?.optInt("watch", 0) ?: 0,
                            unlockCheckIn = threshold?.optInt("unlockCheckIn", 0) ?: 0,
                            revealCheckIn = threshold?.optInt("revealCheckIn", 0) ?: 0,
                            watchByPayoutNumber = parseWatchByPayoutNumber(threshold),
                            watchActivationPolicy = parseWatchActivationPolicy(threshold),
                        ),
                        limit = obj.optInt("limit", 0).coerceAtLeast(0),
                        prices = prices,
                        payout = parsePayout(obj, tierId),
                        lottery = parseLottery(obj),
                    )
                )
            }
        }.sortedBy { it.amount } // 始终按基准金额升序，与设计稿网格一致
        return WithdrawConfig(tiers = tiers)
    }

    /**
     * 解析 amount 对象；baseAmountOverrideByRegion[当前地区] 优先作为美元结算基准，缺失时使用 amount.us。
     * 美国显示同一美元结算金额，巴西/印尼仍使用各自的固定地区价。
     * 区域价 = [RegionPrices]（`br` 缺省回退 `us`）。非对象视为非法档位，由调用方跳过。
     */
    private fun parseAmount(obj: JSONObject, market: AppMarket): Pair<Double, RegionPrices>? {
        val amountObj = obj.optJSONObject("amount") ?: return null
        val us = amountObj.optDouble("us", 0.0)
        val br = amountObj.optDouble("br", us)
        val regional = amountObj.keys().asSequence().filter { it != "us" && it != "br" }
            .mapNotNull { key -> amountObj.optDouble(key, Double.NaN).takeIf { it.isFinite() && it >= 0.0 }?.let { key to it } }.toMap()
        val base = obj.optJSONObject("baseAmountOverrideByRegion")?.optDouble(market.key, us) ?: us
        if (!base.isFinite() || base <= 0.0) return null
        return base to RegionPrices(us = if (market == AppMarket.UNITED_STATES) base else us, br = br, regional = regional)
    }

    /**
     * 解析一档的 payout 业务策略。withdraw_config（包括在线覆盖）只决定该档是否走真实出款及客户端
     * 日龄/终身限额，不再提供支付服务的 Tier ID 或接口金额。特殊业务档按稳定 tierId 映射到支付服务
     * 配置数组下标，实际 Tier ID 由 MultiCountryPayoutController 从 payout_service_config.json 读取。
     */
    private fun parsePayout(obj: JSONObject, tierId: String): WithdrawPayout? {
        val payoutObj = obj.optJSONObject("payout") ?: return null
        val serviceTierIndex = when (tierId) {
            TIER_ID_BRAZIL_LOW -> PAYOUT_TIER_INDEX_BRAZIL_LOW
            TIER_ID_BRAZIL_HIGH -> PAYOUT_TIER_INDEX_BRAZIL_HIGH
            else -> brazilExtraTierIndices[tierId] ?: return null
        }
        return WithdrawPayout(
            serviceTierIndex = serviceTierIndex,
            lifetimeApiLimit = if (tierId in brazilExtraTierIndices) {
                // 服务端 7 / 8 为一次性档位，不允许在线误配成无限或多次。
                1
            } else {
                payoutObj.optInt("lifetimeApiLimit", 0).takeIf { it > 0 }
            },
            dailyApiLimitsByAge = parseDailyApiLimitsByAge(payoutObj),
        )
    }

    /**
     * 解析特殊档按日龄的单日真实 API 上限。同一天后配置覆盖前配置，最终按日龄升序。
     * day 必须 >= 1；maxCount 必须显式配置且 >= 0（0 可用于关闭真实 API 出款）。非法项跳过；
     * 有效策略必须包含 Day 1，否则整体按空策略处理，保持旧行为，避免用户早期日龄意外无限出款。
     */
    private fun parseDailyApiLimitsByAge(payout: JSONObject): List<WithdrawDailyApiLimit> {
        val arr = payout.optJSONArray("dailyApiLimitsByAge") ?: return emptyList()
        val byDay = linkedMapOf<Int, WithdrawDailyApiLimit>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            if (!item.has("day") || !item.has("maxCount")) continue
            val day = item.optInt("day", 0)
            val maxCount = item.optInt("maxCount", -1)
            if (day < 1 || maxCount < 0) continue
            byDay[day] = WithdrawDailyApiLimit(day = day, maxCount = maxCount)
        }
        return byDay.values
            .sortedBy { it.day }
            .takeIf { it.firstOrNull()?.day == 1 }
            .orEmpty()
    }


    /**
     * 解析一档的 lottery（与「抽奖」的关联）。结构：`{ "gated": true, "hidesTiers": ["tier_03", ...] }`。
     * 缺整个 lottery 对象时返回 [WithdrawLottery] 默认值（不激活、不隐藏）；hidesTiers 去空白 / 去空串，
     * 非数组 / 缺省按空列表处理。
     */
    private fun parseLottery(obj: JSONObject): WithdrawLottery {
        val lotteryObj = obj.optJSONObject("lottery") ?: return WithdrawLottery()
        val hidesArr = lotteryObj.optJSONArray("hidesTiers")
        val hides = buildList {
            if (hidesArr != null) {
                for (i in 0 until hidesArr.length()) {
                    val id = hidesArr.optString(i, "").trim()
                    if (id.isNotEmpty()) add(id)
                }
            }
        }
        return WithdrawLottery(
            gated = lotteryObj.optBoolean("gated", false),
            hidesTiers = hides,
        )
    }

    /**
     * 解析可选观看阶梯：
     * `"watchByPayoutNumber": [{"payoutNumber": 2, "watch": 10}, ...]`。
     * 非法项跳过；同一 payoutNumber 后配置覆盖前配置；最终按次数升序，保证 [effectiveWatch] 稳定取值。
     */
    private fun parseWatchByPayoutNumber(threshold: JSONObject?): List<WithdrawWatchStep> {
        val arr = threshold?.optJSONArray("watchByPayoutNumber") ?: return emptyList()
        val byPayoutNumber = linkedMapOf<Int, WithdrawWatchStep>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val payoutNumber = item.optInt("payoutNumber", 0)
            val watch = item.optInt("watch", 0)
            if (payoutNumber < 2 || watch <= 0) continue
            byPayoutNumber[payoutNumber] = WithdrawWatchStep(
                payoutNumber = payoutNumber,
                watch = watch,
            )
        }
        return byPayoutNumber.values.sortedBy { it.payoutNumber }
    }

    /**
     * 解析外部可控的“激活后天数”观看门槛：
     * `"watchActivationPolicy": {"steps": [{"day": 1, "watch": 20}, ...]}`。
     * 对象缺失时使用空策略；非法项跳过，同一天后配置覆盖前配置；阶梯不从 Day 1 开始时按空策略处理。
     */
    private fun parseWatchActivationPolicy(threshold: JSONObject?): WithdrawWatchActivationPolicy {
        val policy = threshold?.optJSONObject("watchActivationPolicy")
            ?: return WithdrawWatchActivationPolicy()
        val arr = policy.optJSONArray("steps") ?: return WithdrawWatchActivationPolicy()
        val byDay = linkedMapOf<Int, WithdrawWatchActivationStep>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val day = item.optInt("day", 0)
            val watch = item.optInt("watch", 0)
            if (day < 1 || watch <= 0) continue
            byDay[day] = WithdrawWatchActivationStep(day = day, watch = watch)
        }
        val steps = byDay.values
            .sortedBy { it.day }
            .takeIf { it.firstOrNull()?.day == 1 }
            .orEmpty()
        val gateObj = policy.optJSONObject("postWatchGate")
        // 兼容只下发 steps 的 watchActivationPolicy：缺 postWatchGate 时默认进次日签到循环。
        // 显式 type=none 或未知 type 则关闭，便于在线参数主动回退。
        val gateType = if (gateObj == null) {
            WithdrawPostWatchGate.TYPE_NEXT_DAY_CHECK_IN_LOOP
        } else {
            gateObj.optString("type", WithdrawPostWatchGate.TYPE_NONE)
                .takeIf { it == WithdrawPostWatchGate.TYPE_NEXT_DAY_CHECK_IN_LOOP }
                ?: WithdrawPostWatchGate.TYPE_NONE
        }
        val postWatchGate = WithdrawPostWatchGate(
            type = gateType,
            resetWatchProgressOnCheckIn = gateType == WithdrawPostWatchGate.TYPE_NEXT_DAY_CHECK_IN_LOOP &&
                (gateObj?.optBoolean("resetWatchProgressOnCheckIn", true) ?: true),
        )
        return WithdrawWatchActivationPolicy(steps = steps, postWatchGate = postWatchGate)
    }
}

/** 提现配置的 Firebase Remote Config 约定。 */
object WithdrawConfigKeys {
    /** Remote Config 中存放整份 withdraw_config JSON 字符串的 key。 */
    const val REMOTE_KEY = "withdraw_config"
}

/**
 * 提现配置统一入口。
 *
 * 冷启动后由 [refreshFromRemote] 等 Remote Config 就绪，解析合法才把整份 JSON 写入本地缓存；
 * 功能侧统一走 [load] / [configFlow]。关闭在线开关时只用 assets；开启时优先读缓存，
 * 缓存缺失或不可解析时回退 assets 静态配置。
 */
object WithdrawConfigManager {
    private const val PREFS_NAME = "withdraw_config_cache"
    private const val KEY_REMOTE_JSON = "remote_json"
    private const val LOG = "WithdrawConfig"
    private const val LOG_CHUNK_SIZE = 3_000

    private val updates = MutableStateFlow(0L)

    fun load(
        context: Context,
        appLanguage: AppLanguage = context.currentAppLanguage(),
    ): WithdrawConfig {
        val appContext = context.appContext()
        if (!BuildConfig.WITHDRAW_REMOTE_CONFIG_ENABLED) {
            return WithdrawConfigLoader.load(appContext, appLanguage)
        }
        val cached = prefs(appContext).getString(KEY_REMOTE_JSON, null)
        val regionalDefaults = runCatching { appContext.assets.open("reward/withdraw_config.json").bufferedReader().use { it.readText() } }.getOrNull()
        val parsed = WithdrawConfigLoader.parseOrNull(cached, appLanguage, regionalDefaults, AppMarket.current())
        if (parsed != null) return parsed
        if (!cached.isNullOrBlank()) {
            CoreLogger.w("$LOG: 提现配置本地缓存无效，已清除并改用内置配置")
            prefs(appContext).edit().remove(KEY_REMOTE_JSON).apply()
        }
        return WithdrawConfigLoader.load(appContext, appLanguage)
    }

    fun configFlow(
        context: Context,
        appLanguage: AppLanguage = context.currentAppLanguage(),
    ): Flow<WithdrawConfig> {
        val appContext = context.appContext()
        return updates
            .map { load(appContext, appLanguage) }
            .distinctUntilChanged()
    }

    /**
     * 等启动预拉的 Remote Config 完成后读取 withdraw_config。只有非空且可解析出有效档位时才落缓存，
     * 避免远端异常值覆盖上一份可用配置。
     *
     * @return true 表示本次远端配置已写入缓存；false 表示继续使用现有缓存或 assets 兜底。
     */
    suspend fun refreshFromRemote(
        context: Context,
        appLanguage: AppLanguage = context.currentAppLanguage(),
    ): Boolean {
        if (!BuildConfig.WITHDRAW_REMOTE_CONFIG_ENABLED) {
            CoreLogger.d("$LOG: 在线提现档位已关闭，仅使用包内配置，忽略远端及旧缓存")
            return false
        }
        RemoteConfigCenter.awaitReady()
        val remote = RemoteConfigCenter.getString(WithdrawConfigKeys.REMOTE_KEY)
        logFullRemoteConfig(remote)
        val parsed = WithdrawConfigLoader.parseOrNull(remote, appLanguage, market = AppMarket.current())
        if (parsed == null) {
            CoreLogger.d("$LOG: 提现在线配置无效（长度=${remote.length}），继续使用现有缓存或内置配置")
            return false
        }
        val appContext = context.appContext()
        prefs(appContext).edit().putString(KEY_REMOTE_JSON, remote).apply()
        updates.update { it + 1 }
        CoreLogger.d("$LOG: 提现在线配置解析成功并已缓存，共 ${parsed.tiers.size} 个档位")
        return true
    }

    /** 分段打印完整在线 JSON，避免 Android 单条日志长度限制截断长配置。 */
    private fun logFullRemoteConfig(remote: String) {
        if (remote.isEmpty()) {
            CoreLogger.d("$LOG: 提现在线配置获取完成，内容为空")
            return
        }
        val chunks = remote.chunked(LOG_CHUNK_SIZE)
        CoreLogger.d("$LOG: 提现在线配置获取完成，长度=${remote.length}，分 ${chunks.size} 段打印完整内容")
        chunks.forEachIndexed { index, chunk ->
            CoreLogger.d("$LOG: 提现在线配置完整内容 [${index + 1}/${chunks.size}]: $chunk")
        }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun Context.appContext(): Context =
        applicationContext ?: this
}

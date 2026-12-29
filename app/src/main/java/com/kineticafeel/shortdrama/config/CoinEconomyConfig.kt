package com.kineticafeel.shortdrama.config

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale

/**
 * 同一份生效配置用于界面与结算。进行中的交易从开始时取得的配置快照取值。
 *
 * @property rewards 各入口的基础金币金额。
 * @property exchange 金币兑换现金的起兑量、分成和市场 eCPM。
 * @property spin 兑换转盘开关及各市场奖项。
 * @property cashPool 现金池当期规则的配置来源。期次创建后另存快照。
 * @property interactiveAd OkSpin 链接、市场和收益参数。
 * @property doublingEnabled 是否允许在到账弹窗或奖励历史主动看激励广告追加等额金币。
 * @property chestDailyLimit 宝箱每日成功领取上限，取 reward_config.json 的 chest.dailyDrawLimit。
 * @property chestCooldownMillis 同日两次宝箱机会之间的冷却毫秒数，由 countdownSeconds 换算。
 * @property watchRingDurationMillis 圆环达标所需的实际前台播放毫秒数，由 dramaReward.countdownSeconds 换算。
 */
data class CoinEconomyConfig(
    val rewards: CoinBaseRewards,
    val exchange: CoinExchangeConfig,
    val spin: ExchangeSpinConfig,
    val cashPool: CashPrizePoolConfig,
    val interactiveAd: InteractiveAdConfig,
    val doublingEnabled: Boolean,
    val chestDailyLimit: Int,
    val chestCooldownMillis: Long,
    val watchRingDurationMillis: Long,
)

/**
 * `coin_base_reward_config` 的基础奖励，全部使用整数金币。
 *
 * @property box 冷却结束后成功领取一次宝箱的金币。
 * @property watchRing 领取一轮有效播放进度的金币。
 * @property welcome 新人首次主动领取的金币。
 * @property pushPermission 从 Tasks 完成通知授权后一次性发放的金币。
 * @property floatingPermission 从 Tasks 完成悬浮窗授权后一次性发放的金币。
 * @property rewardedAd V6 独立激励广告的基础币额。当前 Task List 无此入口，保留配置兼容。
 * @property totalDrama 累计观看各档金币，按 daily_tasks_config.json 的 total_drama.tiers 排列。
 * @property unlockDrama 累计解锁各档金币，按 unlock_drama.tiers 排列。
 * @property boxReward 累计开箱各档金币，按 box_reward.tiers 排列，和单次开箱奖励分别计发。
 * @property watchAdsEarnCash 按当日领取顺序排列的基础金币。
 * @property checkIn 按 D1 至 D7 排列的签到金币。D2、D7 的附加抽奖类型由 [RewardConfigLoader] 读取。
 */
data class CoinBaseRewards(
    val box: Long,
    val watchRing: Long,
    val welcome: Long,
    val pushPermission: Long,
    val floatingPermission: Long,
    val rewardedAd: Long,
    val totalDrama: List<Long>,
    val unlockDrama: List<Long>,
    val boxReward: List<Long>,
    val checkIn: List<Long>,
    val watchAdsEarnCash: List<Long> = emptyList(),
)

/**
 * @property minimumCoins 兑换起兑量，单位为金币。实际可用门槛向上对齐到兑换步长。
 * @property shareRatio 分给用户的比例，取值大于 0 且不超过 1。
 * @property marketEcpm 市场代码对应的 USD 每千次价值。缺项按 1 计算。
 */
data class CoinExchangeConfig(
    val minimumCoins: Long,
    val shareRatio: BigDecimal,
    private val marketEcpm: Map<String, BigDecimal>,
) {
    /** 固定每 100 金币为一个兑换步长。 */
    val step: Long get() = STEP

    /** eCPM 的单位为美元／千次展示，未配置的市场按 1 计算。 */
    fun ecpm(market: String): BigDecimal = marketEcpm[market.marketKey()] ?: BigDecimal.ONE

    companion object {
        const val STEP = 100L
    }
}

/**
 * @property amount 一次中奖入账金额，以当前市场本币计。
 * @property probability 该奖项的抽取权重，0 表示不会抽中。结算按所有权重之和归一化。
 */
data class ExchangeSpinPrize(
    val amount: BigDecimal,
    val probability: BigDecimal,
)

/**
 * @property enabled 是否允许发放和使用兑换转盘资格。
 * @property marketPrizes 市场代码对应的奖项列表，按配置顺序放置。缺少有效列表的市场不开放。
 */
data class ExchangeSpinConfig(
    val enabled: Boolean,
    private val marketPrizes: Map<String, List<ExchangeSpinPrize>>,
) {
    /** 每日最多生成 3 个兑换转盘资格。 */
    val dailyLimit: Int get() = 3

    /** 开关与当前市场的有效奖项共同决定转盘是否可用。 */
    fun prizes(market: String): List<ExchangeSpinPrize>? = marketPrizes[market.marketKey()].takeIf { enabled }
}

/**
 * @property groupSize 一组所需的有效观看毫秒数或事件次数，由任务类型决定。
 * @property dailyLimit 按实际领取日统计的金币组数上限。null 表示不限组数，签到按每日一次处理。
 * @property multiplierDelta 手动领取一组增加的个人瓜分权重。
 * @property baseCoins 每个可领分组的基础金币，双倍时只追加这部分金额。
 */
data class CashPoolTaskConfig(
    val groupSize: Long,
    val dailyLimit: Int?,
    val multiplierDelta: BigDecimal,
    val baseCoins: Long,
)

/**
 * @property enabled 现金池活动开关。市场还需要有效的本币奖池金额。
 * @property qualifyingEpisodes 取得当期资格所需的有效观看集数。
 * @property initialMultiplier 达到观看资格时的初始瓜分权重。
 * @property tasks 按活动任务 ID 查找分组门槛、日上限、倍率及金币。
 * @property participantRanges 按期内日期排列的模拟人数闭区间，日期超过配置项时沿用最后一组。
 * @property marketAmounts 市场代码对应的每期奖池，本币金额。
 */
data class CashPrizePoolConfig(
    val enabled: Boolean,
    val qualifyingEpisodes: Int,
    val initialMultiplier: BigDecimal,
    val tasks: Map<String, CashPoolTaskConfig>,
    val participantRanges: List<IntRange>,
    private val marketAmounts: Map<String, BigDecimal>,
) {
    /** 固定使用本地日期 2026-12-01 起，每 7 天为一期。 */
    val startsOn: LocalDate get() = START_DATE
    val periodDays: Int get() = 7

    /** 生效奖池以当前市场的本币计价，缺少有效金额时该市场不开放。 */
    fun poolAmount(market: String): BigDecimal? = marketAmounts[market.marketKey()].takeIf { enabled }

    /** 各天的模拟人数取配置区间，人数展示时加上已取得资格的本人。 */
    fun participantRange(dayIndex: Int): IntRange =
        participantRanges[dayIndex.coerceIn(0, participantRanges.lastIndex)]

    /** 期内使用持久化规则，同一期的奖励和倍率不会随远端调价改变。 */
    fun toJson(): String = JSONObject()
        .put("enabled", enabled)
        .put("qualifying_episode_count", qualifyingEpisodes)
        .put("initial_multiplier", initialMultiplier.toPlainString())
        .put("pool_amount_by_market", JSONObject().apply {
            // 用十进制字符串保存当期金额，避免 Android 读回 JSON 数字时经过 Double。
            marketAmounts.forEach { (market, amount) -> put(market, amount.toPlainString()) }
        })
        .put("task_rewards", JSONObject(tasks.mapValues { (_, task) ->
            JSONObject()
                .put("group_size", task.groupSize)
                .put("daily_limit", task.dailyLimit ?: JSONObject.NULL)
                .put("multiplier_delta", task.multiplierDelta.toPlainString())
                .put("base_coins", task.baseCoins)
        }))
        .put("simulated_participant_ranges", JSONObject()
            .put("min", JSONArray(participantRanges.map { it.first }))
            .put("max", JSONArray(participantRanges.map { it.last })))
        .toString()

    companion object {
        private val START_DATE = LocalDate.of(2026, 12, 1)

        fun fromJson(raw: String): CashPrizePoolConfig? = parseCashPoolSnapshot(raw)
    }
}

/**
 * @property enabled 是否开放 OkSpin。还需有效 HTTPS 链接及当前市场 eCPM。
 * @property marketUrls 各市场传给内置 WebView 的链接模板。受支持的标记在启动会话时替换。
 * @property rewardCoins 前台累计时长达标并返回后的单次金币奖励。
 * @property dailyLimit 单用户按业务日最多领取的奖励次数。
 * @property marketEcpm 各市场美元每千次广告价值。首次加载成功时上报单次收益，达标返回时入账。
 */
data class InteractiveAdConfig(
    val enabled: Boolean,
    val rewardCoins: Long,
    val dailyLimit: Int,
    private val marketUrls: Map<String, String>,
    private val marketEcpm: Map<String, BigDecimal>,
) {
    /** 前台有效游玩达到 30 秒。 */
    val minimumPlayMillis: Long get() = 30_000L

    fun url(market: String): String? = marketUrls[market.marketKey()]

    /** 开关、当前市场 HTTPS 链接和 eCPM 都有效时才开放 OkSpin。eCPM 以美元／千次计。 */
    fun ecpm(market: String): BigDecimal? = marketEcpm[market.marketKey()].takeIf { enabled && url(market) != null }
}

internal fun String.marketKey(): String = trim().lowercase(Locale.ROOT)

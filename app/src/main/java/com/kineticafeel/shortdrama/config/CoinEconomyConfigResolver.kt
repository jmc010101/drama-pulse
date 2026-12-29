package com.kineticafeel.shortdrama.config

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.math.BigDecimal
import java.net.URI

/** Firebase V6 键。活动开关独立于活动规则，每个市场仍须有有效的规则才可开放。 */
internal object CoinEconomyConfigKeys {
    const val BASE_REWARDS = "coin_base_reward_config"
    const val DOUBLING_ENABLED = "coin_reward_doubling_enabled"
    const val EXCHANGE_ECPM = "coin_exchange_ecpm_by_market"
    const val EXCHANGE_MINIMUM = "coin_exchange_min_coins"
    const val EXCHANGE_SHARE = "coin_exchange_user_share_ratio"
    const val SPIN_ENABLED = "exchange_bonus_spin_enabled"
    const val SPIN_PRIZES = "exchange_bonus_spin_prizes_by_market"
    const val CASH_POOL_ENABLED = "cash_prize_pool_event_enabled"
    const val CASH_POOL = "cash_prize_pool_config"
    const val INTERACTIVE_ENABLED = "interactive_ad_entry_enabled"
    const val INTERACTIVE_URL_PREFIX = "interactive_ad_url_"
    const val INTERACTIVE_REWARD = "interactive_ad_reward_coins"
    const val INTERACTIVE_DAILY_LIMIT = "interactive_ad_daily_reward_limit"
    const val INTERACTIVE_ECPM_PREFIX = "interactive_ad_ecpm_"

    // OkSpin 的链接与 eCPM 由配置管理器按 AppMarket 支持的市场追加。
    val remoteKeys = setOf(
        BASE_REWARDS, DOUBLING_ENABLED, EXCHANGE_ECPM, EXCHANGE_MINIMUM, EXCHANGE_SHARE,
        SPIN_ENABLED, SPIN_PRIZES, CASH_POOL_ENABLED, CASH_POOL, INTERACTIVE_ENABLED,
        INTERACTIVE_REWARD, INTERACTIVE_DAILY_LIMIT,
    )
}

object CashPoolTaskIds {
    const val WATCH_TIME = "cash_pool_watch_time"
    const val WATCH_EPISODES = "cash_pool_watch_episodes"
    const val FULL_DRAMA = "cash_pool_full_drama"
    const val CHECK_IN = "cash_pool_check_in"
    const val RING_CLAIM = "cash_pool_ring_claim"
    const val BOX_CLAIM = "cash_pool_box_claim"

    internal val all = listOf(WATCH_TIME, WATCH_EPISODES, FULL_DRAMA, CHECK_IN, RING_CLAIM, BOX_CLAIM)
}

internal data class CoinEconomyConfigResolution(
    val config: CoinEconomyConfig,
    val cacheJson: String,
    val appliedKeys: Set<String>,
    val rejectedKeys: Set<String>,
    val cachedKeys: Set<String>,
)

/** 逐字段按 Firebase 已激活值、已验证缓存、包内配置的顺序取值，再发布完整快照。 */
internal class CoinEconomyConfigResolver(
    bundledJson: String,
    rewardJson: String,
) {
    private val bundled = JSONObject(bundledJson.keepDecimalPrecision())
    private val timings = JSONObject(rewardJson)

    fun resolve(cached: String? = null, remote: Map<String, String> = emptyMap()): CoinEconomyConfigResolution {
        val inputs = JSONObject()
        val rejected = linkedSetOf<String>()
        val previous = cached?.takeIf(String::isNotBlank)?.let { raw ->
            runCatching { JSONObject(raw.keepDecimalPrecision()) }.getOrElse {
                rejected.add("cache")
                null
            }
        }
        remote.forEach { (key, raw) ->
            if (key.isMarketConfigKey(CoinEconomyConfigKeys.INTERACTIVE_URL_PREFIX)) {
                inputs.put(key, raw.trim())
            } else if (raw.isNotBlank() &&
                (key in CoinEconomyConfigKeys.remoteKeys || key.isMarketConfigKey(CoinEconomyConfigKeys.INTERACTIVE_ECPM_PREFIX))
            ) {
                val parsed = runCatching {
                    val parser = JSONTokener(raw.keepDecimalPrecision())
                    val value = parser.nextValue()
                    require(parser.nextClean() == '\u0000')
                    inputs.put(key, value)
                }
                if (parsed.isFailure) rejected.add(key)
            }
        }
        val selected = ConfigSelections(rejected)
        val values = ConfigFields(bundled, previous, inputs, selected)
        val base = values.section(CoinEconomyConfigKeys.BASE_REWARDS)
        // 起兑门槛可能不是步长整数倍，按实际可兑换的最低金币数校验分成和 eCPM。
        val exchangeStep = CoinExchangeConfig.STEP
        val minimumCoins = values.required(CoinEconomyConfigKeys.EXCHANGE_MINIMUM) {
            positiveLong(it)?.takeIf { minimum ->
                val remainder = minimum % exchangeStep
                remainder == 0L || minimum <= Long.MAX_VALUE - (exchangeStep - remainder)
            }
        }
        val minimumConvertible = ((minimumCoins - 1) / exchangeStep + 1) * exchangeStep
        val atMinimum = BigDecimal.valueOf(minimumConvertible)
        val atMaximum = BigDecimal.valueOf(Long.MAX_VALUE)
        val exchangeShare = values.required(CoinEconomyConfigKeys.EXCHANGE_SHARE) { raw ->
            positiveFraction(raw)?.takeIf { atMinimum * it >= BigDecimal.ONE }
        }
        val ecpm = values.section(CoinEconomyConfigKeys.EXCHANGE_ECPM, normalizeMarketKeys = true)
        // 保证起兑时能入账至少一个微美元，并拦截起兑金额就已超出账本范围的汇率。
        val marketEcpm = ecpm.markets { raw ->
            positiveDecimal(raw)?.takeIf { atMinimum * it * exchangeShare in BigDecimal.ONE..atMaximum }
        }
        val keys = values.keys()
        val interactiveUrlPrefix = CoinEconomyConfigKeys.INTERACTIVE_URL_PREFIX
        val interactiveEcpmPrefix = CoinEconomyConfigKeys.INTERACTIVE_ECPM_PREFIX

        fun tierAmounts(id: String): List<Long> {
            val defaults = base.bundledValue(id, ::positiveLongList)
            // 整组币额按旧档位顺序校验。过渡版对象格式只提取 coins，缓存统一写成金额数组。
            return base.optional(id, cacheValue = { JSONArray(it) }) { raw ->
                (positiveLongList(raw) ?: legacyTierAmounts(raw))?.takeIf { it.size == defaults.size }
            } ?: defaults
        }
        // 金币数组必须覆盖全部签到日，单项错误时保留上一份完整的签到金额。
        val checkInDays = timings.getJSONObject("checkIn").getJSONArray("days").length()

        val config = CoinEconomyConfig(
            rewards = CoinBaseRewards(
                box = base.required("box", ::positiveLong),
                watchRing = base.required("watch_ring", ::positiveLong),
                welcome = base.required("welcome", ::positiveLong),
                pushPermission = base.required("push_permission", ::positiveLong),
                floatingPermission = base.required("floating_permission", ::positiveLong),
                rewardedAd = base.required("rewarded_ad", ::positiveLong),
                totalDrama = tierAmounts("total_drama"),
                unlockDrama = tierAmounts("unlock_drama"),
                boxReward = tierAmounts("box_reward"),
                checkIn = base.required("check_in") { positiveLongList(it)?.takeIf { days -> days.size == checkInDays } },
                watchAdsEarnCash = base.optional("watch_ads_earn_cash", cacheValue = { JSONArray(it) }) { raw ->
                    if (raw is JSONArray && raw.length() == 0) emptyList() else positiveLongList(raw)
                } ?: emptyList(),
            ),
            exchange = CoinExchangeConfig(
                minimumCoins = minimumCoins,
                shareRatio = exchangeShare,
                marketEcpm = marketEcpm,
            ),
            spin = ExchangeSpinConfig(
                enabled = values.required(CoinEconomyConfigKeys.SPIN_ENABLED, ::boolean),
                marketPrizes = values.section(CoinEconomyConfigKeys.SPIN_PRIZES, normalizeMarketKeys = true)
                    .markets(::spinPrizes),
            ),
            cashPool = readCashPool(
                values.section(CoinEconomyConfigKeys.CASH_POOL),
                values.required(CoinEconomyConfigKeys.CASH_POOL_ENABLED, ::boolean),
            ),
            interactiveAd = InteractiveAdConfig(
                enabled = values.required(CoinEconomyConfigKeys.INTERACTIVE_ENABLED, ::boolean),
                rewardCoins = values.required(CoinEconomyConfigKeys.INTERACTIVE_REWARD, ::positiveLong),
                dailyLimit = values.optional(CoinEconomyConfigKeys.INTERACTIVE_DAILY_LIMIT, parse = ::positiveInt) ?: 5,
                marketUrls = keys.filter { it.isMarketConfigKey(interactiveUrlPrefix) }.mapNotNull { key ->
                    values.optional(key, parse = ::interactiveLink)?.url?.let { key.removePrefix(interactiveUrlPrefix) to it }
                }.toMap(),
                marketEcpm = keys.filter { it.isMarketConfigKey(interactiveEcpmPrefix) }.mapNotNull { key ->
                    values.optional(key, parse = ::positiveDecimal)?.let { key.removePrefix(interactiveEcpmPrefix) to it }
                }.toMap(),
            ),
            doublingEnabled = values.required(CoinEconomyConfigKeys.DOUBLING_ENABLED, ::boolean),
            chestDailyLimit = requireNotNull(positiveInt(timings.getJSONObject("chest").get("dailyDrawLimit"))),
            chestCooldownMillis = secondsToMillis(requireNotNull(positiveLong(timings.getJSONObject("chest").get("countdownSeconds")))),
            watchRingDurationMillis = secondsToMillis(requireNotNull(positiveLong(timings.getJSONObject("dramaReward").get("countdownSeconds")))),
        )
        return CoinEconomyConfigResolution(
            config, selected.overrides.toString(), selected.applied, selected.rejected, selected.cached,
        )
    }
}

internal fun parseCashPoolSnapshot(raw: String): CashPrizePoolConfig? = runCatching {
    val values = ConfigFields(JSONObject(raw), null, null, ConfigSelections(linkedSetOf()))
    readCashPool(values, values.bundledValue("enabled", ::boolean))
}.getOrNull()

/** 当期快照和远端配置共用奖池规则校验。活动日期、期长、观看比例由业务固定。 */
private fun readCashPool(values: ConfigFields, enabled: Boolean): CashPrizePoolConfig {
    val tasks = values.section("task_rewards")
    return CashPrizePoolConfig(
        enabled = enabled,
        qualifyingEpisodes = values.required("qualifying_episode_count", ::positiveInt),
        initialMultiplier = values.required("initial_multiplier", ::positiveDecimal),
        tasks = CashPoolTaskIds.all.associateWith { task ->
            val entry = tasks.section(task)
            CashPoolTaskConfig(
                groupSize = entry.required("group_size", ::positiveLong),
                dailyLimit = entry.required("daily_limit", ::dailyLimit).value,
                multiplierDelta = entry.required("multiplier_delta", ::nonnegativeDecimal),
                baseCoins = entry.required("base_coins", ::positiveLong),
            )
        },
        participantRanges = values.required("simulated_participant_ranges", ::participantRanges),
        marketAmounts = values.section("pool_amount_by_market", normalizeMarketKeys = true).markets(::positiveDecimal),
    )
}

private class ConfigSelections(val rejected: MutableSet<String>) {
    val overrides = JSONObject()
    val applied = linkedSetOf<String>()
    val cached = linkedSetOf<String>()

    // 只持久化生效的远端覆盖字段，缺省字段下次仍可使用随 App 升级的包内配置。
    fun record(path: List<String>, value: Any, remote: Boolean) {
        val parent = path.dropLast(1).fold(overrides) { obj, key ->
            obj.optJSONObject(key) ?: JSONObject().also { obj.put(key, it) }
        }
        parent.put(path.last(), value)
        (if (remote) applied else cached).add(path.joinToString("."))
    }
}

/** 在线字段逐项验证，缺项沿用同字段缓存。整组数组先验证完整，再替换旧值。 */
private class ConfigFields(
    private val bundled: JSONObject?,
    private val cached: JSONObject?,
    private val remote: JSONObject?,
    private val selections: ConfigSelections,
    private val prefix: List<String> = emptyList(),
) {
    fun section(key: String, normalizeMarketKeys: Boolean = false): ConfigFields {
        fun child(root: JSONObject?): JSONObject? {
            val source = root?.optJSONObject(key) ?: return null
            if (!normalizeMarketKeys) return source
            return JSONObject().apply {
                source.keys().forEach { market -> put(market.marketKey(), source.get(market)) }
            }
        }
        if (remote?.has(key) == true && remote.optJSONObject(key) == null) reject(key)
        return ConfigFields(child(bundled), child(cached), child(remote), selections, prefix + key)
    }

    fun keys(): Set<String> = buildSet {
        bundled?.keys()?.forEach(::add)
        cached?.keys()?.forEach(::add)
        remote?.keys()?.forEach(::add)
    }

    fun <T : Any> required(key: String, parse: (Any) -> T?): T =
        requireNotNull(optional(key, parse = parse)) { "Invalid bundled configuration: ${(prefix + key).joinToString(".")}" }

    fun <T : Any> bundledValue(key: String, parse: (Any) -> T?): T =
        requireNotNull(bundled?.opt(key)?.let(parse)) { "Invalid bundled configuration: ${(prefix + key).joinToString(".")}" }

    fun <T : Any> optional(key: String, cacheValue: ((T) -> Any)? = null, parse: (Any) -> T?): T? {
        remote?.opt(key)?.let { raw ->
            parse(raw)?.let {
                selections.record(prefix + key, cacheValue?.invoke(it) ?: raw, remote = true)
                return it
            }
            reject(key)
        }
        cached?.opt(key)?.let { raw ->
            parse(raw)?.let {
                selections.record(prefix + key, cacheValue?.invoke(it) ?: raw, remote = false)
                return it
            }
            reject(key)
        }
        return bundled?.opt(key)?.let(parse)
    }

    fun <T : Any> markets(parse: (Any) -> T?): Map<String, T> = keys()
        .filter { it.length == 2 && it.all { char -> char in 'a'..'z' } }
        .mapNotNull { code ->
            optional(code) { raw ->
                // JSON null 明确移除该市场，缺字段仍沿用上一份有效配置。
                if (raw === JSONObject.NULL) MarketValue<T>(null) else parse(raw)?.let(::MarketValue)
            }?.value?.let { code to it }
        }.toMap()

    private fun reject(key: String) {
        selections.rejected.add((prefix + key).joinToString("."))
    }
}

private data class MarketValue<T>(val value: T?)
private data class DailyLimit(val value: Int?)
private data class InteractiveLink(val url: String?)

// Android JSON 会把小数先转 Double，非有限数会导致整个对象抛错。保留原数值文本，逐字段校验。
private val NUMBER_TOKEN = Regex(
    """"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|(?<![^\s:,\[])(?:-?(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][+-]?\d+)?|NaN|[+-]?Infinity)(?=[\s,}\]]|$)""",
)

private fun String.keepDecimalPrecision(): String = NUMBER_TOKEN.replace(this) { match ->
    val token = match.value
    if (token.first() == '"' || token.first() == '\'') token else "\"$token\""
}

private fun String.isMarketConfigKey(prefix: String): Boolean =
    startsWith(prefix) && length == prefix.length + 2 && takeLast(2).all { it in 'a'..'z' }

private fun boolean(value: Any): Boolean? = value as? Boolean

private fun decimal(value: Any): BigDecimal? {
    val raw = when (value) {
        is Number -> value.toString()
        is String -> value.trim() // 缓存和活动期快照可以用字符串无损保存十进制数值。
        else -> return null
    }
    return raw.toBigDecimalOrNull()
        ?.takeIf { it.scale() in -18..18 && it.abs() <= BigDecimal.valueOf(Long.MAX_VALUE) }
        ?.stripTrailingZeros()
}

private fun nonnegativeDecimal(value: Any): BigDecimal? = decimal(value)?.takeIf { it.signum() >= 0 }
private fun positiveDecimal(value: Any): BigDecimal? = decimal(value)?.takeIf { it.signum() > 0 }
private fun positiveFraction(value: Any): BigDecimal? = positiveDecimal(value)?.takeIf { it <= BigDecimal.ONE }

private fun long(value: Any): Long? = decimal(value)?.let { runCatching { it.longValueExact() }.getOrNull() }
private fun positiveLong(value: Any): Long? = long(value)?.takeIf { it > 0 }

private fun positiveInt(value: Any): Int? = positiveLong(value)?.takeIf { it <= Int.MAX_VALUE }?.toInt()

// 现金池任务显式 null 表示不限次数，解析失败仍交给逐字段兜底。
private fun dailyLimit(value: Any): DailyLimit? =
    if (value === JSONObject.NULL) DailyLimit(null) else positiveInt(value)?.let(::DailyLimit)

private fun secondsToMillis(seconds: Long): Long = Math.multiplyExact(seconds, 1_000L)

private fun JSONArray.items(): List<Any> = List(length()) { get(it) }

private fun positiveLongList(value: Any): List<Long>? =
    (value as? JSONArray)?.items()?.takeIf { it.isNotEmpty() }
        ?.map { positiveLong(it) ?: return null }

/** 兼容过渡版本的 Firebase/缓存格式。门槛统一从 daily_tasks_config.json 读取。 */
private fun legacyTierAmounts(value: Any): List<Long>? =
    (value as? JSONArray)?.items()?.map { item ->
        (item as? JSONObject)?.opt("coins")?.let(::positiveLong) ?: return null
    }

private fun participantRanges(value: Any): List<IntRange>? {
    val ranges = value as? JSONObject ?: return null
    val minimum = ranges.optJSONArray("min")?.items() ?: return null
    val maximum = ranges.optJSONArray("max")?.items() ?: return null
    if (minimum.isEmpty() || minimum.size != maximum.size) return null
    return minimum.zip(maximum).map { (lower, upper) ->
        val min = positiveInt(lower) ?: return null
        val max = positiveInt(upper)?.takeIf { it in min until Int.MAX_VALUE } ?: return null
        min..max
    }
}

private fun spinPrizes(value: Any): List<ExchangeSpinPrize>? {
    val prizes = value as? JSONArray ?: return null
    return prizes.items().map { item ->
        val prize = item as? JSONObject ?: return null
        val amount = prize.opt("amount")?.let(::positiveDecimal) ?: return null
        val probability = prize.opt("probability")?.let(::nonnegativeDecimal)
            ?.takeIf { it <= BigDecimal.valueOf(100) } ?: return null
        ExchangeSpinPrize(amount, probability)
    }.takeIf { items -> items.any { it.probability.signum() > 0 } }
}

private fun interactiveLink(value: Any): InteractiveLink? {
    val raw = (value as? String)?.trim() ?: return null
    if (raw.isEmpty()) return InteractiveLink(null)
    // 验证链接的 HTTPS 来源，保留厂商 URL 中待替换的参数宏。
    val uri = runCatching { URI(raw.replace("{", "%7B").replace("}", "%7D")) }.getOrNull() ?: return null
    return if (uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() && uri.userInfo == null) {
        InteractiveLink(raw)
    } else null
}

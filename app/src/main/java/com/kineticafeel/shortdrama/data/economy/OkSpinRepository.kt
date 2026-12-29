package com.kineticafeel.shortdrama.data.economy

import android.content.Context
import android.os.SystemClock
import com.android.common.bill.ads.util.GoogleMobileAdsConsentManager
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.analytics.reportOkSpinRevenue
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.CoinEconomyConfigManager
import com.kineticafeel.shortdrama.config.MoneyConfigLoader
import com.kineticafeel.shortdrama.i18n.resolveAppLanguage
import com.kineticafeel.shortdrama.ui.screens.withdraw.PayoutEventReporter
import java.math.BigDecimal
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import net.corekit.core.log.CoreLogger
import net.corekit.metrics.adjust.AdjustTracker
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private const val SOURCE = "interactive_ad"

/**
 * 从打开 OkSpin 到返回 App 的一次会话，保存打开时的计算依据。
 *
 * @property id 会话业务 ID，用于防重入账及归因。
 * @property url 用于 WebView 的 HTTPS 地址，已替换受支持的参数标记。
 * @property market 打开时的市场，返回结算前复核。
 * @property minimumPlayMillis 有效前台游玩所需毫秒数。
 * @property dailyLimit 会话对应的领奖日上限。
 * @property rewardCoins 达标后到账的基础金币。
 * @param ecpm 对应市场的 USD 每千次广告价值。
 * @property languageTag 会话开始时的语言标签。
 * @property timer 按单调时钟累计列表首次打开后的前台可见时长。
 * @property onRevenue 首次成功加载列表时，按打开时的配置上报单次 USD 收益。
 */
internal class OkSpinSession internal constructor(
    val id: String,
    val url: String,
    val market: AppMarket,
    val minimumPlayMillis: Long,
    internal val dailyLimit: Int,
    internal val rewardCoins: Long,
    ecpm: BigDecimal,
    internal val languageTag: String,
    internal val timer: OkSpinTimer,
    private val onRevenue: (Double) -> Unit,
) {
    internal val revenueUsd = ecpm.movePointLeft(3)
    private val revenueReported = AtomicBoolean(false)

    /** 防止同一个 WebView 返回事件重复开始结算。账本仍会校验会话流水 ID。 */
    internal val returned = AtomicBoolean(false)

    fun onListLoaded() {
        if (returned.get() || !revenueReported.compareAndSet(false, true)) return
        runCatching { onRevenue(revenueUsd.toDouble()) }
            .onFailure { CoreLogger.w("OkSpin: unable to schedule revenue report", it) }
    }
}

/** 返回结果与成功结算的回执。未入账时 receipt 为空。 */
internal data class OkSpinResult(val outcome: OkSpinOutcome, val receipt: RewardReceipt? = null)

internal class OkSpinRepository private constructor(
    private val context: Context,
    private val dao: EconomyDao,
    private val payoutDao: OkSpinPayoutDao,
    private val wallet: RewardWallet,
    private val moneyEnabled: Boolean,
) {
    private val revenueScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun recoverPayoutReports() = PayoutEventReporter.get(context).resumePending()

    suspend fun hasRewardQuota(session: OkSpinSession): Boolean {
        val day = rewardBusinessDay(System.currentTimeMillis())
        return dao.countGrants(SOURCE, day) < session.dailyLimit
    }

    suspend fun start(market: AppMarket): OkSpinSession? {
        val config = gatedConfig(market) ?: run {
            CoreLogger.d("OkSpin: launch blocked market=${market.key} reason=activity_unavailable")
            return null
        }
        val ecpm = config.ecpm(market.key) ?: return null
        val template = config.url(market.key) ?: return null
        val url = resolveUrl(template) ?: run {
            CoreLogger.d("OkSpin: launch blocked market=${market.key} reason=invalid_url")
            return null
        }
        if (gatedConfig(market) == null) {
            CoreLogger.d("OkSpin: launch blocked market=${market.key} reason=activity_changed")
            return null
        }
        val id = UUID.randomUUID().toString()
        val languageTag = context.resolveAppLanguage().tag
        val session = OkSpinSession(
            id, url, market, config.minimumPlayMillis, config.dailyLimit, config.rewardCoins, ecpm,
            languageTag, OkSpinTimer(SystemClock::elapsedRealtime),
        ) { usd ->
            // 只上报打开时的原始模板。带设备标识的 url 仅用于 WebView 加载。
            revenueScope.launch {
                reportOkSpinRevenue(id, market, languageTag, template, usd)
            }
        }
        CoreLogger.d("OkSpin: start adSessionId=$id market=${market.key} minimumPlayMillis=${session.minimumPlayMillis} " +
            "dailyLimit=${session.dailyLimit} coins=${session.rewardCoins} ecpm=$ecpm")
        ReelPerksAnalytics.walletEvent("interactive_ad_entry_click", mapOf("ad_session_id" to id))
        return session
    }

    suspend fun finish(session: OkSpinSession): OkSpinResult {
        val result = settleOkSpin(
            session, dao, payoutDao, wallet,
            isActive = { gatedConfig(session.market) != null },
        )
        result.outcome.analyticsValue?.let { value ->
            ReelPerksAnalytics.walletEvent("interactive_ad_session_result", mapOf("ad_session_id" to session.id,
                "result" to value, "play_duration_ms" to session.timer.elapsedMillis().takeIf { session.timer.everLoaded }))
        }
        result.receipt?.let { receipt ->
            recoverPayoutReports()
            wallet.report(receipt, withAd = null)
        }
        return result
    }

    private fun gatedConfig(market: AppMarket) = CoinEconomyConfigManager.current()?.interactiveAd?.takeIf {
        moneyEnabled && market.key == AppMarket.current().key && it.ecpm(market.key) != null
    }

    private suspend fun resolveUrl(template: String): String? = coroutineScope {
        val url = template.toHttpUrlOrNull()?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }
            ?: return@coroutineScope null
        val queryValues = (0 until url.querySize).map { url.queryParameterName(it) to url.queryParameterValue(it) }
        val withGaId = queryValues.any { (_, value) -> value?.contains("{gaid}") == true }
        val withAdjustId = queryValues.any { (_, value) ->
            value?.let { "{custom_iser_id}" in it || "{custom_user_id}" in it } == true
        }
        val canRequestAds = GoogleMobileAdsConsentManager.getInstance(context).canRequestAds
        val gaid = async { if (canRequestAds && withGaId) AdjustTracker.retrieveGoogleAdvertisingId(context).orEmpty() else "" }
        val adjustId = async { if (canRequestAds && withAdjustId) AdjustTracker.retrieveAdidOrNull().orEmpty() else "" }
        val configured = url.newBuilder().query(null)
        queryValues.forEach { (key, value) ->
            configured.addQueryParameter(key, value?.replace("{gaid}", gaid.await())
                ?.replace("{custom_iser_id}", adjustId.await())?.replace("{custom_user_id}", adjustId.await()))
        }
        configured.build().toString()
    }

    companion object {
        @Volatile private var instance: OkSpinRepository? = null

        fun get(context: Context): OkSpinRepository = instance ?: synchronized(this) {
            instance ?: run {
                val app = context.applicationContext
                val database = EconomyDatabase.get(app)
                OkSpinRepository(app, database.economyDao(), database.okSpinPayoutDao(), RewardWallet.get(app),
                    MoneyConfigLoader.load(app)).also { instance = it }
            }
        }
    }
}

/** 返回时只结算达标奖励、本地广告收益和支付队列，第三方曝光独立于领奖条件。 */
internal suspend fun settleOkSpin(
    session: OkSpinSession,
    dao: EconomyDao,
    payoutDao: OkSpinPayoutDao,
    wallet: RewardWallet,
    nowMillis: () -> Long = System::currentTimeMillis,
    isActive: () -> Boolean,
): OkSpinResult {
    if (!session.returned.compareAndSet(false, true)) {
        CoreLogger.d("OkSpin: duplicate return adSessionId=${session.id}")
        return OkSpinResult(OkSpinOutcome.DUPLICATE)
    }
    val elapsed = session.timer.close()
    val at = nowMillis()
    val day = rewardBusinessDay(at)
    val revenue = session.revenueUsd
    val result = wallet.atomic {
        val market = session.market
        if (!isActive()) return@atomic OkSpinResult(OkSpinOutcome.UNAVAILABLE)
        val grantId = "$SOURCE:${session.id}"
        if (dao.entry(grantId) != null) return@atomic OkSpinResult(OkSpinOutcome.DUPLICATE)
        val grantCount = dao.countGrants(SOURCE, day)
        val outcome = okSpinOutcome(session.timer.everLoaded, elapsed, session.minimumPlayMillis,
            grantCount, session.dailyLimit)
        CoreLogger.d("OkSpin: settlement eligibility id=$grantId claims=$grantCount limit=${session.dailyLimit} day=$day result=$outcome")
        if (outcome != OkSpinOutcome.QUALIFIED) return@atomic OkSpinResult(outcome)
        // 收益、日额度、金币及待支付服务上报共用会话 ID，一次事务落盘。
        val entry = RewardEntryEntity(grantId, "COIN", session.rewardCoins, source = SOURCE, createdAtMillis = at,
            market = market.key, doubleEligible = true, businessDay = day, adSessionId = session.id)
        val receipt = wallet.credit(entry, isActive) ?: return@atomic OkSpinResult(OkSpinOutcome.UNAVAILABLE)
        dao.addAdRevenueMicros(usdMicros(revenue))
        payoutDao.insert(OkSpinPayoutEntity(grantId, revenue.toDouble(), market.key, session.languageTag, at))
        OkSpinResult(outcome, receipt)
    }
    CoreLogger.d("OkSpin: returned adSessionId=${session.id} market=${session.market.key} elapsedMillis=$elapsed " +
        "minimumPlayMillis=${session.minimumPlayMillis} day=$day result=${result.outcome}")
    result.receipt?.let { receipt ->
        CoreLogger.d("OkSpin: revenue committed id=${receipt.entry.id} delta=+${usdMicros(revenue)} unit=USD_MICROS")
    }
    return result
}

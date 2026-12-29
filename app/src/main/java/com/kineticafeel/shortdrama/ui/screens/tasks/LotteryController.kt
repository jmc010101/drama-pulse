package com.kineticafeel.shortdrama.ui.screens.tasks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.config.LotteryConfig
import com.kineticafeel.shortdrama.config.LotteryConfigLoader
import com.kineticafeel.shortdrama.config.LotteryOnlineConfig
import com.kineticafeel.shortdrama.config.LotteryPrize
import com.kineticafeel.shortdrama.config.LotteryPrizeType
import com.kineticafeel.shortdrama.data.economy.AdRevenueStore
import com.kineticafeel.shortdrama.data.economy.LotteryStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.corekit.core.log.CoreLogger
import kotlin.random.Random

/** 抽奖流程阶段：Idle（入场，可点 Start）→ Spinning（转盘跑灯）→ Result（结果，中奖与否）。 */
sealed interface LotteryPhase {
    data object Idle : LotteryPhase
    data object Spinning : LotteryPhase

    /** 抽奖结果。[won] = 当前广告价值是否覆盖最终奖品金额（中奖弹中奖框，否则未中奖框）。 */
    data class Result(val won: Boolean) : LotteryPhase
}

/**
 * 「抽奖」独立控制器：持有 8 格转盘内容 + 当前跑灯位置 + 阶段，并驱动「跑灯 → 落定 → 判定中奖」。
 *
 * 设计要点（对齐需求）：
 *  - 点 Start 时读 [AdRevenueStore] 的累计广告价值，达到生效提现抽奖档的美元基准金额即中奖。
 *  - 跑灯落点由结果决定：**中奖落到最终奖品格**、**未中奖落到「No price」格**——
 *    转盘视觉上「停在哪格」始终与结果一致。
 *  - 无论中奖与否，结果产生即写 [LotteryStore.markDrawn]：永久激活提现 lotteryGated 档位（tier_02）
 *    的展示；中奖再按在线参数快照「下一次该档提现观看门槛」（0 = 豁免，正数 = 指定集数）。
 *
 * 跑灯顺时针绕外圈（格子按外圈顺序 0..7 排布，中心是 Start 按钮）：先快后慢缓停到目标格，营造
 * 悬念，再短暂停顿后弹出结果框。
 */
@Stable
class LotteryController internal constructor(
    private val scope: CoroutineScope,
    val config: LotteryConfig,
    private val store: LotteryStore,
    private val adRevenueStore: AdRevenueStore,
    private val loadNextWatchThreshold: suspend () -> Int = { 0 },
    private val random: Random = Random.Default,
) {
    /** 转盘 8 格内容（外圈顺序）。组合期内固定一次随机分布，含恰好一格最终奖品 + 恰好一格 No price。 */
    val board: List<LotteryPrize> = buildBoard()

    /** 最终奖品所在格下标（中奖落点）。无最终奖品时回退 0。 */
    private val finalIndex: Int = board.indexOfFirst { it.final }.coerceAtLeast(0)

    /** 「No price」格下标（未中奖落点）。无 No price 格时回退到最终奖品格。 */
    private val noPriceIndex: Int =
        board.indexOfFirst { it.type == LotteryPrizeType.NONE }.takeIf { it >= 0 } ?: finalIndex

    /** 当前流程阶段。 */
    var phase by mutableStateOf<LotteryPhase>(LotteryPhase.Idle)
        private set

    /** 当前跑灯高亮的格子下标；-1 = 无高亮（Idle / 落定前）。 */
    var highlight by mutableIntStateOf(-1)
        private set

    /** 防重入：一次抽奖未结束前忽略再次点击 Start。 */
    private var running = false

    /** 生效的美元中奖门槛，无最终奖品时为 0（永不中奖）。 */
    private val winThreshold: Double get() = config.finalPrize?.amount ?: 0.0

    /** 点击「Start」：先判定中奖，再跑灯落定到对应结果格、弹结果框。重复点击 / 非 Idle 阶段忽略。 */
    fun start(source: String) {
        if (running || phase != LotteryPhase.Idle) {
            CoreLogger.d("Lottery: start ignored source=$source phase=$phase")
            return
        }
        running = true
        // 同一次抽奖的门槛、结果和失败日志用同一个 ID 关联。
        val drawId = "$source:${System.currentTimeMillis()}"
        scope.launch {
            try {
                spin(source, drawId)
            } catch (cancelled: CancellationException) {
                CoreLogger.d("Lottery: cancelled id=$drawId")
                throw cancelled
            } catch (error: Exception) {
                CoreLogger.e("Lottery: failed id=$drawId", error)
                throw error
            } finally {
                running = false
            }
        }
    }

    /** 关闭结果框（点「Got it」）：回到 Idle，UI 据此收起整个抽奖弹框。 */
    fun dismissResult() {
        if (phase is LotteryPhase.Result) {
            phase = LotteryPhase.Idle
            highlight = -1
        }
    }

    private suspend fun spin(source: String, drawId: String) {
        phase = LotteryPhase.Spinning
        val cells = board.size
        if (cells == 0) { // 兜底：无格子直接判负收场，避免卡死
            CoreLogger.w("Lottery: empty board id=$drawId")
            resolve(won = false, grantedWatchThreshold = null, source = source, adValue = 0.0, drawId = drawId)
            return
        }
        // 点 Start 即按权威广告价值定结果：>= 最终奖品金额即中奖。落点随结果——中奖落最终奖品格、
        // 未中奖落 No price 格，使「停在哪格」与结果一致。
        val adValue = adRevenueStore.currentAmount()
        val won = winThreshold > 0.0 && adValue >= winThreshold
        // Application 启动阶段缓存的在线配置只控制中奖后发放的“一次性下次观看门槛”，
        // 不改变中奖判定与 tier_02 激活。读取缓存异常时保持历史行为（门槛 0）。
        val grantedWatchThreshold = if (won) {
            runCatching { loadNextWatchThreshold().coerceAtLeast(0) }.getOrElse { error ->
                CoreLogger.w("Lottery: next watch threshold unavailable id=$drawId fallback=0", error)
                0
            }
        } else {
            null
        }
        val target = if (won) finalIndex else noPriceIndex
        CoreLogger.d(
            "Lottery: evaluated id=$drawId adValueUsd=$adValue winThresholdUsd=$winThreshold " +
                "won=$won grantedWatchThreshold=$grantedWatchThreshold target=$target",
        )

        // 顺时针跑满 [SPIN_LOOPS] 圈后落到 target：从 0 起步走 totalSteps 步，末步恰好 = target。
        val totalSteps = SPIN_LOOPS * cells + target
        for (step in 1..totalSteps) {
            highlight = step % cells
            delay(stepDelayMs(step.toFloat() / totalSteps))
        }
        highlight = target // 落定在结果对应格

        delay(RESULT_HOLD_MS) // 在落点格上短暂停顿，制造揭晓悬念
        resolve(won, grantedWatchThreshold, source, adValue, drawId)
    }

    private fun resolve(
        won: Boolean,
        grantedWatchThreshold: Int?,
        source: String,
        adValue: Double,
        drawId: String,
    ) {
        // 抽奖完成即激活旧提现档。已有未使用权益时保留原门槛，中奖值只补到空位。
        store.markDrawn(grantedWatchThreshold)
        val outcome = store.current()
        CoreLogger.d(
            "Lottery: result recorded id=$drawId won=$won drawn=${outcome.drawn} " +
                "pendingWatchThreshold=${outcome.pendingWatchThreshold}",
        )
        ReelPerksAnalytics.lotterySpin(
            source = source,
            result = if (won) ReelPerksAnalytics.LotteryResult.WIN else ReelPerksAnalytics.LotteryResult.LOSE,
            prizeAmount = if (won) winThreshold else 0.0,
        )
        if (won) {
            ReelPerksAnalytics.rewardClaim(
                rewardSource = ReelPerksAnalytics.RewardSource.LOTTERY,
                amount = winThreshold,
                balanceAfter = adValue,
                withAd = false,
            )
        }
        phase = LotteryPhase.Result(won)
    }

    /**
     * 跑灯单步延时（毫秒）：随进度 0→1 由快到慢（三次方缓出），末段明显减速缓停。
     * [progress] 为当前步占总步数的比例。
     */
    private fun stepDelayMs(progress: Float): Long {
        val eased = progress * progress * progress
        return (FAST_STEP_MS + (SLOW_STEP_MS - FAST_STEP_MS) * eased).toLong()
    }

    /**
     * 构造 8 格内容：先用「非最终、非空奖」奖品（即 grand $200）按 weight 加权随机铺满所有格，再放入
     * **恰好一格最终奖品**（中奖落点）与 **恰好一格 No price**（未中奖落点），两格位置互不相同。
     * 这样未中奖能落到唯一的 No price 格、中奖落到唯一的最终奖品格，且 No price 只出现一次。
     */
    private fun buildBoard(): List<LotteryPrize> {
        val cells = config.cells.coerceAtLeast(1)
        val finalPrize = config.finalPrize
        val noPrize = config.prizes.firstOrNull { it.type == LotteryPrizeType.NONE }
        // 铺底奖品：排除最终奖品与空奖（即 grand 等现金诱饵）；为空时回退到任意非最终奖品 / 最终奖品兜底。
        val fillers = config.prizes.filter { !it.final && it.type != LotteryPrizeType.NONE }
        val pool = fillers.flatMap { p -> List(p.weight.coerceAtLeast(1)) { p } }
        val fallback = finalPrize ?: config.prizes.firstOrNull() ?: error("Lottery config has no prizes")

        val result = MutableList(cells) {
            if (pool.isNotEmpty()) pool[random.nextInt(pool.size)] else fallback
        }
        // 互不相同的两个位置放最终奖品与 No price（格子 >= 2 时必不冲突；仅 1 格时退化为只放最终奖品）。
        val positions = (0 until cells).shuffled(random)
        finalPrize?.let { result[positions[0]] = it }
        if (noPrize != null && cells >= 2) {
            result[positions[1]] = noPrize
        }
        return result
    }

    private companion object {
        /** 落定前跑满的整圈数（圈数越多悬念越久）。 */
        const val SPIN_LOOPS = 4

        /** 跑灯起步 / 缓停的单步延时（毫秒）。 */
        const val FAST_STEP_MS = 45L
        const val SLOW_STEP_MS = 320L

        /** 落定到结果格后、弹结果框前的停顿（毫秒）。 */
        const val RESULT_HOLD_MS = 650L
    }
}

/** 创建并记住一个 [LotteryController]（Tasks 页生命周期内共享一份，随机分布固定一次）。 */
@Composable
fun rememberLotteryController(): LotteryController {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val appLanguage = LocalAppLanguage.current
    return remember(context, appLanguage) {
        LotteryController(
            scope = scope,
            config = LotteryConfigLoader.load(context, appLanguage),
            store = LotteryStore.get(context),
            adRevenueStore = AdRevenueStore.get(context),
            loadNextWatchThreshold = { LotteryOnlineConfig.currentNextWatchThreshold() },
        )
    }
}

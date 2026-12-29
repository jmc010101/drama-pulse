package com.kineticafeel.shortdrama.ui.screens.tasks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.CheckInType
import com.kineticafeel.shortdrama.config.CoinEconomyConfigManager
import com.kineticafeel.shortdrama.config.RewardConfigLoader
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.data.economy.CashPoolRepository
import com.kineticafeel.shortdrama.data.economy.CashPoolTask
import com.kineticafeel.shortdrama.data.economy.CheckInEntity
import com.kineticafeel.shortdrama.data.economy.EconomyDao
import com.kineticafeel.shortdrama.data.economy.EconomyDatabase
import com.kineticafeel.shortdrama.data.economy.RewardReceipt
import com.kineticafeel.shortdrama.data.economy.RewardWallet
import com.kineticafeel.shortdrama.data.economy.coinEntry
import com.kineticafeel.shortdrama.data.economy.currentCycleStreak
import com.kineticafeel.shortdrama.data.economy.rewardBusinessDay
import net.corekit.core.log.CoreLogger

enum class CheckInStatus { SIGNED, NORMAL }

data class CheckInDayUiState(
    val day: Int,
    val type: CheckInType,
    val amount: Long,
    val status: CheckInStatus,
)

internal data class CheckInOutcome(val day: Int, val streak: Int, val draw: Boolean, val receipt: RewardReceipt)
private fun nextCheckInDay(previousDay: Long, today: Long, streak: Int, days: Int): Int = when {
    days == 0 || previousDay >= today -> 0
    previousDay == today - 1 && streak in 1 until days -> streak + 1
    else -> 1
}

@Stable
internal class CheckInController(
    private val amounts: List<Long>,
    private val drawDays: Set<Int>,
    private val dao: EconomyDao,
    private val wallet: RewardWallet,
    private val market: AppMarket,
    private val recordCashPoolCheckIn: suspend (Long, String) -> Unit,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private var checkIn by mutableStateOf(CheckInEntity())
    private var today by mutableLongStateOf(rewardBusinessDay(nowMillis()))

    fun refreshToday() { today = rewardBusinessDay(nowMillis()) }

    val signedToday: Boolean get() = checkIn.lastCheckInEpochDay == today
    val streak: Int get() = checkIn.currentCycleStreak(today, amounts.size)
    val nextClaimableDay: Int get() =
        nextCheckInDay(checkIn.lastCheckInEpochDay, today, checkIn.streakCount, amounts.size)
    val nextIsDrawDay: Boolean get() = nextClaimableDay in drawDays
    val days: List<CheckInDayUiState>
        get() {
            val signedThrough = streak
            return amounts.mapIndexed { index, coins ->
                val day = index + 1
                CheckInDayUiState(
                    day, if (day in drawDays) CheckInType.UNLOCK else CheckInType.CASH, coins,
                    if (day <= signedThrough) CheckInStatus.SIGNED else CheckInStatus.NORMAL,
                )
            }
        }

    suspend fun observe() { dao.observeCheckIn().collect { checkIn = it ?: CheckInEntity() } }

    /** 签到序号、提现循环、金币和现金池进度同一事务推进。 */
    suspend fun autoCheckInToday(expectedDay: Long): CheckInOutcome? = wallet.atomic {
        val now = nowMillis()
        val date = rewardBusinessDay(now)
        today = date
        val id = "check_in:$expectedDay"
        if (date != expectedDay || amounts.isEmpty()) {
            CoreLogger.d("Rewards: check-in blocked id=$id currentDay=$date configuredDays=${amounts.size}")
            return@atomic null
        }
        val previous = dao.getCheckIn() ?: CheckInEntity()
        val day = nextCheckInDay(previous.lastCheckInEpochDay, date, previous.streakCount, amounts.size)
        if (day == 0) {
            CoreLogger.d("Rewards: check-in blocked id=$id reason=already_signed lastDay=${previous.lastCheckInEpochDay}")
            return@atomic null
        }
        val progress = CheckInEntity(
            streakCount = day, lastCheckInEpochDay = date, maxStreakCount = maxOf(previous.maxStreakCount, day),
        )
        val coins = amounts[day - 1]
        CoreLogger.d("Rewards: check-in prepared id=$id day=$day coins=$coins legacyDraw=${day in drawDays} market=${market.key}")
        val receipt = wallet.credit(coinEntry(id, coins, "check_in", now, market, date)) ?: return@atomic null
        dao.upsertCheckInAndCompleteWithdrawWatchCycles(progress)
        recordCashPoolCheckIn(now, id)
        CheckInOutcome(day, day, day in drawDays, receipt)
    }
}

@Composable
internal fun rememberCheckInController(): CheckInController {
    val context = LocalContext.current.applicationContext
    val market = LocalCurrencyController.current.market
    val config by CoinEconomyConfigManager.config.collectAsState()
    val legacy = remember(context) { RewardConfigLoader.checkInDays(context) }
    // 签到奖励读取统一生效配置。D2/D7 的抽奖类型来自旧签到资源，金额及权益由提现配置决定。
    val amounts = config?.rewards?.checkIn.orEmpty()
    val controller = remember(amounts, market, context) {
        val pool = CashPoolRepository.get(context)
        CheckInController(
            amounts = amounts,
            drawDays = legacy.filter { it.resolvedType(market.supportsSpecialWithdraw) == CheckInType.UNLOCK }.map { it.day }.toSet(),
            dao = EconomyDatabase.get(context).economyDao(),
            wallet = RewardWallet.get(context),
            market = market,
            recordCashPoolCheckIn = { time, id -> pool.recordAction(market, CashPoolTask.CHECK_IN, time, id) },
        )
    }
    LaunchedEffect(controller) { controller.observe() }
    return controller
}

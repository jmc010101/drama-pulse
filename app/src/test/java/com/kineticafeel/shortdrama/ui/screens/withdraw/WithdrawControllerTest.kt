package com.kineticafeel.shortdrama.ui.screens.withdraw

import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.data.CurrencyFormatter
import androidx.compose.runtime.snapshots.Snapshot
import com.kineticafeel.shortdrama.analytics.WithdrawTierViewEvent
import com.kineticafeel.shortdrama.config.RegionPrices
import com.kineticafeel.shortdrama.config.WithdrawDailyApiLimit
import com.kineticafeel.shortdrama.config.WithdrawPayout
import com.kineticafeel.shortdrama.config.WithdrawPostWatchGate
import com.kineticafeel.shortdrama.config.WithdrawLottery
import com.kineticafeel.shortdrama.config.WithdrawThreshold
import com.kineticafeel.shortdrama.config.WithdrawTier
import com.kineticafeel.shortdrama.config.WithdrawWatchActivationPolicy
import com.kineticafeel.shortdrama.config.WithdrawWatchActivationStep
import com.kineticafeel.shortdrama.config.WithdrawWatchStep
import com.kineticafeel.shortdrama.data.economy.AdRevenueStore
import com.kineticafeel.shortdrama.data.economy.BalanceStore
import com.kineticafeel.shortdrama.data.economy.CheckInEntity
import com.kineticafeel.shortdrama.data.economy.FakeEconomyDao
import com.kineticafeel.shortdrama.data.economy.LotteryStore
import com.kineticafeel.shortdrama.data.economy.TaskCounterEntity
import com.kineticafeel.shortdrama.data.economy.TaskProgressRepository
import com.kineticafeel.shortdrama.data.economy.WithdrawalRepository
import com.kineticafeel.shortdrama.data.economy.WithdrawalStatus
import com.kineticafeel.shortdrama.i18n.AppLanguage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import java.io.File
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [WithdrawController] 提现流程逻辑：
 *  - 可点门 [WithdrawController.canWithdraw]（选档 + 绑定收款）；
 *  - 门槛 / 余额校验 [WithdrawController.tryStartWithdraw]；
 *  - 确认执行 [WithdrawController.confirm] 的特殊档 / 普通档分流、广告收益与余额扣减、落记录。
 */
class WithdrawControllerTest {

    private val eps = 1e-9
    private val brCurrency = CurrencyFormatter(AppMarket.BRAZIL)
    private val payoutErrorCatalog by lazy {
        val asset = listOf(
            File("src/main/assets/payout/payout_error_messages.json"),
            File("app/src/main/assets/payout/payout_error_messages.json"),
        ).firstOrNull(File::isFile) ?: error("payout_error_messages.json not found")
        PayoutErrorCatalog.parse(asset.readText())
    }
    private fun payoutMessage(resultCode: Int? = null, httpCode: Int? = null): String =
        payoutErrorCatalog.message(
            language = AppLanguage.PORTUGUESE_BR,
            resultCode = resultCode,
            httpCode = httpCode,
        )
    private val now = 1_700_000_000_000L // 固定时间，便于提现记录时间戳断言

    private val SPECIAL = 0   // amount 0.1, 门槛 watch=5, special
    private val NORMAL = 1    // amount 100, 无门槛
    private val CHECKIN = 2   // amount 200, 门槛 unlockCheckIn=2（历史最高连续签到 2 天解锁；始终展示）
    private val REVEAL = 3    // amount 400, 门槛 revealCheckIn=7（历史最高连续签到 7 天前完全隐藏）

    @Test
    fun continueWatchingIsAvailableForSpecialWatchTiersUntilWaivedOrExhausted() {
        val special = tiers()[SPECIAL]
        assertTrue(canContinueWatching(special, watchWaived = false, exhausted = false))
        assertFalse(canContinueWatching(special, watchWaived = true, exhausted = false))
        assertFalse(canContinueWatching(special, watchWaived = false, exhausted = true))
        assertFalse(canContinueWatching(special.copy(threshold = WithdrawThreshold(watch = 0)),
            watchWaived = false, exhausted = false))
        assertFalse(canContinueWatching(tiers()[NORMAL].copy(threshold = WithdrawThreshold(watch = 5)),
            watchWaived = false, exhausted = false))
    }

    private fun tiers() = listOf(
        WithdrawTier(
            id = "tier_01",
            amount = 0.1,
            threshold = WithdrawThreshold(watch = 5),
            limit = 0,
            payout = WithdrawPayout(serviceTierIndex = 0),
        ),
        WithdrawTier(id = "tier_03", amount = 100.0, threshold = WithdrawThreshold(watch = 0), limit = 0),
        WithdrawTier(id = "tier_04", amount = 200.0, threshold = WithdrawThreshold(watch = 0, unlockCheckIn = 2), limit = 0),
        WithdrawTier(id = "tier_05", amount = 400.0, threshold = WithdrawThreshold(watch = 0, revealCheckIn = 7), limit = 0),
    )

    private fun lotteryTier() = WithdrawTier(
        id = "tier_02",
        amount = 0.3,
        threshold = WithdrawThreshold(
            watch = 18,
            watchByPayoutNumber = listOf(WithdrawWatchStep(payoutNumber = 2, watch = 20)),
        ),
        limit = 0,
        payout = WithdrawPayout(serviceTierIndex = 1),
        lottery = WithdrawLottery(gated = true),
    )

    private fun dailyLimitedTier(id: String, amount: Double, maxCount: Int = 5) = WithdrawTier(
        id = id,
        amount = amount,
        threshold = WithdrawThreshold(watch = 0),
        limit = 0,
        payout = WithdrawPayout(
            serviceTierIndex = if (id == "tier_01") 0 else 1,
            dailyApiLimitsByAge = listOf(WithdrawDailyApiLimit(day = 1, maxCount = maxCount)),
        ),
    )

    private class Fixture {
        val dao = FakeEconomyDao()
        val balanceStore = BalanceStore(dao)
        val adRevenueStore = AdRevenueStore(dao)
        val paymentStore = PaymentAccountStore(FakeSharedPreferences())
        val payoutGateway = FakePayoutGateway()
        val lotteryStore = LotteryStore(FakeSharedPreferences())
        val withdrawalRepo = WithdrawalRepository(dao, lotteryStore, kotlinx.coroutines.Dispatchers.Unconfined)
    }

    private class FakePayoutGateway : WithdrawPayoutGateway {
        var submitCount = 0
            private set
        var lastTierIndex: Int? = null
            private set
        var submitFailure: Throwable? = null

        override suspend fun submit(
            tierIndex: Int,
            account: PaymentAccount,
        ): WithdrawPayoutRecord {
            submitCount += 1
            lastTierIndex = tierIndex
            submitFailure?.let { throw it }
            val recordNo = if (submitCount == 1) "test_record" else "test_record_$submitCount"
            return WithdrawPayoutRecord(id = submitCount.toString(), recordNo = recordNo, error = 0)
        }

        override suspend fun check(recordNo: String): WithdrawPayoutCheck =
            WithdrawPayoutCheck(status = 2, error = 0)

        override suspend fun records(offset: Int): List<WithdrawPayoutRemoteRecord> = emptyList()
    }

    private fun fixture() = Fixture()

    @Test
    fun tierViewWaitsForReadyDataAndReportsOnlySixActuallyDisplayedAmountsOnce() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        f.adRevenueStore.add(0.056789)
        preloadRealPayouts(f, tiers().first(), 2)
        val hidden = WithdrawTier(id = "hidden", amount = 0.01, threshold = WithdrawThreshold(watch = 0, revealCheckIn = 7), limit = 0)
        val regular = (1..8).map { WithdrawTier(id = "visible_$it", amount = it.toDouble(), threshold = WithdrawThreshold(0), limit = 0) }
        val controller = controllerOf(f, initialTiers = listOf(hidden) + regular)
        val events = mutableListOf<WithdrawTierViewEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { controller.reportTierViewOnce(events::add) }
        assertTrue(events.isEmpty())
        boot(controller)
        Snapshot.sendApplyNotifications()
        advanceUntilIdle()
        assertTrue(events.isEmpty()) // 页面余额尚未就绪。
        controller.onBalanceChanged(12.34)
        Snapshot.sendApplyNotifications()
        advanceUntilIdle()
        assertEquals(1, events.size)
        val event = events.single()
        assertEquals((1..6).map { brCurrency.formatCompact(it.toDouble()) }, event.visibleAmount)
        assertEquals(12.34 * brCurrency.usdRate, event.balance, eps)
        assertEquals(0.056789, event.adRevenueBalance, eps)
        assertEquals(2, event.todayUsedCount)
        controller.onBalanceChanged(50.0)
        f.adRevenueStore.add(1.0)
        preloadRealPayouts(f, tiers().first(), 1)
        controller.reportTierViewOnce(events::add)
        assertEquals(1, events.size)
        assertEquals(12.34 * brCurrency.usdRate, events.single().balance, eps)
    }

    @Test
    fun tierViewUsesFinalConfigButKeepsEntryBalanceAndReportsAgainOnReentry() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val latest = CompletableDeferred<List<WithdrawTier>>()
        val controller = controllerOf(f, latestTiersLoader = { latest.await() })
        controller.onBalanceChanged(1.0)
        boot(controller)
        val events = mutableListOf<WithdrawTierViewEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { controller.reportTierViewOnce(events::add) }
        assertTrue(events.isEmpty())
        controller.onBalanceChanged(2.0)
        latest.complete(listOf(extraTier()))
        Snapshot.sendApplyNotifications()
        advanceUntilIdle()
        assertEquals(listOf(brCurrency.formatCompact(0.02)), events.single().visibleAmount)
        assertEquals(1.0 * brCurrency.usdRate, events.single().balance, eps)
        val reopened = controllerOf(f, initialTiers = listOf(extraTier()))
        reopened.onBalanceChanged(2.0)
        boot(reopened)
        reopened.reportTierViewOnce(events::add)
        assertEquals(2, events.size)
        assertEquals(2.0 * brCurrency.usdRate, events.last().balance, eps)
    }

    @Test
    fun tierViewStillReportsFallbackWhenOnlineConfigFailsAndNoRevenueRowExists() = runTest(UnconfinedTestDispatcher()) {
        val controller = controllerOf(fixture(), latestTiersLoader = { error("offline") })
        controller.onBalanceChanged(0.0)
        boot(controller)
        val events = mutableListOf<WithdrawTierViewEvent>()
        controller.reportTierViewOnce(events::add)
        assertEquals(listOf(brCurrency.formatCompact(0.1), brCurrency.formatCompact(100.0), brCurrency.formatAbbreviated(200.0)), events.single().visibleAmount)
        assertEquals(0.0, events.single().adRevenueBalance, eps)
        assertEquals(0.0, events.single().balance, eps)
        assertEquals(0, events.single().todayUsedCount)
    }

    private fun extraTier(id: String = "br_extra_01", amount: Double = 0.02) = WithdrawTier(
        id = id, amount = amount, threshold = WithdrawThreshold(watch = 6), limit = 0,
        payout = WithdrawPayout(serviceTierIndex = 2, lifetimeApiLimit = 1),
    )

    @Test
    fun tierViewUsesBrazilFixedPricesAndLeavesAdRevenueInUsd() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        f.adRevenueStore.add(0.25)
        val tier = tiers().first().copy(prices = RegionPrices(us = 1.0, br = 0.5))
        val controller = controllerOf(f, initialTiers = listOf(tier))
        controller.onBalanceChanged(0.1)
        boot(controller)
        val events = mutableListOf<WithdrawTierViewEvent>()
        controller.reportTierViewOnce(events::add)
        assertEquals(listOf(brCurrency.formatFixed(0.5)), events.single().visibleAmount)
        assertEquals(0.1 * brCurrency.usdRate, events.single().balance, eps)
        assertEquals(0.25, events.single().adRevenueBalance, eps)
        assertEquals(0, f.payoutGateway.submitCount)
    }

    @Test
    fun oneTimeTierIsDisabledAfterSuccessfulFakeApiAndCannotFallBackToLocal() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val tier = extraTier()
        bindAccount(f)
        f.balanceStore.add(1.0)
        f.adRevenueStore.add(0.02)
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 100))
        val controller = controllerOf(f, initialTiers = listOf(tier))
        controller.onBalanceChanged(1.0)
        boot(controller)
        controller.select(0)
        assertEquals(WithdrawGate.Allowed, controller.tryStartWithdraw())
        assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())
        advanceUntilIdle()
        assertEquals(2, f.payoutGateway.lastTierIndex)
        assertEquals(100, f.dao.getWatchBaselineCount())
        assertTrue(controller.isTierExhausted(tier))
        assertFalse(controller.canWithdraw)
        assertEquals(WithdrawGate.BlockedLifetimeLimit, controller.tryStartWithdraw())
        assertTrue(controller.confirm() is WithdrawSubmitResult.Failed)
        assertEquals(1, f.payoutGateway.submitCount)
        assertEquals(1, f.withdrawalRepo.observeRecords().first().size)
        assertEquals(0.98, f.balanceStore.currentAmount(), eps)
    }

    @Test
    fun failedFakeApiPreservesOneTimeEligibilityAndWatchProgress() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val tier = extraTier()
        bindAccount(f)
        f.balanceStore.add(1.0)
        f.adRevenueStore.add(1.0)
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 6))
        f.payoutGateway.submitFailure = payoutServiceError(result = 121)
        val controller = controllerOf(f, initialTiers = listOf(tier))
        controller.onBalanceChanged(1.0)
        boot(controller)
        controller.select(0)
        assertTrue(controller.confirm() is WithdrawSubmitResult.Failed)
        advanceUntilIdle()
        assertFalse(controller.isTierExhausted(tier))
        assertNull(f.dao.getWatchBaselineCount())
        assertEquals(1.0, f.balanceStore.currentAmount(), eps)
        assertEquals(1.0, f.adRevenueStore.currentAmount(), eps)
        assertTrue(f.withdrawalRepo.observeRecords().first().isEmpty())
        f.payoutGateway.submitFailure = null
        assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())
    }

    @Test
    fun oneTimeLimitsArePerTierAndCheckedAgainAfterConfirmationOpens() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val low = extraTier()
        val high = extraTier("br_extra_02", 0.2)
        preloadRealPayouts(f, low, 1)
        bindAccount(f)
        f.balanceStore.add(1.0)
        f.adRevenueStore.add(1.0)
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 6))
        val controller = controllerOf(f, initialTiers = listOf(low, high))
        controller.onBalanceChanged(1.0)
        boot(controller)
        assertTrue(controller.isTierExhausted(low))
        assertFalse(controller.isTierExhausted(high))
        controller.select(0)
        assertNull(controller.selectedTier)
        controller.select(1)
        assertEquals(WithdrawGate.Allowed, controller.tryStartWithdraw())
        preloadRealPayouts(f, high, 1)
        assertTrue(controller.confirm() is WithdrawSubmitResult.Failed)
        assertEquals(0, f.payoutGateway.submitCount)
        assertEquals(1.0, f.balanceStore.currentAmount(), eps)
        assertNull(f.dao.getWatchBaselineCount())
    }

    @Test
    fun localOnlyWithdrawalDoesNotConsumeTheOneTimeApiAllowance() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val tier = extraTier()
        bindAccount(f)
        f.balanceStore.add(1.0)
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 6))
        val controller = controllerOf(f, initialTiers = listOf(tier))
        controller.onBalanceChanged(1.0)
        boot(controller)
        controller.select(0)
        assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())
        advanceUntilIdle()
        assertEquals(0, f.payoutGateway.submitCount)
        assertFalse(controller.isTierExhausted(tier))
        assertEquals(6, f.dao.getWatchBaselineCount())
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 12))
        f.adRevenueStore.add(1.0)
        assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())
        assertEquals(1, f.payoutGateway.submitCount)
    }

    private fun payoutServiceError(
        result: Int? = null,
        httpCode: Int? = 200,
    ) = PayoutServiceException(
        httpCode = httpCode,
        result = result,
        serverMessage = "test error",
        message = "test payout error",
    )

    private fun controllerOf(
        f: Fixture,
        initialTiers: List<WithdrawTier> = tiers(),
        appLanguage: AppLanguage = AppLanguage.PORTUGUESE_BR,
        userAgeDay: Int = 1,
        watchActivationDay: Int? = null,
        currentTimeMillis: () -> Long = { now },
        activationDayAt: (String, Long) -> Int? = { _, _ -> watchActivationDay },
        latestTiersLoader: (suspend () -> List<WithdrawTier>)? = null,
    ) = WithdrawController(
        initialTiers = initialTiers,
        paymentStore = f.paymentStore,
        adRevenueStore = f.adRevenueStore,
        withdrawalRepository = f.withdrawalRepo,
        balanceStore = f.balanceStore,
        dao = f.dao,
        payoutController = f.payoutGateway,
        lotteryStore = f.lotteryStore,
        appLanguage = appLanguage,
        payoutErrorCatalog = payoutErrorCatalog,
        nowMillis = currentTimeMillis,
        userAgeDayAt = { userAgeDay },
        watchActivationDayAt = activationDayAt,
        loadLatestTiers = latestTiersLoader,
    )

    private suspend fun preloadRealPayouts(
        f: Fixture,
        tier: WithdrawTier,
        count: Int,
        createdAtMillis: Long = now,
    ) {
        repeat(count) { index ->
            f.withdrawalRepo.record(
                amount = tier.amount,
                tierId = tier.id,
                method = WithdrawController.PIX_METHOD,
                account = "existing-account",
                serverRecordNo = "existing_${tier.id}_$index",
                nowMillis = createdAtMillis,
            )
        }
    }

    private fun bindAccount(f: Fixture) {
        f.paymentStore.bind(
            PaymentAccount(
                cpf = "000.000.000-00",
                keyType = PixKeyType.CPF,
                keyValue = "maria@email.com",
                fullName = "Maria",
            )
        )
    }

    private fun bindEmailAccount(f: Fixture) {
        f.paymentStore.bind(
            PaymentAccount(
                cpf = "user@example.com",
                keyType = PixKeyType.EMAIL,
                keyValue = "user@example.com",
                fullName = "",
                method = WithdrawPaymentMethod.TREMENDOUS,
                emailVerified = true,
            )
        )
    }

    /** 启动 controller 的状态收集（account / adRevenue / 进度），并推进到稳定。 */
    private suspend fun TestScope.boot(controller: WithdrawController) {
        backgroundScope.launch { controller.observe() }
        advanceUntilIdle()
    }

    @Test
    fun otherLanguagesKeepSpecialTiersAndTier03Hidden() {
        listOf(AppLanguage.SIMPLIFIED_CHINESE, AppLanguage.TRADITIONAL_CHINESE,
            AppLanguage.JAPANESE, AppLanguage.KOREAN).forEach { language ->
            val controller = controllerOf(fixture(), appLanguage = language)
            assertEquals(language.tag, listOf("tier_04"), controller.visibleTiers.map { it.id })
        }
    }

    @Test
    fun indonesiaRequiresWalletAndSubmitsFundedSpecialTier() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val tier = dailyLimitedTier(id = "tier_01", amount = 0.1).copy(
            prices = RegionPrices(0.1, 0.5, mapOf("id" to 1000.0)),
        )
        val controller = controllerOf(f, initialTiers = listOf(tier), appLanguage = AppLanguage.INDONESIAN)
        f.balanceStore.add(1.0)
        f.adRevenueStore.add(1.0)
        controller.onBalanceChanged(1.0)
        bindAccount(f)
        boot(controller)
        controller.select(0)
        assertFalse(controller.canWithdraw)

        f.paymentStore.bind(PaymentAccount(
            cpf = "081313131313", keyType = PixKeyType.PHONE, keyValue = "081313131313",
            fullName = "", method = WithdrawPaymentMethod.INDONESIA_WALLET,
            targetOrg = IndonesiaTargetOrg.OVO,
        ))
        advanceUntilIdle()
        assertTrue(controller.canWithdraw)
        assertEquals(WithdrawGate.NeedsAccountDetails, controller.tryStartWithdraw())
        assertEquals(WithdrawPhase.CompleteAccount, controller.phase)
        assertEquals(IndonesiaTargetOrg.OVO, controller.currentPaymentAccount?.targetOrg)
        assertEquals(0, f.payoutGateway.submitCount)
        assertEquals(1.0, f.balanceStore.currentAmount(), eps)
        assertFalse(f.paymentStore.account.value!!.hasRequiredPayoutDetails)
        f.paymentStore.bind(f.paymentStore.account.value!!.copy(fullName = " Siti Nurhaliza "))
        controller.cancelConfirm()
        controller.tryStartWithdraw()
        assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())
        advanceUntilIdle()
        assertEquals(1, f.payoutGateway.submitCount)
        assertEquals(0, f.payoutGateway.lastTierIndex)
        assertEquals("OVO", f.withdrawalRepo.observeRecords().first().single().method)
        val saved = f.withdrawalRepo.observeRecords().first().single()
        assertEquals("IDR", saved.originalCurrencyCode)
        val snapshot = f.dao.getWithdrawal(saved.id)!!
        assertTrue(snapshot.nameMismatchRefundEligible)
        assertEquals(10 * 10_000L, snapshot.debitedBalanceMicros)
        assertEquals(100_000L, snapshot.debitedAdRevenueMicros)
        assertEquals(1000.0, saved.originalAmount!!, eps)
        assertEquals(0.1, saved.amount, eps)
        assertEquals(0.9, f.adRevenueStore.currentAmount(), eps)
    }

    @Test
    fun indonesiaWalletPersistencePreservesLeadingZeroAndSelectedWallet() {
        val prefs = FakeSharedPreferences()
        PaymentAccountStore(prefs).bind(PaymentAccount(
            cpf = "", keyType = PixKeyType.PHONE, keyValue = " 08 1313 131313 ",
            fullName = " Test User ", method = WithdrawPaymentMethod.INDONESIA_WALLET,
            targetOrg = IndonesiaTargetOrg.SHOPEEPAY,
        ))
        val restored = PaymentAccountStore(prefs).account.value!!
        assertEquals("081313131313", restored.keyValue)
        assertEquals("Test User", restored.fullName)
        assertEquals(IndonesiaTargetOrg.SHOPEEPAY, restored.targetOrg)
        assertEquals(WithdrawPaymentMethod.INDONESIA_WALLET, restored.method)
    }

    @Test
    fun legacyBrazilAccountCompletesNameBeforeConfirmationWithoutSubmitting() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val old = PaymentAccount("11032341882", PixKeyType.CPF, "11032341882", "")
        f.paymentStore.bind(old)
        f.balanceStore.add(250.0)
        val controller = controllerOf(f)
        boot(controller)
        controller.onBalanceChanged(250.0)
        controller.select(NORMAL)

        assertTrue(controller.canWithdraw)
        assertEquals(WithdrawGate.NeedsAccountDetails, controller.tryStartWithdraw())
        assertEquals(WithdrawPhase.CompleteAccount, controller.phase)
        assertEquals(old.cpf, controller.currentPaymentAccount?.cpf)
        assertEquals(0, f.payoutGateway.submitCount)
        assertEquals(250.0, f.balanceStore.currentAmount(), eps)

        controller.cancelConfirm()
        assertEquals(WithdrawPhase.Idle, controller.phase)
        assertEquals(old, f.paymentStore.account.value)
        f.paymentStore.bind(old.copy(fullName = "João Silva"))
        assertEquals(WithdrawGate.Allowed, controller.tryStartWithdraw())
        assertEquals(WithdrawPhase.Confirm, controller.phase)
        assertEquals(0, f.payoutGateway.submitCount)
        assertTrue(f.withdrawalRepo.observeRecords().first().isEmpty())
    }

    @Test
    fun directConfirmationCannotSubmitLegacyBrazilAccountWithoutName() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        f.paymentStore.bind(PaymentAccount("11032341882", PixKeyType.CPF, "11032341882", ""))
        f.balanceStore.add(250.0)
        val controller = controllerOf(f)
        boot(controller)
        controller.onBalanceChanged(250.0)
        controller.select(NORMAL)
        assertTrue(controller.confirm() is WithdrawSubmitResult.Failed)
        assertEquals(0, f.payoutGateway.submitCount)
        assertEquals(250.0, f.balanceStore.currentAmount(), eps)
    }

    @Test
    fun canWithdraw_requiresTierAndBoundAccount() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        boot(controller)
        assertFalse(controller.canWithdraw) // 未绑定收款方式 + 未选档

        bindAccount(f)
        advanceUntilIdle()
        assertFalse(controller.canWithdraw) // 已绑定但仍未手动选档

        controller.select(NORMAL)
        assertTrue(controller.canWithdraw)
    }

    @Test
    fun canWithdraw_unitedStatesRequiresVerifiedEmailAccount() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f, appLanguage = AppLanguage.ENGLISH)
        bindAccount(f) // 旧 PIX 账号不应让美国 Tremendous 提现可用。
        boot(controller)
        controller.select(0) // 美国特殊档已显示。

        assertFalse(controller.canWithdraw)

        bindEmailAccount(f)
        advanceUntilIdle()
        assertTrue(controller.canWithdraw)
    }

    @Test
    fun noDefaultSelection_userMustSelectManually() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        f.balanceStore.add(100.0)        // 余额恰等于某一档：旧逻辑会自动预选，新逻辑不应预选
        controller.onBalanceChanged(100.0)
        boot(controller)

        assertEquals(WithdrawController.NO_SELECTION, controller.selectedIndex)
        assertNull(controller.selectedTier)

        controller.select(NORMAL)
        assertEquals(100.0, controller.selectedTier!!.amount, eps)
    }

    @Test
    fun selectingSameTierAgainClearsSelection() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        bindAccount(f)
        boot(controller)

        controller.select(NORMAL)
        assertEquals(100.0, controller.selectedTier!!.amount, eps)
        assertTrue(controller.canWithdraw)

        controller.select(NORMAL)
        assertEquals(WithdrawController.NO_SELECTION, controller.selectedIndex)
        assertNull(controller.selectedTier)
        assertFalse(controller.canWithdraw)
    }

    @Test
    fun blockedByCheckInThreshold() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        bindAccount(f)
        f.balanceStore.add(500.0)        // 余额充足，确保拦截来自签到门槛而非余额
        controller.onBalanceChanged(500.0)
        // check_in 表为空（从未签到）→ 历史最高连续天数 0 < 2，档位锁定。
        boot(controller)
        controller.select(CHECKIN)

        assertTrue(controller.isTierLocked(controller.tiers[CHECKIN]))
        val gate = controller.tryStartWithdraw()
        assertTrue(gate is WithdrawGate.BlockedThreshold)
        assertEquals(R.string.withdraw_threshold_checkin, (gate as WithdrawGate.BlockedThreshold).messageRes)
        assertEquals(2, gate.arg)
        assertTrue(controller.phase is WithdrawPhase.Idle)
    }

    @Test
    fun completedCheckInCycleResetsCurrentProgressWithoutLockingWithdrawTier() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
        f.dao.upsertCheckIn(CheckInEntity(streakCount = 7, lastCheckInEpochDay = today - 1, maxStreakCount = 7))
        f.lotteryStore.markDrawn(null)
        boot(controller)

        assertEquals(0, controller.currentCheckInStreak)
        assertTrue(controller.showLiveEventBanner)
        assertEquals(7, controller.maxCheckInStreak)
        assertFalse(controller.isTierLocked(controller.tiers[CHECKIN]))
    }

    @Test
    fun checkInThreshold_unlocksWhenMaxStreakReached() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        bindAccount(f)
        f.balanceStore.add(500.0)
        controller.onBalanceChanged(500.0)
        // 历史最高连续签到达 2 天 → maxStreakCount 2 ≥ 2，档位解锁。
        f.dao.upsertCheckIn(CheckInEntity(streakCount = 2, lastCheckInEpochDay = 100L, maxStreakCount = 2))
        boot(controller)
        controller.select(CHECKIN)

        assertFalse(controller.isTierLocked(controller.tiers[CHECKIN]))
        assertEquals(WithdrawGate.Allowed, controller.tryStartWithdraw())
        assertTrue(controller.phase is WithdrawPhase.Confirm)
    }

    @Test
    fun checkInThreshold_staysUnlockedAfterStreakBreaks() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        bindAccount(f)
        f.balanceStore.add(500.0)
        controller.onBalanceChanged(500.0)
        // 当前连续天数已断签回 1，但历史最高曾达 2 → maxStreakCount 保留 2，档位仍解锁（永久）。
        f.dao.upsertCheckIn(CheckInEntity(streakCount = 1, lastCheckInEpochDay = 100L, maxStreakCount = 2))
        boot(controller)
        controller.select(CHECKIN)

        assertFalse(controller.isTierLocked(controller.tiers[CHECKIN]))
        assertEquals(WithdrawGate.Allowed, controller.tryStartWithdraw())
    }

    @Test
    fun visibleTiers_showsUnitedStatesSpecialTiersAndTier03() {
        val customTiers = listOf(
            WithdrawTier(
                id = "tier_01",
                amount = 0.1,
                threshold = WithdrawThreshold(watch = 5),
                limit = 0,
                payout = WithdrawPayout(serviceTierIndex = 0),
            ),
            WithdrawTier(
                id = "tier_02",
                amount = 0.3,
                threshold = WithdrawThreshold(watch = 15),
                limit = 0,
                payout = WithdrawPayout(serviceTierIndex = 1),
            ),
            WithdrawTier(
                id = "tier_03",
                amount = 100.0,
                threshold = WithdrawThreshold(watch = 0, unlockCheckIn = 2),
                limit = 0,
            ),
            WithdrawTier(
                id = "tier_04",
                amount = 200.0,
                threshold = WithdrawThreshold(watch = 0),
                limit = 0,
            ),
        )
        val controller = controllerOf(
            fixture(),
            initialTiers = customTiers,
            appLanguage = AppLanguage.ENGLISH,
        )

        assertEquals(listOf("tier_01", "tier_02", "tier_03", "tier_04"), controller.visibleTiers.map { it.id })
    }

    @Test
    fun checkInUnlockGate_appliesToUnitedStatesLikeOtherSpecialMarkets() = runTest(UnconfinedTestDispatcher()) {
        val customTiers = listOf(
            WithdrawTier(
                id = "tier_01",
                amount = 0.1,
                threshold = WithdrawThreshold(watch = 0, unlockCheckIn = 2),
                limit = 0,
                payout = WithdrawPayout(serviceTierIndex = 0),
            ),
            WithdrawTier(
                id = "tier_03",
                amount = 100.0,
                threshold = WithdrawThreshold(watch = 0, unlockCheckIn = 2),
                limit = 0,
            ),
            WithdrawTier(
                id = "tier_04",
                amount = 200.0,
                threshold = WithdrawThreshold(watch = 0, unlockCheckIn = 2),
                limit = 0,
            ),
        )
        val f = fixture()
        bindAccount(f)
        f.balanceStore.add(500.0)
        val controller = controllerOf(
            f,
            initialTiers = customTiers,
            appLanguage = AppLanguage.ENGLISH,
        )
        controller.onBalanceChanged(500.0)
        boot(controller)

        assertTrue(controller.isTierLocked(customTiers[0]))
        assertTrue(controller.shouldShowCheckInUnlockBadge(customTiers[0]))
        assertTrue(controller.visibleTiers.any { it.id == "tier_03" })
        assertTrue(controller.shouldShowCheckInUnlockBadge(customTiers[2]))  // other locked tiers keep badge

        controller.select(2) // tier_04 follows the special and unlock tiers.
        assertEquals("tier_04", controller.selectedTier!!.id)
        val gate = controller.tryStartWithdraw()
        assertTrue(gate is WithdrawGate.BlockedThreshold)
        assertEquals(R.string.withdraw_threshold_checkin, (gate as WithdrawGate.BlockedThreshold).messageRes)
        assertEquals(2, gate.arg)
        assertTrue(controller.phase is WithdrawPhase.Idle)
    }

    @Test
    fun checkInUnlockBadge_stillShowsForBrazil() {
        val customTiers = listOf(
            WithdrawTier(
                id = "tier_01",
                amount = 0.1,
                threshold = WithdrawThreshold(watch = 0, unlockCheckIn = 2),
                limit = 0,
                payout = WithdrawPayout(serviceTierIndex = 0),
            ),
            WithdrawTier(
                id = "tier_03",
                amount = 100.0,
                threshold = WithdrawThreshold(watch = 0, unlockCheckIn = 2),
                limit = 0,
            ),
        )
        val controller = controllerOf(
            fixture(),
            initialTiers = customTiers,
            appLanguage = AppLanguage.PORTUGUESE_BR,
        )

        assertTrue(controller.shouldShowCheckInUnlockBadge(customTiers[0]))
        assertTrue(controller.shouldShowCheckInUnlockBadge(customTiers[1]))
    }

    @Test
    fun revealThreshold_hidesTierUntilMaxStreakReached() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        // 历史最高 6 天 < 7：400 档（revealCheckIn=7）不出现在可见列表中。
        f.dao.upsertCheckIn(CheckInEntity(streakCount = 6, lastCheckInEpochDay = 100L, maxStreakCount = 6))
        boot(controller)

        assertEquals(3, controller.visibleTiers.size) // 0.1 / 100 / 200，不含 400
        assertTrue(controller.visibleTiers.none { it.amount == 400.0 })
    }

    @Test
    fun revealThreshold_showsTierOnceMaxStreakReached() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        // 历史最高 7 天 ≥ 7：400 档出现，且按金额升序插在 200 与（无）之间，可被选中提现。
        f.dao.upsertCheckIn(CheckInEntity(streakCount = 7, lastCheckInEpochDay = 100L, maxStreakCount = 7))
        bindAccount(f)
        f.balanceStore.add(500.0)
        controller.onBalanceChanged(500.0)
        boot(controller)

        assertEquals(4, controller.visibleTiers.size)
        assertEquals(400.0, controller.visibleTiers[REVEAL].amount, eps)

        controller.select(REVEAL)
        assertEquals(400.0, controller.selectedTier!!.amount, eps)
        assertFalse(controller.isTierLocked(controller.selectedTier!!)) // reveal 档无 unlock 锁
        assertEquals(WithdrawGate.Allowed, controller.tryStartWithdraw())
    }

    @Test
    fun selectionSurvivesRevealOfAnotherTier() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        // 400 隐藏时选中 200（按金额记忆）。
        f.dao.upsertCheckIn(CheckInEntity(streakCount = 6, lastCheckInEpochDay = 100L, maxStreakCount = 6))
        boot(controller)
        controller.select(CHECKIN)
        assertEquals(200.0, controller.selectedTier!!.amount, eps)

        // 满 7 天令 400 出现、可见列表变化：选中仍精确指向 200（按金额而非下标记忆，不丢失/不漂移）。
        f.dao.upsertCheckIn(CheckInEntity(streakCount = 7, lastCheckInEpochDay = 101L, maxStreakCount = 7))
        advanceUntilIdle()
        assertEquals(4, controller.visibleTiers.size)
        assertEquals(200.0, controller.selectedTier!!.amount, eps)
    }

    @Test
    fun blockedByWatchThreshold() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        bindAccount(f)
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 2)) // < 5
        controller.onBalanceChanged(1.0)
        boot(controller)
        controller.select(SPECIAL)

        val gate = controller.tryStartWithdraw()
        assertTrue(gate is WithdrawGate.BlockedThreshold)
        assertEquals(R.string.withdraw_threshold_watch, (gate as WithdrawGate.BlockedThreshold).messageRes)
        assertEquals(5, gate.arg)
        assertTrue(controller.phase is WithdrawPhase.Idle)
    }

    @Test
    fun blockedByInsufficientBalance() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        bindAccount(f)
        controller.onBalanceChanged(50.0) // < 100
        boot(controller)
        controller.select(NORMAL)

        val gate = controller.tryStartWithdraw()
        assertTrue(gate is WithdrawGate.BlockedBalance)
        assertEquals(50.0, (gate as WithdrawGate.BlockedBalance).shortfall, eps) // 100 - 50
        assertTrue(controller.phase is WithdrawPhase.Idle)
    }

    @Test
    fun allowedAdvancesToConfirm() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        bindAccount(f)
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 5)) // 达标
        controller.onBalanceChanged(1.0)
        boot(controller)
        controller.select(SPECIAL)

        assertEquals(WithdrawGate.Allowed, controller.tryStartWithdraw())
        assertTrue(controller.phase is WithdrawPhase.Confirm)
    }

    @Test
    fun confirm_specialCovered_deductsAdRevenueAndBalance_andRecords() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        bindAccount(f)
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 5))
        f.balanceStore.add(1.0)            // 余额 $1
        f.adRevenueStore.add(1.0)          // 广告收益 $1 > 档位 $0.1 → 走接口路径
        controller.onBalanceChanged(1.0)
        boot(controller)
        controller.select(SPECIAL)
        controller.tryStartWithdraw()

        assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())
        advanceUntilIdle()

        assertEquals(0.9, f.adRevenueStore.currentAmount(), eps) // 广告收益扣减 0.1
        assertEquals(0.9, f.balanceStore.currentAmount(), eps)   // 余额扣减 0.1
        assertEquals(1, f.payoutGateway.submitCount)
        assertEquals(0, f.payoutGateway.lastTierIndex)
        val records = f.withdrawalRepo.observeRecords().first()
        assertEquals(1, records.size)
        assertEquals(0.1, records[0].amount, eps)
        assertEquals("test_record", records[0].serverRecordNo)
        assertEquals(WithdrawalStatus.PENDING, records[0].status)
        val snapshot = f.dao.getWithdrawal(records[0].id)!!
        assertTrue(snapshot.nameMismatchRefundEligible)
        assertEquals(5, snapshot.consumedWatchEpisodes)
        assertEquals(10 * 10_000L, snapshot.debitedBalanceMicros)
        assertEquals(100_000L, snapshot.debitedAdRevenueMicros)
        val success = controller.phase as WithdrawPhase.ApiSucceeded
        assertEquals(0.1 * success.market.fallbackUsdRate, success.originalAmount, eps)
        assertNull(success.nextWithdrawal)
        controller.dismissSubmitted()
        assertEquals(WithdrawPhase.Idle, controller.phase)
    }

    @Test
    fun apiSuccess_nextHigherSpecialTier_usesResetProgressAndItsPayoutThreshold() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val higher = lotteryTier().copy(prices = RegionPrices(us = 0.3, br = 1.5))
        val controller = controllerOf(f, initialTiers = tiers() + higher)
        bindAccount(f)
        f.lotteryStore.markDrawn(grantedWatchThreshold = null)
        preloadRealPayouts(f, higher, count = 1)
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 8))
        f.balanceStore.add(1.0)
        f.adRevenueStore.add(1.0)
        controller.onBalanceChanged(1.0)
        boot(controller)
        controller.select(SPECIAL)
        assertEquals(WithdrawGate.Allowed, controller.tryStartWithdraw())

        assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())

        val next = (controller.phase as WithdrawPhase.ApiSucceeded).nextWithdrawal!!
        assertEquals(higher.id, next.tier.id)
        assertEquals(higher.prices, next.tier.prices)
        assertEquals(20, next.remainingEpisodes) // 高档第 2 次门槛，低档提现后进度归零。
    }

    @Test
    fun apiSuccess_hidesNextWithdrawalWhenHigherTierIsHiddenOrLocked() = runTest(UnconfinedTestDispatcher()) {
        val higher = lotteryTier()
        val unavailable = listOf(
            higher, // 尚未抽奖。
            higher.copy(lottery = WithdrawLottery(), threshold = WithdrawThreshold(watch = 18, unlockCheckIn = 2)),
            higher.copy(lottery = WithdrawLottery(), threshold = WithdrawThreshold(watch = 18, revealCheckIn = 7)),
        )
        for (nextTier in unavailable) {
            val f = fixture()
            val controller = controllerOf(f, initialTiers = tiers() + nextTier)
            bindAccount(f)
            f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 5))
            f.balanceStore.add(1.0)
            f.adRevenueStore.add(1.0)
            controller.onBalanceChanged(1.0)
            boot(controller)
            controller.select(SPECIAL)
            assertEquals(WithdrawGate.Allowed, controller.tryStartWithdraw())
            assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())
            assertNull((controller.phase as WithdrawPhase.ApiSucceeded).nextWithdrawal)
        }
    }

    @Test
    fun apiSuccess_hidesNextWithdrawalWhenHigherTierIsExhausted() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val higher = lotteryTier().copy(
            lottery = WithdrawLottery(),
            payout = WithdrawPayout(serviceTierIndex = 1, lifetimeApiLimit = 1),
        )
        val controller = controllerOf(f, initialTiers = tiers() + higher)
        bindAccount(f)
        preloadRealPayouts(f, higher, count = 1)
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 5))
        f.balanceStore.add(1.0)
        f.adRevenueStore.add(1.0)
        controller.onBalanceChanged(1.0)
        boot(controller)
        controller.select(SPECIAL)
        assertEquals(WithdrawGate.Allowed, controller.tryStartWithdraw())

        assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())
        assertNull((controller.phase as WithdrawPhase.ApiSucceeded).nextWithdrawal)
    }

    @Test
    fun nameMismatchRefundRestoresWatchGateAndDailyApiQuotaForRetry() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val tier = dailyLimitedTier("tier_01", 0.1, maxCount = 1).copy(
            threshold = WithdrawThreshold(watch = 5,
                watchByPayoutNumber = listOf(WithdrawWatchStep(payoutNumber = 2, watch = 10))),
        )
        bindAccount(f)
        f.balanceStore.add(1.0)
        f.adRevenueStore.add(1.0)
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 5))
        val controller = controllerOf(f, initialTiers = listOf(tier))
        controller.onBalanceChanged(1.0)
        boot(controller)
        controller.select(0)
        assertEquals(WithdrawGate.Allowed, controller.tryStartWithdraw())
        assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())
        advanceUntilIdle()
        assertEquals(10, controller.selectedTier!!.threshold.watch)
        val id = f.withdrawalRepo.observeRecords().first().single().id
        f.withdrawalRepo.applyPayoutResult(id, 3, "PAYEE_NAME_DOES_NOT_MATCH", allowNameMismatchRefund = true)
        advanceUntilIdle()
        assertEquals(5, controller.selectedTier!!.threshold.watch)
        assertEquals(WithdrawGate.Allowed, controller.tryStartWithdraw())
        assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())
        // The refunded order must not force this retry into the local-only quota fallback.
        assertEquals(2, f.payoutGateway.submitCount)
        assertEquals(0.9, f.balanceStore.currentAmount(), eps)
        assertEquals(0.9, f.adRevenueStore.currentAmount(), eps)
    }

    @Test
    fun openingWithdrawPageAndNormalSubmissionNeverRecoverRecordsPageRefunds() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        bindAccount(f)
        f.lotteryStore.markDrawn(5)
        f.balanceStore.add(1.0)
        f.adRevenueStore.add(1.0)
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 5))
        val original = controllerOf(f, initialTiers = listOf(lotteryTier()))
        original.onBalanceChanged(1.0)
        boot(original)
        original.select(0)
        assertEquals(WithdrawGate.Allowed, original.tryStartWithdraw())
        assertEquals(WithdrawSubmitResult.Submitted, original.confirm())
        val id = f.withdrawalRepo.observeRecords().first().single().id
        // Simulate a confirmed records-page refund interrupted before its preference write.
        f.dao.applyPayoutResult(id, 3, "PAYEE_NAME_DOES_NOT_MATCH", allowNameMismatchRefund = true)
        assertNull(f.lotteryStore.current().pendingWatchThreshold)

        val localTier = WithdrawTier(id = "local_retry", amount = 0.1,
            threshold = WithdrawThreshold(watch = 0), limit = 0)
        val reopened = controllerOf(f, initialTiers = listOf(localTier))
        reopened.onBalanceChanged(1.0)
        boot(reopened)
        assertNull(f.lotteryStore.current().pendingWatchThreshold)
        reopened.select(0)
        assertEquals(WithdrawGate.Allowed, reopened.tryStartWithdraw())
        assertEquals(WithdrawSubmitResult.Submitted, reopened.confirm())
        assertNull(f.lotteryStore.current().pendingWatchThreshold)
        assertEquals(0.9, f.balanceStore.currentAmount(), eps)
        assertEquals(1.0, f.adRevenueStore.currentAmount(), eps)
        val local = f.dao.observeWithdrawals().first().single { it.id != id }
        assertFalse(local.nameMismatchRefundEligible)
        assertNull(local.serverRecordNo)
        assertEquals(10 * 10_000L, local.debitedBalanceMicros)
        assertEquals(0L, local.debitedAdRevenueMicros)
        assertEquals(-local.debitedBalanceMicros, f.dao.observeRewardEntries().first()
            .single { it.source == "withdrawal" && it.id == "withdrawal:${local.id}" }.amount)

        WithdrawRecordsController(f.withdrawalRepo, f.payoutGateway, allowNameMismatchRefund = true)
            .refreshPendingRecords()
        assertEquals(5, f.lotteryStore.current().pendingWatchThreshold)
    }

    @Test
    fun confirm_specialCoveredPayoutDocumentIdError_returnsToastMessageAndDoesNotDeductOrRecord() =
        runTest(UnconfinedTestDispatcher()) {
            val f = fixture()
            val controller = controllerOf(f)
            bindAccount(f)
            f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 5))
            f.balanceStore.add(1.0)
            f.adRevenueStore.add(1.0)
            f.payoutGateway.submitFailure = payoutServiceError(result = 121)
            controller.onBalanceChanged(1.0)
            boot(controller)
            controller.select(SPECIAL)
            controller.tryStartWithdraw()

            val result = controller.confirm()
            advanceUntilIdle()

            assertEquals(WithdrawSubmitResult.Failed(payoutMessage(resultCode = 121)), result)
            assertEquals(1.0, f.adRevenueStore.currentAmount(), eps)
            assertEquals(1.0, f.balanceStore.currentAmount(), eps)
            assertEquals(1, f.payoutGateway.submitCount)
            assertTrue(f.withdrawalRepo.observeRecords().first().isEmpty())
            assertEquals(WithdrawPhase.Idle, controller.phase)
        }

    @Test
    fun confirm_specialCoveredPayoutErrors_useServerErrorMap() = runTest(UnconfinedTestDispatcher()) {
        val cases = listOf(
            1, 4, 6, 101, 110, 111, 112, 113, 118, 119, 120, 121, 122, 123,
            124, 125, 128, 129, 130, 131, 133, 135, 136, 137, 138, 139, 140, 141,
            142, 143, 160, 162, 163, 200, 201,
        )

        cases.forEach { error ->
            val f = fixture()
            val controller = controllerOf(f)
            bindAccount(f)
            f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 5))
            f.balanceStore.add(1.0)
            f.adRevenueStore.add(1.0)
            f.payoutGateway.submitFailure = payoutServiceError(result = error)
            controller.onBalanceChanged(1.0)
            boot(controller)
            controller.select(SPECIAL)
            controller.tryStartWithdraw()

            val result = controller.confirm()

            assertEquals(
                "error=$error",
                WithdrawSubmitResult.Failed(payoutMessage(resultCode = error)),
                result,
            )
        }
    }

    @Test
    fun confirm_http429_usesTooFrequentMessage() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        bindAccount(f)
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 5))
        f.balanceStore.add(1.0)
        f.adRevenueStore.add(1.0)
        f.payoutGateway.submitFailure = payoutServiceError(result = null, httpCode = 429)
        controller.onBalanceChanged(1.0)
        boot(controller)
        controller.select(SPECIAL)
        controller.tryStartWithdraw()

        assertEquals(
            WithdrawSubmitResult.Failed(payoutMessage(httpCode = 429)),
            controller.confirm(),
        )
        assertTrue(f.withdrawalRepo.observeRecords().first().isEmpty())
    }

    @Test
    fun watchProgress_capsAtThreshold_andResetsAfterWithdraw() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        bindAccount(f)
        f.balanceStore.add(1.0)
        f.adRevenueStore.add(1.0) // 覆盖特殊档，确保 confirm 走完整流程
        // 线上旧版本 total_drama 已有 count 原样保留：有效进度 = 8 − 0 = 8。
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 8))
        controller.onBalanceChanged(1.0)
        boot(controller)
        controller.select(SPECIAL) // watch=5

        assertEquals(8, controller.watchedEpisodes)

        // 满足门槛 → 提现成功后，基线推进到 8，本轮有效进度清零。
        controller.tryStartWithdraw()
        controller.confirm()
        advanceUntilIdle()
        assertEquals(8, f.dao.getWatchBaselineCount())
        assertEquals(0, controller.watchedEpisodes)

        // 重置后立刻再提现：门槛重新从 0 计，未达 5 被拦截。
        val gate = controller.tryStartWithdraw()
        assertTrue(gate is WithdrawGate.BlockedThreshold)
        assertEquals(R.string.withdraw_threshold_watch, (gate as WithdrawGate.BlockedThreshold).messageRes)

        // 再累计观看 5 集（total_drama 总 13）→ 有效进度 13 − 8 = 5，重新达标。
        f.dao.upsertTaskCounter(
            TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 13)
        )
        advanceUntilIdle()
        assertEquals(5, controller.watchedEpisodes)
        assertEquals(WithdrawGate.Allowed, controller.tryStartWithdraw())
    }

    @Test
    fun realApiPayoutIncrementsThresholdForSameTierOnly() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val steppedTier = tiers().first().copy(
            threshold = WithdrawThreshold(
                watch = 5,
                watchByPayoutNumber = listOf(
                    WithdrawWatchStep(payoutNumber = 2, watch = 7),
                    WithdrawWatchStep(payoutNumber = 3, watch = 9),
                    WithdrawWatchStep(payoutNumber = 4, watch = 11),
                ),
            ),
        )
        val controller = controllerOf(f, initialTiers = listOf(steppedTier) + tiers().drop(1))
        bindAccount(f)
        f.balanceStore.add(2.0)
        f.adRevenueStore.add(2.0)
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 5))
        controller.onBalanceChanged(2.0)
        boot(controller)
        controller.select(SPECIAL)

        assertEquals(5, controller.selectedTier!!.threshold.watch)
        assertEquals(WithdrawGate.Allowed, controller.tryStartWithdraw())
        assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())
        advanceUntilIdle()

        val record = f.withdrawalRepo.observeRecords().first().single()
        assertEquals("tier_01", record.tierId)
        assertEquals("test_record", record.serverRecordNo)
        assertEquals(7, controller.selectedTier!!.threshold.watch)

        // 第一轮后基线为 5；再看 6 集仍差 1，达到 7 集才允许第二轮。
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 11))
        advanceUntilIdle()
        assertTrue(controller.tryStartWithdraw() is WithdrawGate.BlockedThreshold)
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 12))
        advanceUntilIdle()
        assertEquals(WithdrawGate.Allowed, controller.tryStartWithdraw())
    }

    @Test
    fun lotteryNextWatchThresholdOverridesThenRestoresPayoutNumberThreshold() =
        runTest(UnconfinedTestDispatcher()) {
            val f = fixture()
            f.lotteryStore.markDrawn(grantedWatchThreshold = 5)
            bindAccount(f)
            f.balanceStore.add(1.0)
            f.adRevenueStore.add(1.0)
            f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 4))
            val controller = controllerOf(f, initialTiers = listOf(lotteryTier()))
            controller.onBalanceChanged(1.0)
            boot(controller)
            controller.select(0)

            assertEquals(5, controller.selectedTier!!.threshold.watch)
            assertTrue(controller.tryStartWithdraw() is WithdrawGate.BlockedThreshold)

            f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 5))
            advanceUntilIdle()
            assertEquals(WithdrawGate.Allowed, controller.tryStartWithdraw())
            assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())
            advanceUntilIdle()

            assertNull(f.lotteryStore.current().pendingWatchThreshold)
            assertEquals(5, f.dao.getWatchBaselineCount())
            assertEquals(20, controller.selectedTier!!.threshold.watch)
        }

    @Test
    fun lotteryNextWatchThresholdSurvivesFailedPayout() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        f.lotteryStore.markDrawn(grantedWatchThreshold = 5)
        bindAccount(f)
        f.balanceStore.add(1.0)
        f.adRevenueStore.add(1.0)
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 5))
        f.payoutGateway.submitFailure = payoutServiceError(result = 121)
        val controller = controllerOf(f, initialTiers = listOf(lotteryTier()))
        controller.onBalanceChanged(1.0)
        boot(controller)
        controller.select(0)
        controller.tryStartWithdraw()

        val result = controller.confirm()
        advanceUntilIdle()

        assertEquals(WithdrawSubmitResult.Failed(payoutMessage(resultCode = 121)), result)
        assertEquals(5, f.lotteryStore.current().pendingWatchThreshold)
        assertNull(f.dao.getWatchBaselineCount())
    }

    @Test
    fun localOnlyPayoutDoesNotIncrementDynamicThreshold() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val steppedTier = tiers().first().copy(
            threshold = WithdrawThreshold(
                watch = 5,
                watchByPayoutNumber = listOf(WithdrawWatchStep(payoutNumber = 2, watch = 7)),
            ),
        )
        val controller = controllerOf(f, initialTiers = listOf(steppedTier) + tiers().drop(1))
        bindAccount(f)
        f.balanceStore.add(1.0)
        f.adRevenueStore.add(0.05)
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 5))
        controller.onBalanceChanged(1.0)
        boot(controller)
        controller.select(SPECIAL)

        controller.tryStartWithdraw()
        controller.confirm()
        advanceUntilIdle()

        val record = f.withdrawalRepo.observeRecords().first().single()
        assertEquals("tier_01", record.tierId)
        assertNull(record.serverRecordNo)
        assertEquals(5, controller.selectedTier!!.threshold.watch)
    }

    @Test
    fun watchThreshold_usesTotalDramaAsWatchedProgress() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        bindAccount(f)
        f.balanceStore.add(1.0)
        controller.onBalanceChanged(1.0)
        // total_drama 是累计观看集数，3 < 5 仍被门槛拦截。
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 3))
        boot(controller)
        controller.select(SPECIAL)

        val gate = controller.tryStartWithdraw()

        assertEquals(3, controller.watchedEpisodes)
        assertTrue(gate is WithdrawGate.BlockedThreshold)
        assertEquals(R.string.withdraw_threshold_watch, (gate as WithdrawGate.BlockedThreshold).messageRes)
    }

    @Test
    fun normalTierWithdraw_doesNotResetWatchBaseline() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        bindAccount(f)
        // 已累计 3 集观看（未达特殊档门槛 5），基线仍为 0。
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 3))
        f.balanceStore.add(150.0)
        controller.onBalanceChanged(150.0)
        boot(controller)
        controller.select(NORMAL) // 无观看门槛
        controller.tryStartWithdraw()

        controller.confirm()
        advanceUntilIdle()

        // 普通档无观看门槛：不应写入 / 推进基线，特殊档门槛进度不受影响。
        assertEquals(null, f.dao.getWatchBaselineCount())
        assertEquals(3, controller.watchedEpisodes)
    }

    @Test
    fun activatedWatchPolicyWithoutPostWatchGate_defaultsToCheckInLoop() =
        runTest(UnconfinedTestDispatcher()) {
            val f = fixture()
            val normalActivationTier = WithdrawTier(
                id = "tier_04",
                amount = 300.0,
                threshold = WithdrawThreshold(
                    watch = 0,
                    watchActivationPolicy = WithdrawWatchActivationPolicy(
                        steps = listOf(
                            WithdrawWatchActivationStep(day = 1, watch = 20),
                            WithdrawWatchActivationStep(day = 2, watch = 10),
                        ),
                    ),
                ),
                limit = 0,
            )
            val controller = controllerOf(
                f = f,
                initialTiers = listOf(normalActivationTier),
                userAgeDay = 99,
                watchActivationDay = 2,
            )
            bindAccount(f)
            f.balanceStore.add(300.0)
            f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 9))
            controller.onBalanceChanged(300.0)
            boot(controller)
            controller.select(0)

            assertFalse(controller.selectedTier!!.isSpecial)
            assertEquals(10, controller.selectedTier!!.threshold.watch)
            assertTrue(controller.tryStartWithdraw() is WithdrawGate.BlockedThreshold)

            f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 10))
            advanceUntilIdle()
            assertEquals(WithdrawGate.BlockedPostWatchCheckIn, controller.tryStartWithdraw())
            advanceUntilIdle()
            assertEquals(
                WithdrawPhase.PostWatchCheckInRequired(canCheckInToday = false),
                controller.phase,
            )
            assertEquals(10, controller.watchedEpisodes)
            assertEquals(null, f.dao.getWatchBaselineCount())
            assertEquals("tier_04", f.dao.getWithdrawWatchCycle("tier_04")!!.tierId)
            assertEquals(0, f.dao.observeWithdrawals().first().size)
            assertEquals(0, f.payoutGateway.submitCount)
        }

    @Test
    fun normalTierConfiguredButNotActivatedWatchPolicy_keepsBaseWatchWithoutGate() =
        runTest(UnconfinedTestDispatcher()) {
            val f = fixture()
            val normalActivationTier = WithdrawTier(
                id = "tier_04",
                amount = 300.0,
                threshold = WithdrawThreshold(
                    watch = 0,
                    watchActivationPolicy = WithdrawWatchActivationPolicy(
                        steps = listOf(WithdrawWatchActivationStep(day = 1, watch = 20)),
                        postWatchGate = WithdrawPostWatchGate(
                            type = WithdrawPostWatchGate.TYPE_NEXT_DAY_CHECK_IN_LOOP,
                            resetWatchProgressOnCheckIn = true,
                        ),
                    ),
                ),
                limit = 0,
            )
            val controller = controllerOf(
                f = f,
                initialTiers = listOf(normalActivationTier),
                userAgeDay = 1,
            )
            bindAccount(f)
            f.balanceStore.add(300.0)
            controller.onBalanceChanged(300.0)
            boot(controller)
            controller.select(0)

            assertEquals(0, controller.selectedTier!!.threshold.watch)
            assertEquals(WithdrawGate.Allowed, controller.tryStartWithdraw())
            assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())
            assertEquals(0, f.payoutGateway.submitCount)
            assertEquals(1, f.dao.observeWithdrawals().first().size)
        }

    @Test
    fun activatedPostWatchGate_repeatsWatchThenFutureCheckInWithoutSubmitting() =
        runTest(UnconfinedTestDispatcher()) {
            val f = fixture()
            val loopTier = WithdrawTier(
                id = "tier_04",
                amount = 300.0,
                threshold = WithdrawThreshold(
                    watch = 0,
                    watchActivationPolicy = WithdrawWatchActivationPolicy(
                        steps = listOf(
                            WithdrawWatchActivationStep(day = 1, watch = 20),
                            WithdrawWatchActivationStep(day = 2, watch = 10),
                        ),
                        postWatchGate = WithdrawPostWatchGate(
                            type = WithdrawPostWatchGate.TYPE_NEXT_DAY_CHECK_IN_LOOP,
                            resetWatchProgressOnCheckIn = true,
                        ),
                    ),
                ),
                limit = 0,
            )
            var currentNow = now
            var activationDay = 1
            val controller = controllerOf(
                f = f,
                initialTiers = listOf(loopTier),
                currentTimeMillis = { currentNow },
                activationDayAt = { _, _ -> activationDay },
            )
            bindAccount(f)
            f.balanceStore.add(300.0)
            controller.onBalanceChanged(300.0)
            f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 19))
            boot(controller)
            controller.select(0)

            assertTrue(controller.tryStartWithdraw() is WithdrawGate.BlockedThreshold)
            f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 20))
            advanceUntilIdle()
            assertEquals(WithdrawGate.BlockedPostWatchCheckIn, controller.tryStartWithdraw())
            assertEquals(
                WithdrawPhase.PostWatchCheckInRequired(canCheckInToday = false),
                controller.phase,
            )
            val firstCycle = f.dao.getWithdrawWatchCycle("tier_04")!!
            assertEquals(300.0, f.balanceStore.currentAmount(), eps)
            assertEquals(0, f.dao.observeWithdrawals().first().size)

            // 同日签到不能消费刚创建的等待状态，且重复点击不得推迟 waitingSince。
            f.dao.upsertCheckInAndCompleteWithdrawWatchCycles(
                CheckInEntity(streakCount = 1, lastCheckInEpochDay = firstCycle.waitingSinceEpochDay, maxStreakCount = 1)
            )
            assertEquals(firstCycle, f.dao.getWithdrawWatchCycle("tier_04"))
            assertEquals(null, f.dao.getWatchBaselineCount())
            assertEquals(WithdrawGate.BlockedPostWatchCheckIn, controller.tryStartWithdraw())
            assertEquals(firstCycle, f.dao.getWithdrawWatchCycle("tier_04"))

            // 之后某日仍未签到时，弹框改为「完成今日签到」，pending 日期不变。
            val nextEpochDay = firstCycle.waitingSinceEpochDay + 1L
            activationDay = 2
            currentNow = Instant.ofEpochSecond(nextEpochDay * 86_400L)
                .atZone(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
            assertEquals(WithdrawGate.BlockedPostWatchCheckIn, controller.tryStartWithdraw())
            assertEquals(
                WithdrawPhase.PostWatchCheckInRequired(canCheckInToday = true),
                controller.phase,
            )
            assertEquals(firstCycle, f.dao.getWithdrawWatchCycle("tier_04"))

            // 之后某日签到原子地推进通用基线并清 pending；Day 2 重新需要 10 集。
            f.dao.upsertCheckInAndCompleteWithdrawWatchCycles(
                CheckInEntity(streakCount = 2, lastCheckInEpochDay = nextEpochDay, maxStreakCount = 2)
            )
            assertNull(f.dao.getWithdrawWatchCycle("tier_04"))
            assertEquals(20, f.dao.getWatchBaselineCount())

            f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 29))
            advanceUntilIdle()
            assertEquals(10, controller.selectedTier!!.threshold.watch)
            assertTrue(controller.tryStartWithdraw() is WithdrawGate.BlockedThreshold)
            f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 30))
            advanceUntilIdle()
            assertEquals(WithdrawGate.BlockedPostWatchCheckIn, controller.tryStartWithdraw())
            assertEquals(nextEpochDay, f.dao.getWithdrawWatchCycle("tier_04")!!.waitingSinceEpochDay)
            assertEquals(WithdrawSubmitResult.BlockedPostWatchCheckIn, controller.confirm())
            assertEquals(300.0, f.balanceStore.currentAmount(), eps)
            assertEquals(0, f.dao.observeWithdrawals().first().size)
        }

    @Test
    fun confirm_specialNotCovered_keepsAdRevenue_deductsBalance_andRecords() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        bindAccount(f)
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 5))
        f.balanceStore.add(1.0)
        f.adRevenueStore.add(0.05)         // 广告收益 $0.05 < 档位 $0.1 → 仅本地记录
        controller.onBalanceChanged(1.0)
        boot(controller)
        controller.select(SPECIAL)
        controller.tryStartWithdraw()

        controller.confirm()
        advanceUntilIdle()

        assertEquals(0.05, f.adRevenueStore.currentAmount(), eps) // 广告收益不变
        assertTrue(controller.phase is WithdrawPhase.Submitted)
        assertEquals(0.9, f.balanceStore.currentAmount(), eps)    // 余额仍扣减 0.1
        assertEquals(1, f.withdrawalRepo.observeRecords().first().size)
    }

    @Test
    fun confirm_specialCoveredWhenAdRevenueEqualsAmount() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        bindAccount(f)
        f.dao.upsertTaskCounter(TaskCounterEntity(TaskProgressRepository.TASK_TOTAL_DRAMA, count = 5))
        f.balanceStore.add(1.0)
        f.adRevenueStore.add(0.1)          // 广告收益正好等于档位 $0.1 → 算覆盖（≥），走接口并扣减
        controller.onBalanceChanged(1.0)
        boot(controller)
        controller.select(SPECIAL)
        controller.tryStartWithdraw()

        controller.confirm()
        advanceUntilIdle()

        assertEquals(0.0, f.adRevenueStore.currentAmount(), eps) // 等于即覆盖，扣减 0.1 后归零
        assertEquals(0.9, f.balanceStore.currentAmount(), eps)
    }

    @Test
    fun confirm_normalTier_deductsBalanceOnly_andRecords() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f)
        bindAccount(f)
        f.balanceStore.add(150.0)
        f.adRevenueStore.add(500.0)        // 普通档不看广告收益
        controller.onBalanceChanged(150.0)
        boot(controller)
        controller.select(NORMAL)
        controller.tryStartWithdraw()

        controller.confirm()
        advanceUntilIdle()

        assertEquals(500.0, f.adRevenueStore.currentAmount(), eps) // 广告收益不变
        assertEquals(50.0, f.balanceStore.currentAmount(), eps)    // 150 - 100
        val records = f.withdrawalRepo.observeRecords().first()
        assertEquals(1, records.size)
        assertEquals(100.0, records[0].amount, eps)
    }

    @Test
    fun confirm_defaultMarketUsesPayPalAndNeverCallsPayout() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f, appLanguage = AppLanguage.SIMPLIFIED_CHINESE)
        f.paymentStore.bind(PaymentAccount("user@example.com", PixKeyType.EMAIL, "user@example.com", "", WithdrawPaymentMethod.PAYPAL))
        f.balanceStore.add(250.0)
        f.adRevenueStore.add(500.0)
        controller.onBalanceChanged(250.0)
        boot(controller)
        controller.select(0) // 默认地区只展示普通 $200 档。
        controller.tryStartWithdraw()

        assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())
        advanceUntilIdle()

        assertEquals(0, f.payoutGateway.submitCount)
        assertEquals(500.0, f.adRevenueStore.currentAmount(), eps)
        assertEquals(50.0, f.balanceStore.currentAmount(), eps)
        val records = f.withdrawalRepo.observeRecords().first()
        assertEquals(1, records.size)
        assertEquals(200.0, records[0].amount, eps)
        assertEquals("PayPal", records[0].method)
        assertEquals("user@example.com", records[0].account)
        assertNull(records[0].serverRecordNo)
        assertEquals(WithdrawalStatus.PENDING, records[0].status)
    }

    @Test
    fun confirm_unitedStatesNormalTier_doesNotCallPayout_andRecordsLocalReview() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f, appLanguage = AppLanguage.ENGLISH)
        bindEmailAccount(f)
        f.balanceStore.add(250.0)
        f.adRevenueStore.add(500.0)
        controller.onBalanceChanged(250.0)
        boot(controller)
        controller.select(2) // 普通 $200 档仍只落本地记录。
        controller.tryStartWithdraw()

        assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())
        advanceUntilIdle()

        assertEquals(0, f.payoutGateway.submitCount)
        assertEquals(500.0, f.adRevenueStore.currentAmount(), eps)
        assertEquals(50.0, f.balanceStore.currentAmount(), eps)
        val records = f.withdrawalRepo.observeRecords().first()
        assertEquals(1, records.size)
        assertEquals(200.0, records[0].amount, eps)
        assertEquals(WithdrawController.EMAIL_METHOD, records[0].method)
        assertEquals("user@example.com", records[0].account)
        assertNull(records[0].serverRecordNo)
        assertEquals(WithdrawalStatus.PENDING, records[0].status)
    }

    @Test
    fun unitedStatesBothSpecialAmountsSubmitAndDeductTheirFullDollarAmount() = runTest(UnconfinedTestDispatcher()) {
        listOf(1.0, 3.0).forEachIndexed { index, amount ->
            val f = fixture()
            val tier = dailyLimitedTier("tier_0${index + 1}", amount)
            val controller = controllerOf(f, initialTiers = listOf(tier), appLanguage = AppLanguage.ENGLISH)
            bindEmailAccount(f)
            f.balanceStore.add(10.0)
            f.adRevenueStore.add(10.0)
            controller.onBalanceChanged(10.0)
            boot(controller)
            controller.select(0)
            assertEquals(WithdrawGate.Allowed, controller.tryStartWithdraw())
            assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())
            advanceUntilIdle()
            assertEquals(1, f.payoutGateway.submitCount)
            assertEquals(index, f.payoutGateway.lastTierIndex)
            assertEquals(10.0 - amount, f.balanceStore.currentAmount(), eps)
            assertEquals(10.0 - amount, f.adRevenueStore.currentAmount(), eps)
            val record = f.withdrawalRepo.observeRecords().first().single()
            assertEquals(amount, record.amount, eps)
            assertEquals(amount, record.originalAmount!!, eps)
            assertEquals("USD", record.originalCurrencyCode)
            assertEquals("Tremendous", record.method)
            assertEquals("user@example.com", record.account)
            assertNotNull(record.serverRecordNo)
        }
    }

    @Test
    fun unitedStatesInsufficientRevenueKeepsExistingLocalReviewFlow() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val controller = controllerOf(f, initialTiers = listOf(dailyLimitedTier("tier_01", 1.0)), appLanguage = AppLanguage.ENGLISH)
        bindEmailAccount(f)
        f.balanceStore.add(10.0)
        f.adRevenueStore.add(0.99)
        controller.onBalanceChanged(10.0)
        boot(controller)
        controller.select(0)
        assertEquals(WithdrawGate.Allowed, controller.tryStartWithdraw())
        assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())
        assertEquals(0, f.payoutGateway.submitCount)
        assertEquals(0.99, f.adRevenueStore.currentAmount(), eps)
        assertEquals(9.0, f.balanceStore.currentAmount(), eps)
        assertNull(f.withdrawalRepo.observeRecords().first().single().serverRecordNo)
    }

    @Test
    fun dailyApiLimitIncludesConfiguredFifthRealPayout() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val tier = dailyLimitedTier(id = "tier_01", amount = 0.1, maxCount = 5)
        preloadRealPayouts(f, tier, count = 4)
        bindAccount(f)
        f.balanceStore.add(1.0)
        f.adRevenueStore.add(1.0)
        val controller = controllerOf(f, initialTiers = listOf(tier))
        controller.onBalanceChanged(1.0)
        boot(controller)
        controller.select(0)
        controller.tryStartWithdraw()

        assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())
        advanceUntilIdle()

        assertEquals(1, f.payoutGateway.submitCount)
        assertEquals(5, f.withdrawalRepo.observeRecords().first().count { it.serverRecordNo != null })
        assertEquals(0.9, f.adRevenueStore.currentAmount(), eps)
    }

    @Test
    fun dailyApiLimitRoutesSixthPayoutToExistingLocalFlow() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val tier = dailyLimitedTier(id = "tier_01", amount = 0.1, maxCount = 5)
        preloadRealPayouts(f, tier, count = 5)
        bindAccount(f)
        f.balanceStore.add(1.0)
        f.adRevenueStore.add(1.0)
        val controller = controllerOf(f, initialTiers = listOf(tier))
        controller.onBalanceChanged(1.0)
        boot(controller)
        controller.select(0)
        controller.tryStartWithdraw()

        assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())
        advanceUntilIdle()

        val records = f.withdrawalRepo.observeRecords().first()
        assertEquals(0, f.payoutGateway.submitCount)
        assertEquals(6, records.size)
        assertEquals(5, records.count { it.serverRecordNo != null })
        assertEquals(1, records.count { it.serverRecordNo == null })
        assertEquals(1.0, f.adRevenueStore.currentAmount(), eps)
        assertEquals(0.9, f.balanceStore.currentAmount(), eps)
    }

    @Test
    fun dailyApiLimitIsCalculatedIndependentlyForEachSpecialTier() = runTest(UnconfinedTestDispatcher()) {
        val f = fixture()
        val low = dailyLimitedTier(id = "tier_01", amount = 0.1, maxCount = 5)
        val high = dailyLimitedTier(id = "tier_02", amount = 0.3, maxCount = 5)
        preloadRealPayouts(f, low, count = 5)
        bindAccount(f)
        f.balanceStore.add(1.0)
        f.adRevenueStore.add(1.0)
        val controller = controllerOf(f, initialTiers = listOf(low, high))
        controller.onBalanceChanged(1.0)
        boot(controller)
        controller.select(1)
        controller.tryStartWithdraw()

        assertEquals(WithdrawSubmitResult.Submitted, controller.confirm())
        advanceUntilIdle()

        val records = f.withdrawalRepo.observeRecords().first()
        assertEquals(1, f.payoutGateway.submitCount)
        assertEquals(5, records.count { it.tierId == low.id && it.serverRecordNo != null })
        assertEquals(1, records.count { it.tierId == high.id && it.serverRecordNo != null })
    }
}

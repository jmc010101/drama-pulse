package com.kineticafeel.shortdrama.ad

import com.remax.ads.AdDisplayListener
import com.remax.ads.AdErrorReason
import com.remax.ads.AdEvent
import com.remax.ads.AdFailure
import com.remax.ads.AdFormat
import com.remax.ads.AdUnit
import com.remax.ads.Event
import com.remax.ads.InventoryStatus
import com.remax.ads.Money
import com.remax.ads.Platform
import com.remax.ads.ShowResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 使用真实 SDK 类型与虚拟时间验证竞价和展示终态，不触发广告网络、真实钱包或统计上报。 */
@OptIn(ExperimentalCoroutinesApi::class)
class RemaxFullscreenTest {
    @Test
    fun onlyColdOpenAndChannelEnabledRewardedCanCompete() {
        val strategy = FullscreenStrategy()
        assertTrue(strategy.compete(AdFormat.OPEN, competeOnOpen = true, cacheOnly = false))
        assertFalse(strategy.compete(AdFormat.OPEN, competeOnOpen = false, cacheOnly = false))
        assertFalse(strategy.compete(AdFormat.OPEN, competeOnOpen = true, cacheOnly = true))
        assertTrue(strategy.compete(AdFormat.REWARDED, competeOnOpen = false, cacheOnly = false))
        assertFalse(strategy.copy(rewardedCompetes = false).compete(AdFormat.REWARDED, false, false))
        assertFalse(strategy.compete(AdFormat.INTERSTITIAL, competeOnOpen = true, cacheOnly = false))
    }

    @Test
    fun followUpOpenTakesPrecedenceOverNativeAndNeverRunsAtZero() {
        // 新版内置渠道缺少业务策略节点，不能因此新增展示机会。
        assertFalse(FullscreenStrategy().appendOpen(2))
        assertFalse(FullscreenStrategy().redirectToNative(3))
        val strategy = FullscreenStrategy(appOpenInterval = 2, nativeInterval = 3)
        assertFalse(strategy.appendOpen(0))
        assertFalse(strategy.appendOpen(1))
        assertTrue(strategy.appendOpen(2))
        assertFalse(strategy.redirectToNative(3))
        val native = strategy.copy(appOpenInterval = 0)
        assertFalse(native.appendOpen(2))
        assertFalse(native.redirectToNative(0))
        assertTrue(native.redirectToNative(3))
        assertFalse(native.copy(nativeInterval = 0).redirectToNative(3))
    }

    @Test
    fun dailyCappedPrimaryFallsBackToInterstitialWithoutNativeRedirection() {
        val strategy = FullscreenStrategy(nativeInterval = 3)
        assertTrue(strategy.redirectToNative(3))
        assertFalse(strategy.redirectToNative(3, frequencyFallback = true))
    }

    @Test
    fun cappedInterstitialSkipsCompetitionButReportsItsOwnLimitOnFallback() {
        assertFalse(interstitialRoundEnabled(frequencyFallback = false, interstitialCapped = true))
        assertTrue(interstitialRoundEnabled(frequencyFallback = true, interstitialCapped = true))
        assertTrue(interstitialRoundEnabled(frequencyFallback = false, interstitialCapped = false))
        assertTrue(interstitialRoundEnabled(frequencyFallback = true, interstitialCapped = false))
    }

    @Test
    fun bidLoadTimeoutRetainsOnlyPositiveIntegerMilliseconds() {
        assertEquals(3_500L, bidTimeoutMillis("""{"bid_load_timeout_ms":3500}"""))
        for (raw in listOf(
            null, "bad", "{}", """{"bid_load_timeout_ms":"5"}""", """{"bid_load_timeout_ms":0}""",
            """{"bid_load_timeout_ms":-1}""", """{"bid_load_timeout_ms":1.5}""",
            """{"bid_load_timeout_ms":2147483648}""", """{"bid_load_timeout_ms":1}trailing""",
        )) {
            assertEquals(8_000L, bidTimeoutMillis(raw))
        }
    }

    @Test
    fun singleRewardedWaitsForTheHigherBidAndStopsWhenAllPlatformsFinish() = runTest {
        val slow = AdUnit(Platform.TOPON, AdFormat.REWARDED, "slow")
        val fast = AdUnit(Platform.PANGLE, AdFormat.REWARDED, "fast")
        val events = MutableSharedFlow<AdEvent>()
        launch {
            delay(150)
            val slowId = mapOf("ad_platform" to slow.platform.wire, "ad_unit_name" to slow.id)
            events.emit(AdEvent(Event.LOADED, AdFormat.INTERSTITIAL, slowId))
            events.emit(AdEvent(Event.LOAD_FAIL, slow.format, slowId + ("ad_unit_name" to "other")))
            delay(150)
            events.emit(AdEvent(Event.LOADED, slow.format, slowId))
        }
        val closed = awaitBidWindow(8_000, fullscreen = true) { onReady ->
            val inventory = listOf(InventoryStatus.UnitStatus(fast, 1, InventoryStatus.PoolAvailability.ABSENT))
            awaitSlotBids(mutableSetOf(slow, fast), events, { inventory }, onReady) {
                delay(100)
                true
            }
        }
        assertFalse(closed)
        assertEquals(300L, testScheduler.currentTime)
        assertEquals(0, events.subscriptionCount.value)
    }

    @Test
    fun allConfiguredUnitsFailedDoesNotWaitForMissingUnitIds() = runTest {
        val events = MutableSharedFlow<AdEvent>()
        val unit = AdUnit(Platform.TOPON, AdFormat.REWARDED, "no_fill")
        launch {
            delay(150)
            events.emit(AdEvent(Event.LOAD_FAIL, unit.format, mapOf(
                "ad_platform" to unit.platform.wire, "ad_unit_name" to unit.id,
            )))
        }
        val short = awaitBidWindow(8_000, fullscreen = true) {
            awaitSlotBids(mutableSetOf(unit), events, { emptyList() }, { error("无填充不能启动比价") }) {
                awaitCancellation()
            }
        }
        assertFalse(short)
        assertEquals(150L, testScheduler.currentTime)
        assertEquals(0, events.subscriptionCount.value)
    }

    @Test
    fun comparisonCutoffRetainsOnlyUnfinishedUnits() = runTest {
        val winner = AdUnit(Platform.ADMOB, AdFormat.INTERSTITIAL, "winner")
        val failed = AdUnit(Platform.PANGLE, AdFormat.INTERSTITIAL, "failed")
        val slow = AdUnit(Platform.TOPON, AdFormat.INTERSTITIAL, "slow")
        val pending = mutableSetOf(winner, failed, slow)
        val events = MutableSharedFlow<AdEvent>()
        launch {
            delay(250)
            events.emit(AdEvent(Event.LOAD_FAIL, failed.format, mapOf(
                "ad_platform" to failed.platform.wire, "ad_unit_name" to failed.id,
            )))
        }
        val closed = awaitBidWindow(8_000, fullscreen = true) { onReady ->
            val inventory = listOf(InventoryStatus.UnitStatus(winner, 1, InventoryStatus.PoolAvailability.ABSENT))
            awaitSlotBids(pending, events, { inventory }, onReady) {
                delay(100)
                true
            }
        }
        assertTrue(closed)
        assertEquals(600L, testScheduler.currentTime)
        assertEquals(setOf(slow), pending)
        assertEquals(0, events.subscriptionCount.value)
    }

    @Test
    fun firstInventoryStartsSingleComparisonWindowAndReleasesSlowWaiter() = runTest {
        var cancelled = false
        val closed = awaitBidWindow(8_000, fullscreen = true) { ready ->
            launch {
                try {
                    awaitCancellation()
                } finally {
                    cancelled = true
                }
            }
            delay(250)
            ready()
            delay(200)
            ready()
        }
        assertTrue(closed)
        assertTrue(cancelled)
        assertEquals(750L, testScheduler.currentTime)
    }

    @Test
    fun expiredFirstBidWaitsForNextCandidateWithoutRestartingComparison() = runTest {
        var live = true
        val early = awaitBidWindow(2_000L, fullscreen = true, hasInventory = { live }) { ready ->
            ready()
            delay(250L)
            live = false
            delay(600L)
            live = true
            ready()
            awaitCancellation()
        }
        assertTrue(early)
        assertEquals(850L, testScheduler.currentTime)
    }

    @Test
    fun lostInventoryCannotExtendTheHardDeadline() = runTest {
        val early = awaitBidWindow(1_200L, fullscreen = true, hasInventory = { false }) { ready ->
            ready()
            awaitCancellation()
        }
        assertFalse(early)
        assertEquals(1_200L, testScheduler.currentTime)
    }

    @Test
    fun noFillDoesNotShortenTheOtherBidAndBothShareHardDeadline() = runTest {
        val filled = awaitBidWindow(8_000, fullscreen = true) { ready ->
            launch { delay(1_000); ready() }
        }
        assertFalse(filled)
        assertEquals(1_000L, testScheduler.currentTime)
        assertFalse(awaitBidWindow(300, fullscreen = true) { ready -> ready(); awaitCancellation() })
        assertEquals(1_300L, testScheduler.currentTime)
        assertFalse(awaitBidWindow(8_000, fullscreen = true) { awaitCancellation() })
        assertEquals(9_300L, testScheduler.currentTime)
    }

    @Test
    fun nativeAndBannerWaitForOfficialInventoryOrConfiguredDeadline() = runTest {
        val regular = AdUnit(Platform.TOPON, AdFormat.NATIVE, "topon")
        val google = AdUnit(Platform.ADMOB, AdFormat.NATIVE, "admob")
        val events = MutableSharedFlow<AdEvent>()
        val closed = awaitBidWindow(3_500, fullscreen = false) { ready ->
            awaitSlotBids(mutableSetOf(regular, google), events, {
                val pool = if (testScheduler.currentTime >= 1_100L) InventoryStatus.PoolAvailability.READY
                    else InventoryStatus.PoolAvailability.NOT_READY
                listOf(
                    InventoryStatus.UnitStatus(regular, 1, InventoryStatus.PoolAvailability.ABSENT),
                    InventoryStatus.UnitStatus(google, 0, pool),
                )
            }, ready) { true }
        }
        assertFalse(closed)
        assertEquals(1_100L, testScheduler.currentTime)
        assertEquals(0, events.subscriptionCount.value)
        assertFalse(awaitBidWindow(3_500, fullscreen = false) { ready -> ready(); awaitCancellation() })
        assertEquals(4_600L, testScheduler.currentTime)
    }

    @Test
    fun cancellationAndExceptionAreReportedOnlyBeforeSdkSubmission() = runTest {
        val reports = mutableListOf<String>()
        val report: (String, AdFormat, String) -> Unit = { position, format, reason ->
            assertEquals("test", position)
            assertEquals(AdFormat.REWARDED, format)
            reports += reason
        }
        val waiting = launch { withAdSubmission("test", AdFormat.REWARDED, report) { awaitCancellation() } }
        testScheduler.runCurrent()
        waiting.cancelAndJoin()
        withAdSubmission("test", AdFormat.REWARDED, report) { false }
        runCatching { withAdSubmission("test", AdFormat.REWARDED, report) { error("before submit") } }
        withAdSubmission("test", AdFormat.REWARDED, report) { submit ->
            submit()
            ShowResult.NoInventory
        }
        val submitted = launch {
            withAdSubmission("test", AdFormat.REWARDED, report) { submit ->
                submit()
                awaitCancellation()
            }
        }
        testScheduler.runCurrent()
        submitted.cancelAndJoin()
        assertEquals(listOf("show_cancelled_before_submission", "show_cancelled_before_submission", "show_exception"), reports)
    }

    @Test
    fun missingHostResolvesColdStartLoadingImmediately() = runTest {
        val callbacks = mutableListOf<Boolean>()
        assertNull(showAppOpenAd(null, onLoaded = { callbacks += it }))
        assertEquals(listOf(false), callbacks)
        assertEquals(0L, testScheduler.currentTime)
    }

    @Test
    fun rejectedOrEmptyInventoryNeverWaitsForListener() = runTest {
        val rejected = ShowResult.Rejected(AdFailure.PolicyRejected(AdErrorReason.FREQUENCY_CAPPED))
        val loaded = mutableListOf<Boolean>()
        for (result in listOf(ShowResult.NoInventory, rejected)) {
            val terminal = awaitFullscreenDisplay(onLoaded = { loaded.add(it) }) { result }
            assertTrue(terminal is AdResult.Failure)
        }
        assertEquals(listOf(false, false), loaded)
    }

    @Test
    fun rewardCloseWithoutRewardStillCountsAsACompletedAd() = runTest {
        val result = awaitFullscreenDisplay {
            it.onImpression(Money(0.0, "USD"))
            it.onClose()
            ShowResult.Submitted("rewarded")
        }
        assertEquals(AdResult.Success(Unit), result)
    }

    @Test
    fun submittedImpressionAndRewardAreNotCloseSignals() = runTest {
        val callback = CompletableDeferred<AdDisplayListener>()
        val loaded = mutableListOf<Boolean>()
        val waiting = async {
            awaitFullscreenDisplay(onLoaded = { loaded.add(it) }) {
                callback.complete(it)
                ShowResult.Submitted("session")
            }
        }
        val listener = callback.await()
        listener.onImpression(Money(0.01, "USD"))
        listener.onReward("cash", 1)
        testScheduler.runCurrent()
        assertEquals(listOf(true), loaded)
        assertFalse(waiting.isCompleted)
        listener.onClose()
        listener.onError(AdFailure.NoFill())
        assertEquals(AdResult.Success(Unit), waiting.await())
    }

    @Test
    fun mixedFallbackUsesOnlyTheCurrentSessionsClosedFormat() = runTest {
        val events = MutableSharedFlow<AdEvent>(extraBufferCapacity = 4)
        val result = observeMixedClose(events) { submitted ->
            awaitFullscreenDisplay(onSubmitted = submitted) { listener ->
                events.tryEmit(AdEvent(Event.CLOSE, AdFormat.INTERSTITIAL, mapOf("session_id" to "previous")))
                events.tryEmit(AdEvent(Event.POSITION, AdFormat.INTERSTITIAL, mapOf("session_id" to "mixed")))
                events.tryEmit(AdEvent(Event.CLOSE, AdFormat.OPEN, mapOf("session_id" to "mixed")))
                listener.onClose()
                ShowResult.Submitted("mixed")
            }
        }
        assertEquals(AdResult.Success(Unit) to AdFormat.OPEN, result)
        assertEquals(0, events.subscriptionCount.value)
    }

    @Test
    fun failureOrMissingCloseEventNeverTriggersAnotherAd() = runTest {
        val events = MutableSharedFlow<AdEvent>()
        val failed = observeMixedClose(events) { AdResult.Failure(AdFailure.NoFill()) }
        assertNull(failed.second)
        assertEquals(0L, testScheduler.currentTime)
        val closed = observeMixedClose(events) { submitted ->
            submitted("missing")
            AdResult.Success(Unit)
        }
        assertEquals(AdResult.Success(Unit), closed.first)
        assertNull(closed.second)
        assertEquals(100L, testScheduler.currentTime)
        assertEquals(0, events.subscriptionCount.value)
    }

    @Test
    fun failureAfterImpressionIsNotASuccessfulClose() = runTest {
        val failure = AdFailure.from(AdErrorReason.SHOW_COMPLETION_TIMEOUT)
        val result = awaitFullscreenDisplay {
            it.onImpression(Money(0.02, "USD"))
            it.onError(failure)
            it.onClose()
            ShowResult.Submitted("failed")
        }
        assertEquals(AdResult.Failure(failure), result)
    }

    @Test
    fun cancellationReleasesSubmissionAndIgnoresLateClose() = runTest {
        val callback = CompletableDeferred<AdDisplayListener>()
        var releases = 0
        val waiting = async {
            awaitFullscreenDisplay {
                callback.complete(it)
                ShowResult.Submitted("cancelled") { releases++ }
            }
        }
        val listener = callback.await()
        waiting.cancelAndJoin()
        listener.onReward("cash", 1)
        listener.onClose()
        assertEquals(1, releases)
        assertTrue(waiting.isCancelled)
    }

    @Test fun walletRewardUsesTheSdkCallbackBeforeSuccessfulClose() = runTest {
        var rewards = 0
        val result = awaitFullscreenDisplay(onRewardEarned = { rewards++ }) { listener ->
            listener.onImpression(Money(0.001, "USD"))
            assertEquals(0, rewards)
            listener.onReward("coin", 10)
            listener.onClose()
            listener.onReward("late", 10)
            ShowResult.Submitted("wallet")
        }
        assertEquals(AdResult.Success(Unit), result)
        assertEquals(1, rewards)
        assertEquals(0L, testScheduler.currentTime)
    }

    @Test fun walletWaitsForFirstLateRewardAfterCloseAndIgnoresDuplicates() = runTest {
        var rewards = 0
        val callback = CompletableDeferred<AdDisplayListener>()
        val result = async {
            awaitFullscreenDisplay(onRewardEarned = { rewards++ }) {
                callback.complete(it)
                ShowResult.Submitted("late")
            }
        }
        val listener = callback.await()
        listener.onClose()
        delay(100)
        assertFalse(result.isCompleted)
        listener.onReward("coin", 1)
        listener.onReward("coin", 1)
        assertEquals(AdResult.Success(Unit), result.await())
        assertEquals(1, rewards)
        assertEquals(100L, testScheduler.currentTime)
    }

    @Test fun unrewardedCloseWaitsOnlyForWalletAndExpiresWithoutCredit() = runTest {
        lateinit var callback: AdDisplayListener
        val result = awaitFullscreenDisplay(onRewardEarned = { error("超时后不能发奖") }) {
            callback = it
            it.onClose()
            ShowResult.Submitted("expired")
        }
        // 关闭仍是成功展示，钱包凭证独立判断。
        assertEquals(AdResult.Success(Unit), result)
        assertEquals(2_000L, testScheduler.currentTime)
        callback.onReward("late", 1)
        awaitFullscreenDisplay {
            it.onClose()
            ShowResult.Submitted("ordinary")
        }
        assertEquals(2_000L, testScheduler.currentTime)
    }

    @Test fun rewardWithoutSuccessfulCloseCannotGrantOrDelayFailure() = runTest {
        val result = awaitFullscreenDisplay(onRewardEarned = { error("展示失败不能发奖") }) {
            it.onReward("coin", 1)
            it.onError(AdFailure.NoFill())
            it.onClose()
            ShowResult.Submitted("failed")
        }
        assertTrue(result is AdResult.Failure)
        assertEquals(0L, testScheduler.currentTime)
    }

    @Test fun cancelledRewardWaitReleasesOnlyItsOwnSession() = runTest {
        var releases = 0
        val callback = CompletableDeferred<AdDisplayListener>()
        val result = async {
            awaitFullscreenDisplay(onRewardEarned = { error("取消后不能发奖") }) {
                callback.complete(it)
                ShowResult.Submitted("cancelled") { releases++ }
            }
        }
        val listener = callback.await()
        listener.onClose()
        testScheduler.runCurrent()
        result.cancelAndJoin()
        listener.onReward("coin", 1)
        assertEquals(1, releases)
        assertTrue(result.isCancelled)
    }
}

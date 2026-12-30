package com.kineticafeel.shortdrama.ad

import com.remax.ads.AdFailure
import com.remax.ads.EventSink
import com.remax.ads.Money
import com.remax.ads.ShowResult
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 全屏原生由宿主承载，关闭、取消与追加插屏必须绑定到同一次展示。 */
class RemaxFullscreenNativeTest {
    private val signals = MutableSharedFlow<String>(extraBufferCapacity = 4)

    private suspend fun FullscreenNativeListener.awaitDismissal(followUp: suspend () -> Unit) =
        showAndAwait(signals, show = { ShowResult.Submitted("native") }, showInterstitial = followUp)

    @Test
    fun synchronousExposureBeforeShowReturnsStartsTimerWithoutWaitingForRevenue() = runTest {
        val listener = FullscreenNativeListener()
        val inventory = RemaxInventoryEvents(EventSink { _, _ -> }, this)
        val event = mapOf("callback" to "impression", "position" to AdPositions.EPISODE,
            "session_id" to "native", "disposed" to false)
        var shows = 0
        val result = async(start = CoroutineStart.UNDISPATCHED) {
            listener.showAndAwait(inventory.platformImpressions, show = {
                inventory.record("platform_callback", event)
                ShowResult.Submitted("native")
            }) { shows++ }
        }
        delay(799L)
        assertEquals(0, shows)
        delay(2L)
        assertEquals(1, shows)
        listener.onImpression(Money(0.02, "USD"))
        inventory.record("platform_callback", event)
        delay(1_000L)
        assertEquals(1, shows)
        listener.onClose()
        assertEquals(AdResult.Success(Unit), result.await())
    }

    @Test
    fun paidFirstOtherSessionsAndDisposedCandidatesCannotStartFollowUp() = runTest {
        val listener = FullscreenNativeListener()
        val inventory = RemaxInventoryEvents(EventSink { _, _ -> }, this)
        val event = mapOf("callback" to "impression", "position" to AdPositions.EPISODE,
            "session_id" to "native", "disposed" to false)
        var shows = 0
        val result = async(start = CoroutineStart.UNDISPATCHED) {
            listener.showAndAwait(inventory.platformImpressions, show = { ShowResult.Submitted("native") }) { shows++ }
        }
        listener.onImpression(Money(0.02, "USD"))
        inventory.record("platform_callback", event + ("disposed" to true))
        inventory.record("platform_callback", event + ("session_id" to "other"))
        inventory.record("platform_callback", event + ("callback" to "paid"))
        delay(1_000L)
        assertEquals(0, shows)
        inventory.record("platform_callback", event)
        delay(801L)
        assertEquals(1, shows)
        listener.onClose()
        result.await()
    }

    @Test
    fun rejectedSubmissionDoesNotKeepAnExposureObserver() = runTest {
        for (failure in listOf(ShowResult.NoInventory, ShowResult.Rejected(AdFailure.NoFill()))) {
            val result = FullscreenNativeListener().showAndAwait(signals, show = { failure }) { error("未提交") }
            assertTrue(result is AdResult.Failure)
            assertEquals(0, signals.subscriptionCount.value)
        }
    }

    @Test
    fun `one follow up starts 800 ms after impression and waits for native dismissal`() = runTest {
        val listener = FullscreenNativeListener()
        var shows = 0
        val result = async { listener.awaitDismissal { shows++ } }
        // 只提交不曝光不能开始倒计时，重复曝光也不能重启计时。
        delay(1_000L)
        assertEquals(0, shows)
        signals.emit("native")
        delay(799L)
        signals.emit("native")
        assertEquals(0, shows)
        delay(2L)
        assertEquals(1, shows)
        assertFalse(result.isCompleted)
        assertTrue(listener.closeByUser())
        assertFalse(listener.closeByUser())
        assertEquals(AdResult.Success(Unit), result.await())
    }

    @Test
    fun `platform dismissal prevents delayed interstitial and duplicate user close`() = runTest {
        val listener = FullscreenNativeListener()
        val result = async(start = CoroutineStart.UNDISPATCHED) { listener.awaitDismissal { error("提前关闭不能追加插屏") } }
        signals.emit("native")
        delay(500L)
        listener.onClose()
        assertFalse(listener.closeByUser())
        assertEquals(AdResult.Success(Unit), result.await())
    }

    @Test
    fun `closing a still empty container must not count as a displayed ad`() = runTest {
        val listener = FullscreenNativeListener()
        val result = async { listener.awaitDismissal { error("空容器不能追加插屏") } }
        assertFalse(listener.closeByUser())
        assertTrue(result.await() is AdResult.Failure)
    }

    @Test
    fun `closing a bound ad before delayed settlement still counts as displayed`() = runTest {
        val listener = FullscreenNativeListener()
        val result = async { listener.awaitDismissal { error("已关闭不能追加插屏") } }
        assertTrue(listener.closeByUser(adBound = true))
        assertEquals(AdResult.Success(Unit), result.await())
    }

    @Test
    fun `asynchronous failure terminates even without an impression`() = runTest {
        val listener = FullscreenNativeListener()
        val result = async { listener.awaitDismissal { error("失败不能追加插屏") } }
        listener.onError(AdFailure.NoFill())
        listener.onClose()
        assertTrue(result.await() is AdResult.Failure)
    }

    @Test
    fun `leaving during delay cancels follow up`() = runTest {
        val listener = FullscreenNativeListener()
        val result = async(start = CoroutineStart.UNDISPATCHED) { listener.awaitDismissal { error("离场后不能追加插屏") } }
        signals.emit("native")
        delay(500L)
        result.cancelAndJoin()
        assertTrue(result.isCancelled)
    }
}

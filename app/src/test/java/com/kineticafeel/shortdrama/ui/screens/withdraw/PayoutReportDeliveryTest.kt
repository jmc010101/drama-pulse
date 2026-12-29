package com.kineticafeel.shortdrama.ui.screens.withdraw

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PayoutReportDeliveryTest {

    private data class SentEvent(
        val type: PayoutEventType,
        val value: Double,
        val adType: String?,
        val languageTag: String? = null,
    )

    @Test
    fun events_areSerializedWithoutAdditionalDelay() = runTest {
        val startedAt = mutableListOf<Long>()
        val sent = mutableListOf<PayoutEventType>()
        val reporter = PayoutReportDelivery(
            scope = this,
            sendEvent = { type, _, _, _, _ ->
                startedAt += testScheduler.currentTime
                delay(100L) // 模拟请求耗时；下一个事件应紧接着发送。
                sent += type
            },
        )

        reporter.enqueue(PayoutEventType.CONTENT_COMPLETE, 0.0, null)
        reporter.enqueue(PayoutEventType.AD_COMPLETE, 0.01, "interstitial")
        advanceUntilIdle()

        assertEquals(listOf(PayoutEventType.CONTENT_COMPLETE, PayoutEventType.AD_COMPLETE), sent)
        assertEquals(listOf(0L, 100L), startedAt)
        assertEquals(200L, testScheduler.currentTime)
    }

    @Test
    fun failedEvent_isNotRetriedAndDoesNotDelayNextEvent() = runTest {
        val attempted = mutableListOf<PayoutEventType>()
        val reporter = PayoutReportDelivery(
            scope = this,
            sendEvent = { type, _, _, _, _ ->
                attempted += type
                if (type == PayoutEventType.CONTENT_COMPLETE) {
                    throw java.io.IOException("Network timeout")
                }
            },
        )

        reporter.enqueue(PayoutEventType.CONTENT_COMPLETE, 0.0, null)
        reporter.enqueue(PayoutEventType.AD_COMPLETE, 0.01, "rewarded")
        advanceUntilIdle()

        assertEquals(listOf(PayoutEventType.CONTENT_COMPLETE, PayoutEventType.AD_COMPLETE), attempted)
        assertEquals(0L, testScheduler.currentTime)
    }

    @Test
    fun rateLimitedReport_retriesWithBackoffAndKeepsLaterEventsQueued() = runTest {
        val attempts = mutableListOf<Pair<PayoutEventType, Long>>()
        val store = PayoutEventStore()
        val reporter = PayoutReportDelivery(
            scope = this,
            storeProvider = { store },
            nowMillis = { testScheduler.currentTime },
            retryJitterMillis = { 0L },
            sendEvent = { type, _, _, _, _ ->
                attempts += type to testScheduler.currentTime
                if (attempts.size <= 3) throw rateLimited()
            },
        )

        reporter.enqueue(PayoutEventType.CONTENT_COMPLETE, 0.0, null)
        reporter.enqueue(PayoutEventType.AD_COMPLETE, 0.012, "rewarded")
        advanceUntilIdle()

        assertEquals(listOf(0L, 60_000L, 180_000L, 420_000L, 420_000L), attempts.map { it.second })
        assertEquals(List(4) { PayoutEventType.CONTENT_COMPLETE } + PayoutEventType.AD_COMPLETE,
            attempts.map { it.first })
        assertNull(store.first())
    }

    @Test
    fun retryAfter_takesPrecedenceOverDefaultBackoff() = runTest {
        val times = mutableListOf<Long>()
        val reporter = PayoutReportDelivery(
            scope = this,
            nowMillis = { testScheduler.currentTime },
            sendEvent = { _, _, _, _, _ ->
                times += testScheduler.currentTime
                if (times.size == 1) throw rateLimited(retryAfterMillis = 1_200_000L)
            },
        )
        reporter.enqueue(PayoutEventType.CONTENT_COMPLETE, 0.0, null)
        advanceUntilIdle()
        assertEquals(listOf(0L, 1_200_000L), times)
    }

    @Test
    fun backoff_isCappedAtFifteenMinutes() = runTest {
        val times = mutableListOf<Long>()
        val reporter = PayoutReportDelivery(
            scope = this,
            nowMillis = { testScheduler.currentTime },
            retryJitterMillis = { 0L },
            sendEvent = { _, _, _, _, _ ->
                times += testScheduler.currentTime
                if (times.size <= 6) throw rateLimited()
            },
        )
        reporter.enqueue(PayoutEventType.CONTENT_COMPLETE, 0.0, null)
        advanceUntilIdle()
        assertEquals(listOf(60_000L, 120_000L, 240_000L, 480_000L, 900_000L, 900_000L),
            times.zipWithNext { a, b -> b - a })
    }

    @Test
    fun queuedEvents_restoreAfterRestartAndHonorRetryTime() = runTest {
        var saved: String? = null
        fun store() = PayoutEventStore(read = { saved }, write = { saved = it })
        val firstScope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val reporter = PayoutReportDelivery(
            scope = firstScope,
            storeProvider = { store() },
            nowMillis = { testScheduler.currentTime },
            retryJitterMillis = { 0L },
            sendEvent = { _, _, _, _, _ -> throw rateLimited() },
        )
        reporter.enqueue(PayoutEventType.CONTENT_COMPLETE, 0.0, null, "en")
        reporter.enqueue(PayoutEventType.AD_COMPLETE, 0.012, "rewarded", "pt-BR")
        runCurrent()
        firstScope.cancel()
        runCurrent()

        val restoredStore = store()
        val sent = mutableListOf<SentEvent>()
        PayoutReportDelivery(
            scope = this,
            storeProvider = { restoredStore },
            nowMillis = { testScheduler.currentTime },
            sendEvent = { type, value, adType, languageTag, _ -> sent += SentEvent(type, value, adType, languageTag) },
        )
        advanceTimeBy(59_999L)
        runCurrent()
        assertTrue(sent.isEmpty())
        advanceUntilIdle()
        assertEquals(60_000L, testScheduler.currentTime)
        assertEquals(listOf(
            SentEvent(PayoutEventType.CONTENT_COMPLETE, 0.0, null, "en"),
            SentEvent(PayoutEventType.AD_COMPLETE, 0.012, "rewarded", "pt-BR"),
        ), sent)
        assertNull(restoredStore.first())
    }

    @Test
    fun restart_doesNotReplayUnconfirmedInFlightEvent() = runTest {
        var saved: String? = null
        val store = PayoutEventStore(write = { saved = it })
        store.add(PendingPayoutEvent(PayoutEventType.CONTENT_COMPLETE, 0.0, null, inFlight = true))
        store.add(PendingPayoutEvent(PayoutEventType.AD_COMPLETE, 0.012, "rewarded"))
        val sent = mutableListOf<PayoutEventType>()
        PayoutReportDelivery(
            scope = this,
            storeProvider = { PayoutEventStore(read = { saved }) },
            sendEvent = { type, _, _, _, _ -> sent += type },
        )
        advanceUntilIdle()
        assertEquals(listOf(PayoutEventType.AD_COMPLETE), sent)
    }

    @Test
    fun explicitAdMarketSurvivesQueueRestart() = runTest {
        var saved: String? = null
        PayoutEventStore(write = { saved = it }).add(
            PendingPayoutEvent(PayoutEventType.AD_COMPLETE, 0.005, "interactive_ad", languageTag = "pt-BR", marketKey = "id"),
        )
        val sent = mutableListOf<Pair<String?, String?>>()
        PayoutReportDelivery(
            scope = this,
            storeProvider = { PayoutEventStore(read = { saved }) },
            sendEvent = { _, _, _, language, market -> sent += language to market },
        )
        advanceUntilIdle()
        assertEquals(listOf("pt-BR" to "id"), sent)
    }

    @Test
    fun committedOkSpinPayoutIsDeliveredOnceWhenQueueIsSignalled() = runTest {
        val committed = PayoutEventStore()
        val sent = mutableListOf<Triple<Double, String?, String?>>()
        val delivery = PayoutReportDelivery(
            scope = this,
            transactionQueueProvider = { committed },
            sendEvent = { _, value, _, language, market -> sent += Triple(value, language, market) },
        )
        runCurrent()

        committed.add(PendingPayoutEvent(PayoutEventType.AD_COMPLETE, 0.00725, "interactive_ad",
            id = "interactive_ad:round-1", languageTag = "id", marketKey = "id"))
        delivery.resumePending()
        delivery.resumePending()
        advanceUntilIdle()

        assertEquals(listOf(Triple(0.00725, "id", "id")), sent)
        assertNull(committed.first())
    }

    @Test
    fun restoredOkSpinQueueSkipsUnconfirmedRequestsAndRespectsRetryTime() = runTest {
        var saved: String? = null
        val committed = PayoutEventStore(write = { saved = it })
        committed.add(PendingPayoutEvent(PayoutEventType.AD_COMPLETE, 0.005, "interactive_ad",
            id = "interactive_ad:interrupted", inFlight = true))
        committed.add(PendingPayoutEvent(PayoutEventType.AD_COMPLETE, 0.009, "interactive_ad",
            id = "interactive_ad:rate-limited", retryCount = 1, nextAttemptAtMillis = 23_000))
        val sent = mutableListOf<Pair<Long, Double>>()
        val restored = PayoutEventStore(read = { saved }, write = { saved = it })
        PayoutReportDelivery(
            scope = this,
            transactionQueueProvider = { restored },
            nowMillis = { testScheduler.currentTime },
            sendEvent = { _, value, _, _, _ -> sent += testScheduler.currentTime to value },
        )
        advanceUntilIdle()

        assertEquals(listOf(23_000L to 0.009), sent)
        assertNull(restored.first())
    }

    @Test
    fun non429ServiceError_isNotRetried() = runTest {
        var attempts = 0
        val reporter = PayoutReportDelivery(
            scope = this,
            sendEvent = { _, _, _, _, _ ->
                attempts++
                throw PayoutServiceException(200, 2, "invalid", "Invalid parameter")
            },
        )
        reporter.enqueue(PayoutEventType.CONTENT_COMPLETE, 0.0, null)
        advanceUntilIdle()
        assertEquals(1, attempts)
        assertEquals(0L, testScheduler.currentTime)
    }

    @Test
    fun storageInitializationFailure_doesNotEscapeToBusinessCallerOrSendRequest() = runTest {
        var attempts = 0
        val delivery = PayoutReportDelivery(
            scope = this,
            storeProvider = { throw java.io.IOException("Storage unavailable") },
            sendEvent = { _, _, _, _, _ -> attempts++ },
        )
        delivery.enqueue(PayoutEventType.CONTENT_COMPLETE, 0.0, null)
        advanceUntilIdle()
        assertEquals(0, attempts)
    }

    private fun rateLimited(retryAfterMillis: Long? = null) = PayoutServiceException(
        httpCode = 429,
        result = null,
        serverMessage = "rate limited",
        message = "Payout HTTP 429",
        retryAfterMillis = retryAfterMillis,
    )
}

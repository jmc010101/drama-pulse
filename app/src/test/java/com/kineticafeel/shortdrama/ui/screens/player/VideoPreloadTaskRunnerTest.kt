package com.kineticafeel.shortdrama.ui.screens.player

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.*
import org.junit.Test

class VideoPreloadTaskRunnerTest {
    private val client = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).build()
    private fun CountDownLatch.awaitOrFail() = assertTrue("Worker timed out", await(5, TimeUnit.SECONDS))

    @Test fun cancellationBeforeCallRegistrationCancelsNewCallsToo() {
        val calls = PreloadCallFactory(client)
        calls.cancel()
        assertTrue(calls.newCall(Request.Builder().url("https://example.com").build()).isCanceled())
    }

    @Test fun cancelsRequestWaitingForResponseHeaders() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val runner = VideoPreloadTaskRunner(client)
            val session = Any()
            val interrupted = AtomicBoolean()
            val task = launch(start = CoroutineStart.UNDISPATCHED) {
                runner.run(session, "a", 0) { calls ->
                    try {
                        calls.newCall(Request.Builder().url(server.url("/video")).build()).execute().close()
                    } catch (_: IOException) { interrupted.set(true) }
                }
            }
            assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
            withTimeout(5_000) { runner.handoff(session, "a") }
            task.join()
            assertTrue(interrupted.get())
        }
    }

    @Test fun coroutineCancellationAbortsBlockedBodyRead() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("abcdef").throttleBody(1, 1, TimeUnit.SECONDS))
            val runner = VideoPreloadTaskRunner(client)
            val session = Any()
            val firstByte = CountDownLatch(1)
            val closed = CountDownLatch(1)
            val aborted = AtomicBoolean()
            val task = launch(start = CoroutineStart.UNDISPATCHED) {
                runner.run(session, "a", 0) { calls ->
                    try {
                        calls.newCall(Request.Builder().url(server.url("/video")).build()).execute().use { response ->
                            val stream = response.body!!.byteStream()
                            assertEquals('a'.code, stream.read())
                            firstByte.countDown()
                            stream.read()
                        }
                    } catch (_: IOException) {
                        aborted.set(true)
                    } finally { closed.countDown() }
                }
            }
            firstByte.awaitOrFail()
            task.cancelAndJoin()
            closed.awaitOrFail()
            assertTrue(aborted.get())
            withTimeout(5_000) { runner.handoff(session, "a") }
        }
    }

    @Test fun cancelledWorkerKeepsSlotAndHandoffWaitsForCleanup() = runBlocking {
        val runner = VideoPreloadTaskRunner(client, concurrency = 1)
        val owner = Any()
        val started = CountDownLatch(1)
        val finishCleanup = CountDownLatch(1)
        val secondStarted = CountDownLatch(1)
        val task = launch(start = CoroutineStart.UNDISPATCHED) {
            runner.run(owner, "a", 0) {
                started.countDown()
                finishCleanup.awaitOrFail()
            }
        }
        started.awaitOrFail()
        task.cancelAndJoin()
        val handoff = async(start = CoroutineStart.UNDISPATCHED) { runner.handoff(owner, "a") }
        val second = launch(start = CoroutineStart.UNDISPATCHED) {
            runner.run(Any(), "b", 1) { secondStarted.countDown() }
        }
        try {
            assertFalse(handoff.isCompleted)
            assertFalse(secondStarted.await(100, TimeUnit.MILLISECONDS))
        } finally { finishCleanup.countDown() }
        withTimeout(5_000) { handoff.await(); second.join() }
        assertEquals(0, secondStarted.count)
    }

    @Test fun handoffOfQueuedTaskDoesNotWaitForUnrelatedDownload() = runBlocking {
        val runner = VideoPreloadTaskRunner(client, concurrency = 1)
        val started = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val owner = Any()
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            runner.run(Any(), "playing-other", 1) { started.countDown(); finish.awaitOrFail() }
        }
        started.awaitOrFail()
        val executed = AtomicBoolean()
        val queued = launch(start = CoroutineStart.UNDISPATCHED) {
            runner.run(owner, "queued", 0) { executed.set(true) }
        }
        try {
            withTimeout(1_000) { runner.handoff(owner, "queued"); queued.join() }
            assertFalse(executed.get())
        } finally { finish.countDown() }
        first.join()
    }

    @Test fun sameUrlIsDeduplicatedAcrossScreens() = runBlocking {
        val runner = VideoPreloadTaskRunner(client)
        val firstStarted = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val executions = AtomicInteger()
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            runner.run(Any(), "same", 0) { executions.incrementAndGet(); firstStarted.countDown(); finish.awaitOrFail() }
        }
        firstStarted.awaitOrFail()
        try { runner.run(Any(), "same", 1) { executions.incrementAndGet() } }
        finally { finish.countDown() }
        first.join()
        assertEquals(1, executions.get())
    }

    @Test fun playerPreemptsLowerPriorityButWaitsForItsWorkerToExit() = runBlocking {
        val runner = VideoPreloadTaskRunner(client, concurrency = 1)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        lateinit var lowerCalls: PreloadCallFactory
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            runner.run(Any(), "feed", 0) { calls -> lowerCalls = calls; started.countDown(); release.awaitOrFail() }
        }
        started.awaitOrFail()
        val second = launch(start = CoroutineStart.UNDISPATCHED) { runner.run(Any(), "next", 1) {} }
        try { assertTrue(lowerCalls.cancelled) } finally { release.countDown() }
        withTimeout(5_000) { first.join(); second.join() }
    }

    @Test fun sessionCancellationDoesNotCancelAnotherScreen() = runBlocking {
        val runner = VideoPreloadTaskRunner(client)
        val a = Any()
        val started = CountDownLatch(2)
        val finish = CountDownLatch(1)
        lateinit var callsA: PreloadCallFactory
        lateinit var callsB: PreloadCallFactory
        val first = launch(start = CoroutineStart.UNDISPATCHED) {
            runner.run(a, "a", 0) { callsA = it; started.countDown(); finish.awaitOrFail() }
        }
        val second = launch(start = CoroutineStart.UNDISPATCHED) {
            runner.run(Any(), "b", 0) { callsB = it; started.countDown(); finish.awaitOrFail() }
        }
        started.awaitOrFail()
        try {
            runner.cancel(a)
            assertTrue(callsA.cancelled)
            assertFalse(callsB.cancelled)
        } finally { finish.countDown() }
        withTimeout(5_000) { first.join(); second.join() }
    }
}

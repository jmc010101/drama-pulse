package com.kineticafeel.shortdrama.ui.screens.player

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Request
import java.util.concurrent.PriorityBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

internal enum class VideoPreloadOwner(val priority: Int) { FOR_YOU(0), PLAYER(1) }

/** Cancellation only touches OkHttp calls. DataSource open/read/close stay on one worker. */
internal class PreloadCallFactory(private val delegate: Call.Factory) : Call.Factory {
    private val lock = Any()
    private val calls = mutableListOf<Call>()
    @Volatile var cancelled = false
        private set
    @Volatile var cancelledAtNanos: Long? = null
        private set

    override fun newCall(request: Request): Call = synchronized(lock) {
        delegate.newCall(request).also {
            if (cancelled) it.cancel() else calls += it
        }
    }

    fun cancel() = synchronized(lock) {
        if (!cancelled) {
            cancelled = true
            cancelledAtNanos = System.nanoTime()
            calls.forEach { it.cancel() }
            calls.clear()
        }
    }
}

/** The executor bounds actual workers, including cancelled tasks still unwinding their IO. */
internal class VideoPreloadTaskRunner(private val callFactory: Call.Factory, concurrency: Int = 2) {
    private val lock = Any()
    private val tasks = mutableListOf<Task>()
    private var sequence = 0L
    private val executor = ThreadPoolExecutor(
        concurrency, concurrency, 0, TimeUnit.MILLISECONDS, PriorityBlockingQueue<Runnable>(),
        { runnable -> Thread(runnable, "video-preload").apply { isDaemon = true } },
    )

    private class Task(
        val session: Any,
        val key: String,
        val priority: Int,
        val sequence: Long,
        val calls: PreloadCallFactory,
        val work: (Task) -> Unit,
    ) : Runnable, Comparable<Task> {
        val done = CompletableDeferred<Unit>()
        @Volatile var running = false
        override fun compareTo(other: Task): Int =
            compareValues(other.priority, priority).takeIf { it != 0 }
                ?: compareValues(sequence, other.sequence)
        override fun run() { running = true; work(this) }
    }

    suspend fun run(session: Any, key: String, priority: Int, block: (PreloadCallFactory) -> Unit) {
        suspendCancellableCoroutine<Unit> { continuation ->
            val task = synchronized(lock) {
                if (tasks.any { it.key == key && !it.calls.cancelled }) {
                    null
                } else {
                    Task(session, key, priority, ++sequence, PreloadCallFactory(callFactory)) { current ->
                        val result = runCatching {
                            if (!current.calls.cancelled) block(current.calls)
                        }
                        synchronized(lock) { tasks.remove(current) }
                        current.done.complete(Unit)
                        continuation.resumeWith(result)
                    }.also { next ->
                        if (tasks.count { it.running } >= executor.corePoolSize) {
                            tasks.filter { it.running && !it.calls.cancelled && it.priority < priority }
                                .minByOrNull { it.priority }?.calls?.cancel()
                        }
                        tasks += next
                        executor.execute(next)
                    }
                }
            }
            if (task == null) {
                continuation.resume(Unit)
            } else {
                continuation.invokeOnCancellation { cancelTasks(listOf(task)) }
            }
        }
    }

    private fun cancelTasks(pending: List<Task>) {
        pending.forEach { task ->
            task.calls.cancel()
            // A queued task owns no IO resources. Complete it immediately instead of making a
            // playback handoff wait behind unrelated downloads. Removed tasks cannot run twice.
            if (executor.remove(task)) task.run()
        }
    }

    fun cancel(session: Any? = null) {
        val pending = synchronized(lock) { tasks.filter { session == null || it.session === session } }
        cancelTasks(pending)
    }

    suspend fun handoff(session: Any, key: String) {
        val pending = synchronized(lock) { tasks.filter { it.session === session || it.key == key } }
        cancelTasks(pending)
        pending.forEach { it.done.await() }
    }
}

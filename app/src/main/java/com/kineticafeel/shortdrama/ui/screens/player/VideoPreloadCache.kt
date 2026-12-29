package com.kineticafeel.shortdrama.ui.screens.player

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.util.IdentityHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** Shared byte cache; speculative work yields whenever another writer owns the requested range. */
@OptIn(UnstableApi::class)
internal object VideoPreloadCache {
    private const val MAX_CACHE_BYTES = 160L * 1024 * 1024
    private const val VIDEO_USER_AGENT = "CashDrama/1.0"
    private val lock = Any()
    private val cacheLock = Any()
    private var simpleCache: SimpleCache? = null
    private val sessions = mutableSetOf<Session>()
    private val ledger = PreloadRangeLedger()
    private val upstreamClient by lazy {
        OkHttpClient.Builder().retryOnConnectionFailure(true)
            .connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    }
    // Call cancellation also covers connection establishment and blocked response-body reads.
    private val runner by lazy { VideoPreloadTaskRunner(upstreamClient) }

    fun session(context: Context, owner: VideoPreloadOwner): Session =
        Session(context.applicationContext, owner).also { synchronized(lock) { sessions += it } }

    private fun cache(context: Context): SimpleCache = synchronized(cacheLock) {
        simpleCache ?: SimpleCache(
            File(context.cacheDir, "video-preload-cache"),
            LeastRecentlyUsedCacheEvictor(MAX_CACHE_BYTES), StandaloneDatabaseProvider(context),
        ).also { simpleCache = it }
    }

    internal class Session internal constructor(private val context: Context, val owner: VideoPreloadOwner) {
        // Access these fields under the shared lock; session identity separates overlapping screens.
        private var currentUrl = ""
        private var visible = false
        private var safeToPreload = false
        private var released = false
        private var retryUrl = ""
        private var retryCount = 0
        private var retryAfterNanos = 0L
        private var requestedAt = 0L
        private var renderedFrame = false
        private var rebufferAt = 0L
        private var rebufferMs = 0L
        private val cacheBytes = AtomicLong()
        private val networkBytes = AtomicLong()
        private val preloadUsedBytes = AtomicLong()

        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_BUFFERING) {
                    val needsBandwidth = synchronized(lock) { safeToPreload = false; visible }
                    if (needsBandwidth) runner.cancel()
                } else finishRebuffer()
            }
            override fun onRenderedFirstFrame() {
                if (!renderedFrame && requestedAt > 0) {
                    report("first_frame", mapOf("duration_ms" to SystemClock.elapsedRealtime() - requestedAt))
                }
                renderedFrame = true
            }
            override fun onEvents(player: Player, events: Player.Events) {
                if (renderedFrame && player.playWhenReady && player.playbackState == Player.STATE_BUFFERING) {
                    if (rebufferAt == 0L) rebufferAt = SystemClock.elapsedRealtime()
                } else finishRebuffer()
            }
        }

        private fun finishRebuffer() {
            if (rebufferAt != 0L) {
                rebufferMs += SystemClock.elapsedRealtime() - rebufferAt
                rebufferAt = 0L
            }
        }

        fun mediaSourceFactory(): MediaSource.Factory = DefaultMediaSourceFactory(DataSource.Factory {
            val upstream = OkHttpDataSource.Factory(upstreamClient).setUserAgent(VIDEO_USER_AGENT)
            val source = try {
                CacheDataSource.Factory().setCache(cache(context))
                    .setUpstreamDataSourceFactory(upstream)
                    .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR).createDataSource()
            } catch (error: Exception) {
                report("cache_unavailable", mapOf("outcome" to error.javaClass.simpleName))
                upstream.createDataSource()
            }
            source.apply { addTransferListener(transferListener) }
        })

        private val transferListener = object : TransferListener {
            private val positions = IdentityHashMap<DataSource, Long>()
            override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
            override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
                synchronized(positions) { positions[source] = dataSpec.position }
            }
            override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
                synchronized(positions) {
                    val position = positions[source] ?: dataSpec.position
                    positions[source] = position + bytesTransferred
                    if (isNetwork) networkBytes.addAndGet(bytesTransferred.toLong()) else {
                        cacheBytes.addAndGet(bytesTransferred.toLong())
                        // Cached FileDataSource specs retain the original cache key but use a file URI.
                        val key = dataSpec.key ?: return
                        // File offsets are relative to each cache span; uriPositionOffset restores resource offsets.
                        preloadUsedBytes.addAndGet(ledger.consume(key, position + dataSpec.uriPositionOffset, bytesTransferred.toLong()))
                    }
                }
            }
            override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) {
                synchronized(positions) { positions.remove(source) }
            }
        }

        /** Reserve the resource before awaiting writers, preventing a new preload racing the handoff. */
        suspend fun preparePlayback(url: String) {
            finishRebuffer()
            requestedAt = SystemClock.elapsedRealtime()
            renderedFrame = false
            synchronized(lock) { currentUrl = url; safeToPreload = false }
            if (synchronized(lock) { visible }) runner.cancel() else runner.cancel(this)
            runner.handoff(this, url)
        }

        fun updateHealth(visible: Boolean, safe: Boolean) {
            val mustYield = synchronized(lock) {
                this.visible = visible
                safeToPreload = safe
                !visible || !safe
            }
            if (mustYield) {
                if (visible) runner.cancel() else runner.cancel(this)
            }
        }

        private fun canPreload(url: String): Boolean = synchronized(lock) {
            !released && visible && safeToPreload &&
                (retryUrl != url || System.nanoTime() >= retryAfterNanos) &&
                sessions.none { it.currentUrl == url || (it.visible && !it.safeToPreload) }
        }

        suspend fun preload(url: String, byteCount: Long) {
            if (url.isBlank() || byteCount <= 0 || !canPreload(url)) return
            // Cache initialization and cache-index queries are always off the UI thread.
            val videoCache = try {
                withContext(Dispatchers.IO) { cache(context) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                backoff(url)
                report("cache_unavailable", mapOf("outcome" to error.javaClass.simpleName))
                return
            }
            runner.run(this, url, owner.priority) { calls ->
                if (!canPreload(url)) return@run
                val started = System.nanoTime()
                var downloaded = 0L
                var committed = 0L
                var skipped = 0L
                var outcome = "complete"
                try {
                    val knownLength = ContentMetadata.getContentLength(videoCache.getContentMetadata(url))
                    var target = if (knownLength == C.LENGTH_UNSET.toLong()) byteCount else minOf(byteCount, knownLength)
                    var position = 0L
                    val buffer = ByteArray(64 * 1024)
                    while (position < target && !calls.cancelled && canPreload(url)) {
                        val cached = videoCache.getCachedLength(url, position, target - position)
                        if (cached > 0) {
                            skipped += cached
                            position += cached
                            continue
                        }
                        val chunkLimit = if (position < VideoPreloadPolicy.INITIAL_BYTES) {
                            VideoPreloadPolicy.INITIAL_BYTES - position
                        } else VideoPreloadPolicy.CHUNK_BYTES
                        val requestedLength = minOf(-cached, target - position, chunkLimit)
                        val span = videoCache.startReadWriteNonBlocking(url, position, requestedLength)
                        if (span == null) { outcome = "writer_busy"; break }
                        if (span.isCached) continue
                        val length = if (span.isOpenEnded) requestedLength else minOf(requestedLength, span.length)
                        val dataSource = OkHttpDataSource.Factory(calls).setUserAgent(VIDEO_USER_AGENT).createDataSource()
                        dataSource.addTransferListener(object : TransferListener {
                            override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
                            override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
                            override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
                            override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
                                if (isNetwork) downloaded += bytesTransferred
                            }
                        })
                        val sink = CacheDataSink.Factory().setCache(videoCache).createDataSink()
                        val spec = DataSpec.Builder().setUri(url).setKey(url).setPosition(position).setLength(length).build()
                        var read = 0L
                        try {
                            dataSource.open(spec)
                            sink.open(spec)
                            // The response's total length avoids repeated EOF/range probes for short videos.
                            val contentRange = dataSource.responseHeaders.entries
                                .firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }?.value?.firstOrNull()
                            val totalLength = contentRange?.substringAfterLast('/')?.toLongOrNull()
                                ?: if (dataSource.responseCode == 200) dataSource.responseHeaders.entries
                                    .firstOrNull { it.key.equals("Content-Length", ignoreCase = true) }
                                    ?.value?.firstOrNull()?.toLongOrNull() else null
                            totalLength?.takeIf { it >= 0 }?.let { total ->
                                videoCache.applyContentMetadataMutations(url, ContentMetadataMutations().apply {
                                    ContentMetadataMutations.setContentLength(this, total)
                                })
                            }
                            while (read < length && !calls.cancelled && canPreload(url)) {
                                val count = dataSource.read(buffer, 0, minOf(buffer.size.toLong(), length - read).toInt())
                                if (count == C.RESULT_END_OF_INPUT) {
                                    videoCache.applyContentMetadataMutations(url, ContentMetadataMutations().apply {
                                        ContentMetadataMutations.setContentLength(this, position + read)
                                    })
                                    break
                                }
                                sink.write(buffer, 0, count)
                                read += count
                            }
                        } finally {
                            try {
                                // Commit partial chunks on cancellation, on this worker only.
                                sink.close()
                                ledger.add(url, position, read)
                                committed += read
                            } finally {
                                try { dataSource.close() } finally { videoCache.releaseHoleSpan(span) }
                            }
                        }
                        position += read
                        val total = ContentMetadata.getContentLength(videoCache.getContentMetadata(url))
                        if (total >= 0) target = minOf(target, total)
                        if (read < length) break
                    }
                    if (calls.cancelled || !canPreload(url)) outcome = "cancelled"
                    if (outcome == "complete") synchronized(lock) { retryCount = 0; retryAfterNanos = 0 }
                } catch (error: Exception) {
                    outcome = if (calls.cancelled) "cancelled" else error.javaClass.simpleName
                    if (!calls.cancelled) backoff(url)
                } finally {
                    // Fully cached probes are silent; they perform no disk reads or network transfers.
                    if (downloaded > 0 || outcome != "complete") report("preload", mapOf(
                        "outcome" to outcome, "downloaded_bytes" to downloaded, "cached_write_bytes" to committed,
                        "cached_skip_bytes" to skipped,
                        "target_bytes" to byteCount, "duration_ms" to (System.nanoTime() - started) / 1_000_000,
                        "cancel_ms" to (calls.cancelledAtNanos?.let { (System.nanoTime() - it) / 1_000_000 } ?: 0L),
                    ))
                }
            }
        }

        private fun backoff(url: String) = synchronized(lock) {
            retryCount = if (retryUrl == url) (retryCount + 1).coerceAtMost(5) else 1
            retryUrl = url
            retryAfterNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(1L shl retryCount)
        }

        fun release() {
            synchronized(lock) {
                if (released) return
                released = true
                sessions.remove(this)
            }
            runner.cancel(this)
            finishRebuffer()
            report("session", mapOf(
                "cache_bytes" to cacheBytes.get(), "network_bytes" to networkBytes.get(),
                "preload_used_bytes" to preloadUsedBytes.get(), "rebuffer_ms" to rebufferMs,
            ))
        }

        private fun report(kind: String, values: Map<String, Any>) {
            ReelPerksAnalytics.videoCachePerformance(values + mapOf("kind" to kind, "surface" to owner.name.lowercase()))
        }
    }
}

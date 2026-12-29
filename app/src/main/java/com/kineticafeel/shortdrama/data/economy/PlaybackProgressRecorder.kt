package com.kineticafeel.shortdrama.data.economy

import android.content.Context
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.data.PlaybackRepository
import com.kineticafeel.shortdrama.data.net.DramaIdentity
import com.kineticafeel.shortdrama.i18n.currentAppLanguage
import com.kineticafeel.shortdrama.ui.screens.withdraw.PayoutEventReporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.corekit.core.log.CoreLogger

/** 两个播放器按发生顺序提交证据，切页不会取消已经收到的片尾样本。 */
internal class PlaybackProgressRecorder private constructor(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val database = EconomyDatabase.get(context)
    private val playback = PlaybackRepository.create(context)
    private val tasks = TaskProgressRepository.get(context)
    private val pool = CashPoolRepository.get(context)
    private val ring = RewardCenter.get(context)
    private val payout by lazy { PayoutEventReporter.get(context) }
    private val observations = Channel<Pair<Session, EpisodePlaybackObservation>>(Channel.UNLIMITED)

    init {
        scope.launch {
            for ((session, observation) in observations) {
                try {
                    val previouslyCredited = playback.wasCreditedBeforeWatchTimeChange(session.dramaId, session.episodeIndex)
                    val complete = tasks.recordEpisodePlayback(session.dramaId, session.episodeIndex, observation,
                        session.market.key, context.currentAppLanguage().tag, previouslyCredited)
                    if (complete) {
                        payout.resumePending()
                        // 满环与完播落在同一份样本时，弹窗先看见完播集数。
                        withContext(Dispatchers.Main.immediate) { session.onContentCompleted() }
                    }
                    observation.slice?.let { ring.addRingProgress(it.elapsedMillis, session.ringDurationMillis) }
                    if (session.cashPoolEnabled) {
                        pool.recordPlayback(session.market, session.dramaId, session.episodeIndex,
                            session.totalEpisodes, observation)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    CoreLogger.w("PlaybackProgressRecorder: unable to persist episode=${session.episodeIndex}", error)
                }
            }
        }
        scope.launch { deliverPlaybackAnalytics(database.economyDao(), DramaIdentity::current) }
    }

    /** 从主线程提交不可变的播放快照。后续存储和投递与页面生命周期独立。 */
    fun submit(session: Session, observation: EpisodePlaybackObservation) {
        observations.trySend(session to observation)
    }

    data class Session(
        val dramaId: String,
        val episodeIndex: Int,
        val totalEpisodes: Int,
        val market: AppMarket,
        val ringDurationMillis: Long,
        val cashPoolEnabled: Boolean,
        val onContentCompleted: () -> Unit,
    )

    companion object {
        @Volatile private var instance: PlaybackProgressRecorder? = null

        fun get(context: Context): PlaybackProgressRecorder = instance ?: synchronized(this) {
            instance ?: PlaybackProgressRecorder(context.applicationContext).also { instance = it }
        }
    }
}

internal suspend fun deliverPlaybackAnalytics(dao: EconomyDao, currentId: () -> String?) {
    while (true) {
        val reports = retryPlaybackStorage { dao.observePendingPlaybackAnalytics().first { it.isNotEmpty() } }
        val installationId = currentId()
        if (installationId == null) {
            delay(5_000)
            continue
        }
        var retry = false
        for (report in reports) {
            val pending = try {
                ReelPerksAnalytics.reportPlayback(report, installationId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                CoreLogger.w("PlaybackProgressRecorder: unable to report ${report.eventName}", error)
                retry = true
                continue
            }
            if (pending != report) retryPlaybackStorage {
                dao.updatePlaybackAnalytics(report.id, pending.thinkingPending, pending.firebasePending)
            }
            if (pending.thinkingPending || pending.firebasePending) {
                retry = true
            } else {
                retryPlaybackStorage { dao.deleteHandledPlaybackReport(report.id) }
            }
        }
        // 一端尚未就绪时，先让另一端收完本批事件，再重新读取待发记录。
        if (retry) delay(5_000)
    }
}

/** 数据库重试不重复调用已经接收事件的 SDK。 */
private suspend fun <T> retryPlaybackStorage(block: suspend () -> T): T {
    while (true) {
        try {
            return block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            CoreLogger.w("PlaybackProgressRecorder: unable to access analytics outbox", error)
            delay(5_000)
        }
    }
}

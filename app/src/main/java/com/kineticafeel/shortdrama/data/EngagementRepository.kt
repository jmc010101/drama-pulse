package com.kineticafeel.shortdrama.data

import android.content.Context
import androidx.room.withTransaction
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.data.db.AppDatabase
import com.kineticafeel.shortdrama.data.db.DramaStateEntity
import com.kineticafeel.shortdrama.data.db.EngagementDao
import com.kineticafeel.shortdrama.data.db.EngagementEntity
import com.kineticafeel.shortdrama.data.db.PendingFavoriteRemoval
import com.kineticafeel.shortdrama.data.db.PendingFavoriteRemovalDao
import com.kineticafeel.shortdrama.data.net.DramaApi
import com.kineticafeel.shortdrama.data.net.DramaIdentity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import net.corekit.core.log.CoreLogger

/** Local UI state and a durable, last-intent-wins outbox for idempotent favorite/like requests. */
class EngagementRepository internal constructor(
    private val dao: EngagementDao,
    private val api: DramaApi,
    private val transaction: suspend (suspend () -> Unit) -> Unit,
    private val saveLocal: suspend (Drama, Boolean?, Boolean) -> Unit,
    private val loadLegacyLike: suspend (String) -> Boolean,
    private val removals: PendingFavoriteRemovalDao,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val deliveryLock = Mutex()

    fun observeFavorite(dramaId: String) = dao.observe(favoriteKey(dramaId))
    fun observeLike(dramaId: String, index: Int) = dao.observe(likeKey(dramaId, index))

    /** Only fresh network reads enter here; disk previews never overwrite interaction state. */
    suspend fun acceptRemote(drama: Drama, episodes: List<Episode> = emptyList()) {
        transaction {
            mergeRemote(favoriteKey(drama.id), drama.id, 0, null, drama.favoriteCount, drama.isFavorited)
            (episodes + listOfNotNull(drama.firstEpisode)).distinctBy { it.index }.forEach {
                mergeRemote(likeKey(drama.id, it.index), drama.id, it.index, it.id, it.likeCount, it.isLiked)
            }
        }
    }

    private suspend fun mergeRemote(key: String, dramaId: String, index: Int, episodeId: String?, count: Long?, selected: Boolean?) {
        if (count == null && selected == null && episodeId == null) return
        val old = dao.get(key)
        val incoming = EngagementEntity(key, dramaId, index, episodeId, selected ?: false, count)
        dao.put(mergeEngagementSnapshot(old, incoming, now()))
    }

    /** Toggle inside the transaction, so rapid taps don't reuse stale Compose state. */
    suspend fun toggleFavorite(drama: Drama, fallbackSelected: Boolean) = toggle(drama, null, fallbackSelected)
    suspend fun toggleLike(drama: Drama, episode: Episode, fallbackSelected: Boolean) = toggle(drama, episode, fallbackSelected)

    /** Explicit state change, used only when a queued removal actually expires. */
    suspend fun setFavorite(drama: Drama, selected: Boolean) {
        transaction {
            removals.delete(drama.id)
            writeFavorite(drama, selected)
        }
        wake.trySend(Unit)
    }

    private suspend fun writeFavorite(drama: Drama, selected: Boolean) {
        val key = favoriteKey(drama.id)
        val old = dao.get(key) ?: EngagementEntity(
            key, drama.id, 0, selected = drama.isFavorited ?: !selected, count = drama.favoriteCount,
        )
        dao.put(if (old.selected == selected) old.copy(localChoice = true) else old.copy(
            selected = selected,
            count = old.count?.let { (it + if (selected) 1 else -1).coerceAtLeast(0) },
            pending = true, localChoice = true, revision = old.revision + 1, changedAt = now(),
        ))
        saveLocal(drama, selected, false)
    }

    fun observePendingFavoriteRemovals() = removals.observeAll()

    suspend fun queueFavoriteRemoval(drama: Drama) {
        transaction {
            removals.insert(PendingFavoriteRemoval(
                drama.id, drama.title, drama.cover, drama.episodes, now() + FAVORITE_UNDO_MILLIS,
            ))
        }
    }

    /** Undo touches only the queue: no POST, favorite-count change, or sort timestamp update. */
    suspend fun undoFavoriteRemoval(id: String): Boolean {
        var undone = false
        transaction {
            val entry = removals.get(id)
            if (entry != null && now() < entry.deadline) {
                removals.delete(id)
                undone = true
            }
        }
        return undone
    }

    fun launchQueueFavoriteRemoval(drama: Drama) = scope.launch { queueFavoriteRemoval(drama) }
    fun launchUndoFavoriteRemoval(id: String) = scope.launch { undoFavoriteRemoval(id) }

    /** Move expired entries into the existing durable network outbox in the same transaction. */
    internal suspend fun commitDueFavoriteRemovals() {
        val committed = mutableListOf<String>()
        transaction {
            removals.due(now()).forEach { entry ->
                writeFavorite(entry.toDrama(), false)
                removals.delete(entry.dramaId)
                committed += entry.dramaId
            }
        }
        if (committed.isNotEmpty()) wake.trySend(Unit)
        committed.forEach { ReelPerksAnalytics.favoriteToggle(it, false, ReelPerksAnalytics.Page.DRAMA_LIST) }
    }

    private fun startRemovalDeadlines() {
        scope.launch {
            while (true) {
                try {
                    val entries = observePendingFavoriteRemovals().first { it.isNotEmpty() }
                    val waitMillis = (entries.minOf { it.deadline } - now()).coerceAtLeast(0)
                    if (waitMillis > 0) {
                        withTimeoutOrNull(waitMillis) {
                            observePendingFavoriteRemovals().first { it != entries }
                        }
                    }
                    // Do not collectLatest around this write: deleting a queue row must not
                    // cancel its own commit or the wake-up of the network delivery worker.
                    commitDueFavoriteRemovals()
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    CoreLogger.w("Saved removal deferred: ${error.javaClass.simpleName}")
                    delay(1_000)
                }
            }
        }
    }

    private suspend fun toggle(drama: Drama, episode: Episode?, fallbackSelected: Boolean) {
        transaction {
            // A new explicit player action supersedes any reversible Saved-page removal.
            if (episode == null) removals.delete(drama.id)
            // Read the legacy flag in the same transaction as the toggle. UI state may lag a
            // rapid second tap, and remote episode snapshots do not contain whole-drama likes.
            val legacyLiked = episode != null && loadLegacyLike(drama.id)
            val index = episode?.index ?: 0
            val key = if (episode == null) favoriteKey(drama.id) else likeKey(drama.id, index)
            val episodeSelected = if (legacyLiked) episode?.isLiked == true else fallbackSelected
            val old = dao.get(key) ?: EngagementEntity(key, drama.id, index, episode?.id, episodeSelected,
                if (episode == null) drama.favoriteCount else episode.likeCount)
            if (legacyLiked && !old.selected) {
                // This like was never uploaded and has no episode identity. Cancel only the
                // legacy marker; keep server counts, other episode likes and pending work intact.
                dao.put(old.copy(localChoice = true))
                saveLocal(drama, null, true)
                return@transaction
            }
            val selected = !old.selected
            dao.put(old.copy(
                episodeId = episode?.id ?: old.episodeId,
                selected = selected,
                count = old.count?.let { (it + if (selected) 1 else -1).coerceAtLeast(0) },
                pending = true, localChoice = true, revision = old.revision + 1, changedAt = now(),
            ))
            saveLocal(drama, if (episode == null) selected else null, episode != null)
        }
        wake.trySend(Unit)
    }

    /** UI launches persist beyond navigation; mutations reach Room before attempting the network. */
    fun launchFavorite(drama: Drama, selected: Boolean) { scope.launch { toggleFavorite(drama, selected) } }
    fun launchLike(drama: Drama, episode: Episode, selected: Boolean) { scope.launch { toggleLike(drama, episode, selected) } }

    internal suspend fun flushPending(): Boolean = deliveryLock.withLock {
        var failed = false
        for (row in dao.pending()) {
            try {
                var resolvedEpisodeId = row.episodeId
                val count = if (row.episodeIndex == 0) {
                    api.setFavorite(row.dramaId, row.selected)
                } else {
                    val id = row.episodeId ?: api.getDrama(row.dramaId).second
                        .firstOrNull { it.index == row.episodeIndex }?.id
                        ?: throw java.io.IOException("Episode ID not yet available")
                    resolvedEpisodeId = id
                    api.setLike(id, row.selected)
                }
                transaction {
                    val latest = dao.get(row.key)
                    // A response for an earlier tap must not acknowledge or overwrite a later tap.
                    if (latest != null && latest.revision == row.revision) {
                        dao.put(latest.copy(episodeId = resolvedEpisodeId, count = count, pending = false, changedAt = now()))
                    }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                failed = true
                CoreLogger.w("Engagement delivery deferred: ${error.javaClass.simpleName}")
            }
        }
        failed
    }

    private fun startDelivery() {
        scope.launch {
            var delayMillis = 30_000L
            while (true) {
                try {
                    val failed = flushPending()
                    delayMillis = if (failed) (delayMillis * 2).coerceAtMost(300_000L) else 30_000L
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    CoreLogger.w("Engagement queue deferred: ${error.javaClass.simpleName}")
                }
                withTimeoutOrNull(delayMillis) { wake.receive() }
            }
        }
    }

    /** A play attempt is intentionally not queued/retried: the endpoint does not deduplicate. */
    fun reportPlay(dramaId: String, episode: Episode) {
        scope.launch {
            try {
                val id = episode.id ?: api.getDrama(dramaId).second.firstOrNull { it.index == episode.index }?.id
                if (id != null) api.reportPlay(dramaId, id)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                CoreLogger.w("Play report not retried: ${error.javaClass.simpleName}")
            }
        }
    }

    companion object {
        const val FAVORITE_UNDO_MILLIS = 5_000L
        fun favoriteKey(id: String) = "favorite:$id"
        fun likeKey(id: String, index: Int) = "like:$id:$index"
        @Volatile private var instance: EngagementRepository? = null

        fun get(context: Context): EngagementRepository = instance ?: synchronized(this) {
            instance ?: run {
                DramaIdentity.initialize(context)
                val db = AppDatabase.get(context)
                EngagementRepository(db.engagementDao(), DramaApi(),
                    transaction = { action -> db.withTransaction { action() } },
                    saveLocal = { drama, favorite, clearLegacyLike ->
                        val old = db.playbackDao().getDramaState(drama.id) ?: DramaStateEntity(drama.id)
                        db.playbackDao().upsertDramaState(old.copy(
                            title = drama.title, cover = drama.cover, totalEpisodes = drama.episodes,
                            favorited = favorite ?: old.favorited,
                            liked = if (clearLegacyLike) false else old.liked,
                            updatedAt = System.currentTimeMillis(),
                        ))
                    },
                    loadLegacyLike = { id -> db.playbackDao().getDramaState(id)?.liked == true },
                    removals = db.pendingFavoriteRemovalDao(),
                ).also { instance = it; it.startDelivery(); it.startRemovalDeadlines() }
            }
        }
    }
}

/** Counts can lag a minute; retain the mutation response until that cache window has passed. */
internal fun mergeEngagementSnapshot(old: EngagementEntity?, incoming: EngagementEntity, now: Long): EngagementEntity {
    if (old == null) return incoming
    val preserveCount = old.pending || (old.revision > 0 && now - old.changedAt < 65_000L)
    return old.copy(
        episodeId = incoming.episodeId ?: old.episodeId,
        selected = if (old.localChoice || old.pending) old.selected else incoming.selected,
        count = if (preserveCount) old.count else incoming.count ?: old.count,
    )
}

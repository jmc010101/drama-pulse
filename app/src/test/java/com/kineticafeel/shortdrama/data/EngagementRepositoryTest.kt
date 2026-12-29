package com.kineticafeel.shortdrama.data

import com.kineticafeel.shortdrama.data.db.EngagementDao
import com.kineticafeel.shortdrama.data.db.EngagementEntity
import com.kineticafeel.shortdrama.data.db.PendingFavoriteRemoval
import com.kineticafeel.shortdrama.data.db.PendingFavoriteRemovalDao
import com.kineticafeel.shortdrama.data.net.DramaApi
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class EngagementRepositoryTest {
    private class Store : EngagementDao {
        val rows = MutableStateFlow<Map<String, EngagementEntity>>(emptyMap())
        override suspend fun get(key: String) = rows.value[key]
        override fun observe(key: String) = rows.map { it[key] }
        override suspend fun pending() = rows.value.values.filter { it.pending }
        override suspend fun put(row: EngagementEntity) { rows.value = rows.value + (row.key to row) }
    }
    private class RemovalStore : PendingFavoriteRemovalDao {
        val rows = MutableStateFlow<Map<String, PendingFavoriteRemoval>>(emptyMap())
        override fun observeAll() = rows.map { it.values.sortedBy { row -> row.deadline } }
        override suspend fun get(id: String) = rows.value[id]
        override suspend fun due(now: Long) = rows.value.values.filter { it.deadline <= now }
        override suspend fun insert(removal: PendingFavoriteRemoval) {
            if (removal.dramaId !in rows.value) rows.value += removal.dramaId to removal
        }
        override suspend fun delete(id: String) { rows.value -= id }
    }
    private val removals = RemovalStore()
    private var localWriteCount = 0
    private lateinit var server: MockWebServer
    private val dao = Store()
    private val lock = Mutex()
    private val drama = Drama("d", "Title", 2, "cover", "", favoriteCount = 10, isFavorited = false)
    private val episode = Episode("d", 1, "video", id = "e1", likeCount = 20, isLiked = false)
    private var now = 1_000L
    private var legacyLiked = false
    private var localFavorite = false
    private fun repo() = EngagementRepository(dao,
        DramaApi(OkHttpClient(), server.url("/api/").toString()) { "stable" },
        transaction = { action -> lock.withLock { action() } },
        saveLocal = { _, favorite, clearLegacyLike ->
            localWriteCount++
            if (favorite != null) localFavorite = favorite
            if (clearLegacyLike) legacyLiked = false
        },
        loadLegacyLike = { legacyLiked }, removals = removals, now = { now })
    @Before fun setup() { server = MockWebServer().apply { start() } }
    @After fun cleanup() { server.shutdown() }

    @Test fun undoWithinFiveSecondsNeverWritesFavoriteOrCallsEitherApi() = runBlocking {
        val repo = repo()
        repo.acceptRemote(drama.copy(isFavorited = true))
        val original = dao.get("favorite:d")
        repo.queueFavoriteRemoval(drama)
        now += 4_999
        repo.commitDueFavoriteRemovals()
        assertFalse(repo.flushPending())
        assertEquals(0, server.requestCount)
        assertEquals(original, dao.get("favorite:d"))
        assertEquals(0, localWriteCount) // Includes the list's ordering timestamp: never touched.
        assertTrue(repo.undoFavoriteRemoval(drama.id))
        now += 10_000
        repo.commitDueFavoriteRemovals()
        assertFalse(repo.flushPending())
        assertEquals(0, server.requestCount)
        assertEquals(0, localWriteCount)
        assertEquals(original, dao.get("favorite:d"))
        assertTrue(removals.rows.value.isEmpty())
    }

    @Test fun expiryAtFiveSecondsCommitsExactlyOneDeletion() = runBlocking {
        val repo = repo()
        repo.acceptRemote(drama.copy(isFavorited = true))
        repo.queueFavoriteRemoval(drama)
        now += 5_000
        assertFalse(repo.undoFavoriteRemoval(drama.id))
        repo.commitDueFavoriteRemovals()
        repo.commitDueFavoriteRemovals()
        assertFalse(localFavorite)
        assertEquals(1, localWriteCount)
        assertTrue(removals.rows.value.isEmpty())
        server.enqueue(MockResponse().setBody("""{"code":0,"result":{"favorite_count":9}}"""))
        assertFalse(repo.flushPending())
        assertEquals("DELETE", server.takeRequest().method)
        assertEquals(1, server.requestCount)
    }

    @Test fun multipleRemovalsHaveIndependentDeadlinesAndUndoOnlyCancelsItsItem() = runBlocking {
        val repo = repo()
        repo.acceptRemote(drama.copy(isFavorited = true))
        val second = drama.copy(id = "second", isFavorited = true)
        repo.acceptRemote(second)
        repo.queueFavoriteRemoval(drama)
        now += 1_000
        repo.queueFavoriteRemoval(second)
        now += 3_999
        assertTrue(repo.undoFavoriteRemoval(second.id))
        repo.commitDueFavoriteRemovals()
        assertEquals(0, localWriteCount)
        now++
        repo.commitDueFavoriteRemovals()
        assertFalse(dao.get("favorite:d")!!.selected)
        assertTrue(dao.get("favorite:second")!!.selected)
        assertEquals(listOf("d"), dao.pending().map { it.dramaId })
    }

    @Test fun queuedDeadlineSurvivesRepositoryRecreationAndDuplicateTapsDoNotExtendIt() = runBlocking {
        repo().queueFavoriteRemoval(drama)
        val original = removals.get(drama.id)!!
        now += 4_000
        val recreated = repo()
        recreated.queueFavoriteRemoval(drama)
        assertEquals(original, removals.get(drama.id))
        now += 1_000
        recreated.commitDueFavoriteRemovals()
        assertEquals(1, localWriteCount)
        assertFalse(dao.get("favorite:d")!!.selected)
        assertTrue(dao.get("favorite:d")!!.pending)
    }

    @Test fun aNewPlayerChoiceCancelsTheQueuedRemoval() = runBlocking {
        val repo = repo()
        repo.acceptRemote(drama.copy(isFavorited = true))
        repo.queueFavoriteRemoval(drama)
        repo.toggleFavorite(drama, true)
        repo.toggleFavorite(drama, false)
        now += 5_000
        repo.commitDueFavoriteRemovals()
        assertTrue(removals.rows.value.isEmpty())
        assertTrue(dao.get("favorite:d")!!.selected)
    }

    @Test fun expiredRemovalUsesTheExistingOfflineRetryOutbox() = runBlocking {
        repo().queueFavoriteRemoval(drama)
        now += 5_000
        repo().commitDueFavoriteRemovals()
        server.enqueue(MockResponse().setResponseCode(503))
        assertTrue(repo().flushPending())
        assertEquals("DELETE", server.takeRequest().method)
        assertTrue(removals.rows.value.isEmpty())
        assertTrue(dao.get("favorite:d")!!.pending)
        server.enqueue(MockResponse().setBody("""{"code":0,"result":{"favorite_count":0}}"""))
        assertFalse(repo().flushPending())
        assertEquals("DELETE", server.takeRequest().method)
    }

    @Test fun explicitFavoriteChoicesAreIdempotentAndPersistTheFinalChoice() = runBlocking {
        val repo = repo()
        repo.acceptRemote(drama.copy(isFavorited = true))
        repo.setFavorite(drama, false)
        repo.setFavorite(drama, false)
        assertFalse(localFavorite)
        assertFalse(dao.get("favorite:d")!!.selected)
        assertEquals(9L, dao.get("favorite:d")!!.count)

        repo.setFavorite(drama, true)
        repo.setFavorite(drama, true)
        assertTrue(localFavorite)
        assertTrue(dao.get("favorite:d")!!.selected)
        assertEquals(10L, dao.get("favorite:d")!!.count)
        assertEquals(2L, dao.get("favorite:d")!!.revision)
        server.enqueue(MockResponse().setBody("""{"code":0,"result":{"favorite_count":10}}"""))
        assertFalse(repo().flushPending())
        assertEquals("POST", server.takeRequest().method)
    }

    @Test fun newFavoriteChoiceWinsOverAnInFlightRemovalResponse() = runBlocking {
        val repo = repo()
        repo.acceptRemote(drama.copy(isFavorited = true))
        repo.setFavorite(drama, false)
        server.enqueue(MockResponse().setBody("""{"code":0,"result":{"favorite_count":9}}""").setBodyDelay(300, TimeUnit.MILLISECONDS))
        val delivery = async(Dispatchers.IO) { repo.flushPending() }
        withContext(Dispatchers.IO) {
            assertEquals("DELETE", server.takeRequest(2, TimeUnit.SECONDS)!!.method)
        }
        repo.setFavorite(drama, true)
        delivery.await()
        assertTrue(localFavorite)
        assertTrue(dao.get("favorite:d")!!.selected)
        assertTrue(dao.get("favorite:d")!!.pending)
        assertEquals(10L, dao.get("favorite:d")!!.count)
        server.enqueue(MockResponse().setBody("""{"code":0,"result":{"favorite_count":10}}"""))
        assertFalse(repo.flushPending())
        assertEquals("POST", server.takeRequest().method)
    }

    @Test fun removingLegacySavedItemQueuesDeletionAndKeepsOtherSavedItems() = runBlocking {
        val repo = repo()
        repo.acceptRemote(drama.copy(id = "other", isFavorited = true))
        legacyLiked = true
        repo.setFavorite(drama.copy(isFavorited = null, favoriteCount = null), false)
        assertFalse(localFavorite)
        assertTrue(legacyLiked)
        assertFalse(dao.get("favorite:d")!!.selected)
        assertTrue(dao.get("favorite:d")!!.pending)
        assertTrue(dao.get("favorite:other")!!.selected)
        server.enqueue(MockResponse().setResponseCode(503))
        assertTrue(repo.flushPending())
        assertEquals("DELETE", server.takeRequest().method)
        server.enqueue(MockResponse().setBody("""{"code":0,"result":{"favorite_count":0}}"""))
        assertFalse(repo().flushPending())
        assertEquals("DELETE", server.takeRequest().method)
    }

    @Test fun failedMutationSurvivesRepositoryRecreationAndUsesReturnedCount() = runBlocking {
        val first = repo()
        first.acceptRemote(drama)
        first.toggleFavorite(drama, false)
        assertTrue(dao.get("favorite:d")!!.pending)
        assertEquals(11L, dao.get("favorite:d")!!.count)
        server.enqueue(MockResponse().setResponseCode(503))
        assertTrue(first.flushPending())
        assertTrue(dao.get("favorite:d")!!.selected)
        server.takeRequest()
        server.enqueue(MockResponse().setBody("""{"code":0,"result":{"favorite_count":31}}"""))
        assertFalse(repo().flushPending())
        assertFalse(dao.get("favorite:d")!!.pending)
        assertEquals(31L, dao.get("favorite:d")!!.count)
        server.takeRequest().let { assertEquals("POST", it.method); assertEquals("stable", it.getHeader("ExternalId")) }
    }

    @Test fun staleResponseCannotOverwriteLaterUnlikeAndEpisodesAreIndependent() = runBlocking {
        val repo = repo()
        repo.acceptRemote(drama, listOf(episode, episode.copy(index = 2, id = "e2")))
        repo.toggleLike(drama, episode, false)
        server.enqueue(MockResponse().setBody("""{"code":0,"result":{"like_count":21}}""").setBodyDelay(300, TimeUnit.MILLISECONDS))
        val delivery = async(Dispatchers.IO) { repo.flushPending() }
        withContext(Dispatchers.IO) { assertNotNull(server.takeRequest(2, TimeUnit.SECONDS)) }
        repo.toggleLike(drama, episode, true)
        delivery.await()
        assertFalse(dao.get("like:d:1")!!.selected)
        assertTrue(dao.get("like:d:1")!!.pending)
        assertFalse(dao.get("like:d:2")!!.selected)
        server.enqueue(MockResponse().setBody("""{"code":0,"result":{"like_count":20}}"""))
        repo.flushPending()
        assertEquals("DELETE", server.takeRequest().method)
        assertFalse(dao.get("like:d:1")!!.pending)
    }

    @Test fun remoteCacheCannotUndoPendingChoiceOrRecentMutationCount() = runBlocking {
        val repo = repo()
        repo.acceptRemote(drama, listOf(episode))
        repo.toggleLike(drama, episode, false)
        repo.acceptRemote(drama, listOf(episode))
        assertTrue(dao.get("like:d:1")!!.selected)
        assertEquals(21L, dao.get("like:d:1")!!.count)
        server.enqueue(MockResponse().setBody("""{"code":0,"result":{"like_count":25}}"""))
        repo.flushPending(); server.takeRequest()
        repo.acceptRemote(drama, listOf(episode))
        assertEquals(25L, dao.get("like:d:1")!!.count)
        now += 66_000
        repo.acceptRemote(drama, listOf(episode.copy(likeCount = 30)))
        assertEquals(30L, dao.get("like:d:1")!!.count)
        assertTrue(dao.get("like:d:1")!!.selected)
    }

    @Test fun legacyFavoriteStaysLocalAndLegacyEpisodeIdResolvesOnlyWhenSending() = runBlocking {
        dao.put(EngagementEntity("favorite:d", "d", 0, selected = true, localChoice = true))
        val repo = repo()
        repo.acceptRemote(drama)
        assertTrue(dao.get("favorite:d")!!.selected)
        assertTrue(dao.pending().isEmpty())
        repo.toggleLike(drama, episode.copy(id = null), false)
        server.enqueue(MockResponse().setBody("""{"code":0,"result":{"id":"d","episodes":[{"id":"e1","episode_no":1,"video_url":"video"}]}}"""))
        server.enqueue(MockResponse().setBody("""{"code":0,"result":{"like_count":21}}"""))
        repo.flushPending()
        assertEquals("/api/client/v2/dramas/d", server.takeRequest().path)
        assertEquals("/api/client/v2/episodes/e1/like", server.takeRequest().path)
    }

    @Test fun legacyLikeCancelsInOneTapDespiteRemoteUnlikedSnapshotWithoutChangingCounts() = runBlocking {
        legacyLiked = true
        val repo = repo()
        repo.acceptRemote(drama, listOf(episode, episode.copy(index = 2, id = "e2")))
        // Reading fresh V2 data must not erase the old whole-drama like.
        assertTrue(legacyLiked)
        repo.toggleLike(drama, episode, true)
        assertFalse(legacyLiked)
        assertFalse(dao.get("like:d:1")!!.selected)
        assertFalse(dao.get("like:d:2")!!.selected)
        assertEquals(20L, dao.get("like:d:1")!!.count)
        assertTrue(dao.pending().isEmpty())
        assertFalse(repo().flushPending())
        assertEquals(0, server.requestCount)
    }

    @Test fun offlineLegacyCancellationSurvivesRecreationAndNextTapLikesOnlyCurrentEpisode() = runBlocking {
        legacyLiked = true
        val cachedEpisode = episode.copy(id = null, likeCount = null, isLiked = null)
        repo().toggleLike(drama, cachedEpisode, true)
        assertFalse(legacyLiked)
        assertFalse(dao.get("like:d:1")!!.selected)
        assertNull(dao.get("like:d:1")!!.count)
        assertTrue(dao.pending().isEmpty())

        // The UI may still show the legacy heart on the second rapid tap. Read the stored
        // cancellation rather than interpreting that stale UI value as a per-episode like.
        val restored = repo()
        restored.toggleLike(drama, cachedEpisode, true)
        assertTrue(dao.get("like:d:1")!!.selected)
        assertTrue(dao.get("like:d:1")!!.pending)
        assertNull(dao.get("like:d:2"))
        server.enqueue(MockResponse().setBody("""{"code":0,"result":{"id":"d","episodes":[{"id":"e1","episode_no":1,"video_url":"video"}]}}"""))
        server.enqueue(MockResponse().setBody("""{"code":0,"result":{"like_count":21}}"""))
        restored.flushPending()
        server.takeRequest()
        server.takeRequest().let {
            assertEquals("POST", it.method)
            assertEquals("/api/client/v2/episodes/e1/like", it.path)
        }
        assertEquals(21L, dao.get("like:d:1")!!.count)
        assertFalse(dao.get("like:d:1")!!.pending)
    }

    @Test fun legacyAndRealEpisodeLikeCancelTogetherWithoutClearingOtherEpisodeLikes() = runBlocking {
        legacyLiked = true
        val repo = repo()
        repo.acceptRemote(drama, listOf(
            episode.copy(isLiked = true), episode.copy(index = 2, id = "e2", isLiked = true),
        ))
        repo.toggleLike(drama, episode, true)
        assertFalse(legacyLiked)
        assertFalse(dao.get("like:d:1")!!.selected)
        assertEquals(19L, dao.get("like:d:1")!!.count)
        assertTrue(dao.get("like:d:2")!!.selected)
        server.enqueue(MockResponse().setBody("""{"code":0,"result":{"like_count":19}}"""))
        repo.flushPending()
        server.takeRequest().let {
            assertEquals("DELETE", it.method)
            assertEquals("/api/client/v2/episodes/e1/like", it.path)
        }
        assertEquals(1, server.requestCount)
    }

    @Test fun togglingFavoriteDoesNotClearLegacyLike() = runBlocking {
        legacyLiked = true
        repo().toggleFavorite(drama, false)
        assertTrue(legacyLiked)
        assertTrue(dao.get("favorite:d")!!.selected)
    }
}

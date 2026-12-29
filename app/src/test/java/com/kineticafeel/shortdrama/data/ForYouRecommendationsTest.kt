package com.kineticafeel.shortdrama.data

import com.kineticafeel.shortdrama.data.db.RecommendationHistoryDao
import com.kineticafeel.shortdrama.data.db.RecommendationHistoryEntity
import com.kineticafeel.shortdrama.data.net.DramaApi
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import net.corekit.core.controller.ChannelUserController.UserChannelType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ForYouRecommendationsTest {
    @get:Rule val temporary = TemporaryFolder()
    private lateinit var server: MockWebServer
    private lateinit var cache: DramaDiskCache
    private val requests = CopyOnWriteArrayList<RecordedRequest>()
    private val dao = HistoryDao()
    private var recommendations = listOf("A", "B")
    private var feedIds = listOf("B", "C")
    private var recommendationFailure = false
    private var brokenDetails = emptySet<String>()
    private var unlicensed = emptySet<String>()
    private var recommendationCovers = emptyMap<String, String>()
    private var feedCovers = emptyMap<String, String>()
    private var detailCovers = emptyMap<String, String>()

    @Before fun setup() {
        cache = DramaDiskCache(temporary.newFolder())
        server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    requests += request
                    val url = request.requestUrl!!
                    val path = url.encodedPath
                    val result = when {
                        path.endsWith("/recommend") -> {
                            if (recommendationFailure) return MockResponse().setResponseCode(503)
                            JSONObject().put("result", JSONObject().put("items", JSONArray(recommendations.map {
                                drama(it).put("cover", recommendationCovers[it].orEmpty())
                            })))
                        }
                        path.endsWith("/feed") -> JSONObject()
                            .put("items", JSONArray(feedIds.map {
                                drama(it).put("cover", feedCovers[it] ?: "feed-cover-$it").put("first_episode", episode(it))
                            }))
                            .put("total", 999)
                            .put("result", JSONObject().put("seed", "seed").put("next_cursor", "next"))
                        else -> {
                            val id = path.substringAfterLast('/')
                            if (id in brokenDetails) return MockResponse().setResponseCode(404)
                            JSONObject().put("result", drama(id).put("cover", detailCovers[id] ?: "detail-cover-$id")
                                .put("episodes", JSONArray().put(episode(id))))
                        }
                    }
                    return MockResponse().setBody(result.put("code", 0).toString())
                }
            }
            start()
        }
    }

    @After fun cleanup() { server.shutdown() }

    private fun episode(id: String) = JSONObject().put("id", "$id-1").put("episode_no", 1)
        .put("video_url", "https://video.example/$id.mp4")

    private fun drama(id: String) = JSONObject().put("id", id).put("title", id).put("total_episodes", 1)
        .put("locale", "en-US").put("copyright", if (id in unlicensed) "unlicensed" else "owned")

    private fun repo(owner: String = "installation", channel: UserChannelType = UserChannelType.PAID) = DramaRepository(
        DramaApi(OkHttpClient(), server.url("/api/").toString()),
        localeResolver = { it ?: "en-US" }, channelProvider = { channel }, diskCache = cache,
        recommendationHistory = ForYouRecommendationHistory(dao, owner),
    )

    @Test fun initialPagePrependsDeduplicatesAndHydratesWithoutConsumingRecommendations() = runBlocking {
        val repo = repo()
        val initial = repo.forYouInitialPage(locale = "pt-BR")
        assertEquals(listOf("A", "B", "C"), initial.feed.dramas.map { it.id })
        assertEquals(setOf("A", "B"), initial.recommendationIds)
        assertTrue(initial.feed.dramas.all { !it.firstEpisodeUrl.isNullOrBlank() })
        assertEquals(listOf("detail-cover-A", "feed-cover-B", "feed-cover-C"), initial.feed.dramas.map { it.cover })
        assertEquals("next", initial.feed.nextCursor)
        assertEquals("seed", initial.feed.seed)
        assertEquals(999, initial.feed.total)
        assertTrue(dao.entries.isEmpty())
        assertEquals(listOf("B", "C"), repo.cachedForYouFeedPage(locale = "pt-BR")!!.dramas.map { it.id })
        assertEquals(1, requests.count { it.requestUrl!!.encodedPath.endsWith("/A") })
        assertEquals(0, requests.count { it.requestUrl!!.encodedPath.endsWith("/B") })
        assertTrue(requests.all { it.requestUrl!!.queryParameter("locale") == "pt-BR" })
        val rec = requests.single { it.requestUrl!!.encodedPath.endsWith("/recommend") }
        assertEquals("recommend", rec.requestUrl!!.queryParameter("type"))
        val feed = requests.single { it.requestUrl!!.encodedPath.endsWith("/feed") }
        assertEquals("true", feed.requestUrl!!.queryParameter("first_ep"))
    }

    @Test fun onlyPlayedRecommendationIsConsumedAcrossRecreationAndLanguageChange() = runBlocking {
        val first = repo()
        first.forYouInitialPage(locale = "en-US")
        assertTrue(dao.entries.isEmpty()) // Loading/preparing both A and B must not mark either.
        first.recordForYouRecommendationStarted("A")
        first.recordForYouRecommendationStarted("A")
        val restored = repo().forYouInitialPage(locale = "id-ID")
        assertEquals(setOf("B"), restored.recommendationIds)
        assertEquals(listOf("B", "C"), restored.feed.dramas.map { it.id })
        assertEquals(1, dao.entries.size)
        assertEquals(setOf("A", "B"), repo(owner = "other-installation").forYouInitialPage().recommendationIds)
    }

    @Test fun paginationOnlyRequestsFeedAndDoesNotGloballyFilterPreviouslyRecommendedDramas() = runBlocking {
        val repo = repo()
        repo.forYouInitialPage()
        repo.recordForYouRecommendationStarted("A")
        requests.clear()
        feedIds = listOf("A", "D")
        val page = repo.forYouFeedPage(cursor = "next", locale = "en-US")
        assertEquals(listOf("A", "D"), page.dramas.map { it.id })
        assertEquals(1, requests.size)
        assertTrue(requests.single().requestUrl!!.encodedPath.endsWith("/feed"))
        assertEquals("next", requests.single().requestUrl!!.queryParameter("cursor"))
    }

    @Test fun recommendationFailureDoesNotBlockFeed() = runBlocking {
        recommendationFailure = true
        val initial = repo().forYouInitialPage()
        assertEquals(listOf("B", "C"), initial.feed.dramas.map { it.id })
        assertTrue(initial.recommendationIds.isEmpty())
    }

    @Test fun brokenFirstEpisodeIsSkippedWithoutConsumingTheRecommendation() = runBlocking {
        brokenDetails = setOf("A")
        val initial = repo().forYouInitialPage()
        assertEquals(setOf("B"), initial.recommendationIds)
        assertEquals(listOf("B", "C"), initial.feed.dramas.map { it.id })
        assertTrue(dao.entries.isEmpty())
    }

    @Test fun naturalChannelFiltersUnlicensedRecommendationsBeforeFetchingDetails() = runBlocking {
        unlicensed = setOf("A")
        val initial = repo(channel = UserChannelType.NATURAL).forYouInitialPage()
        assertEquals(setOf("B"), initial.recommendationIds)
        assertFalse(initial.feed.dramas.any { it.id == "A" })
        assertEquals(0, requests.count { it.requestUrl!!.encodedPath.endsWith("/A") })
    }

    @Test fun fullyOverlappingInitialFeedStillKeepsItsPaginationCursor() = runBlocking {
        feedIds = listOf("A", "B")
        val initial = repo().forYouInitialPage()
        assertEquals(listOf("A", "B"), initial.feed.dramas.map { it.id })
        assertEquals("next", initial.feed.nextCursor)
    }

    @Test fun recommendationCoverTakesPriorityOverFeedAndDetail() = runBlocking {
        recommendationCovers = mapOf("A" to "recommend-cover-A", "B" to "recommend-cover-B")
        val initial = repo().forYouInitialPage()
        assertEquals(listOf("recommend-cover-A", "recommend-cover-B", "feed-cover-C"), initial.feed.dramas.map { it.cover })
        assertEquals(0, requests.count { it.requestUrl!!.encodedPath.endsWith("/B") })
    }

    @Test fun missingFeedCoverUsesPersistedDetailWithoutAnotherDetailRequest() = runBlocking {
        repo().detail("B", locale = "en-US")
        requests.clear()
        recommendations = listOf("B")
        feedCovers = mapOf("B" to "  ")
        val initial = repo().forYouInitialPage(locale = "en-US")
        assertEquals("detail-cover-B", initial.feed.dramas.first().cover)
        assertEquals(2, requests.size) // Just recommendations and Feed, even after repository recreation.
    }

    @Test fun missingFeedAndCachedCoverFetchesDetailOnceWithLocale() = runBlocking {
        detailCovers = mapOf("B" to "")
        repo().detail("B", locale = "pt-BR")
        requests.clear()
        detailCovers = mapOf("B" to "new-detail-cover-B")
        feedCovers = mapOf("B" to "")
        recommendations = listOf("B")
        val initial = repo().forYouInitialPage(locale = "pt-BR")
        assertEquals("new-detail-cover-B", initial.feed.dramas.first().cover)
        assertEquals(1, requests.count { it.requestUrl!!.encodedPath.endsWith("/B") })
        assertEquals(1, requests.count { it.requestUrl!!.encodedPath.endsWith("/feed") })
        assertTrue(requests.all { it.requestUrl!!.queryParameter("locale") == "pt-BR" })
    }

    @Test fun failedCoverLookupKeepsPlayableRecommendationWithoutMarkingItPlayed() = runBlocking {
        recommendations = listOf("B")
        feedCovers = mapOf("B" to "")
        brokenDetails = setOf("B")
        val initial = repo().forYouInitialPage()
        assertEquals(setOf("B"), initial.recommendationIds)
        assertTrue(initial.feed.dramas.first().cover.isBlank())
        assertFalse(initial.feed.dramas.first().firstEpisodeUrl.isNullOrBlank())
        assertTrue(dao.entries.isEmpty())
    }

    @Test fun allSourcesMissingCoverKeepsPlaceholderAndDoesNotRetryDetail() = runBlocking {
        recommendations = listOf("A")
        detailCovers = mapOf("A" to "")
        val initial = repo().forYouInitialPage()
        assertEquals(setOf("A"), initial.recommendationIds)
        assertTrue(initial.feed.dramas.first().cover.isBlank())
        assertFalse(initial.feed.dramas.first().firstEpisodeUrl.isNullOrBlank())
        assertEquals(1, requests.count { it.requestUrl!!.encodedPath.endsWith("/A") })
    }

    private class HistoryDao : RecommendationHistoryDao {
        val entries = mutableMapOf<Pair<String, String>, RecommendationHistoryEntity>()
        override suspend fun startedIds(owner: String) = entries.values.filter { it.owner == owner }.map { it.dramaId }
        override suspend fun insert(entry: RecommendationHistoryEntity) {
            entries.putIfAbsent(entry.owner to entry.dramaId, entry)
        }
    }
}

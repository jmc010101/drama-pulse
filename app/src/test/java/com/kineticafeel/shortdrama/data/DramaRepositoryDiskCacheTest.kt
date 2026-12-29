package com.kineticafeel.shortdrama.data

import com.kineticafeel.shortdrama.data.db.DramaStateEntity
import com.kineticafeel.shortdrama.data.net.DramaApi
import com.kineticafeel.shortdrama.data.net.DramaApiException
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import net.corekit.core.controller.ChannelUserController.UserChannelType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DramaRepositoryDiskCacheTest {
    @get:Rule val temporary = TemporaryFolder()
    private lateinit var server: MockWebServer
    private lateinit var directory: File
    private var channel = UserChannelType.PAID

    @Before fun setUp() { server = MockWebServer().apply { start() }; directory = temporary.newFolder() }
    @After fun tearDown() { server.shutdown() }

    private fun repo() = DramaRepository(DramaApi(OkHttpClient(), server.url("/api/").toString()),
        localeResolver = { it ?: "en-US" }, channelProvider = { channel }, diskCache = DramaDiskCache(directory))

    private fun drama(id: String) = JSONObject().put("id", id).put("title", id).put("locale", "en-US")
        .put("total_episodes", 2).put("cover", "cover-$id").put("description", "description-$id")
        .put("copyright", "owned").put("first_episode", JSONObject().put("video_url", "video-$id")
            .put("captions", JSONObject().put("es-MX", JSONObject().put("url", "subtitle-$id").put("format", "srt"))))

    private fun list(vararg ids: String, cursor: String? = null) {
        server.enqueue(MockResponse().setBody(JSONObject().put("code", 0)
            .put("items", JSONArray(ids.map(::drama))).put("total", ids.size)
            .put("result", JSONObject().put("next_cursor", cursor ?: JSONObject.NULL).put("seed", "seed")).toString()))
    }
    private fun banner(id: String) { server.enqueue(MockResponse().setBody(JSONObject().put("code", 0).put("result", JSONObject().put("items", JSONArray().put(drama(id)))).toString())) }
    private fun detail(id: String) {
        val item = drama(id).put("episodes", JSONArray().put(JSONObject().put("episode_no", 1)
            .put("video_url", "video-$id").put("captions", JSONObject().put("es-MX", JSONObject().put("url", "subtitle-$id").put("format", "srt")))))
        server.enqueue(MockResponse().setBody(JSONObject().put("code", 0).put("result", item).toString()))
    }
    private fun request() = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))

    @Test fun continueWatchingPrefersTheLastWatchedDramaAndEpisode() = runBlocking {
        list("home")
        repo().homePage(0, locale = "en-US")
        val latest = DramaStateEntity(dramaId = "watched", lastEpisodeIndex = 7, watched = true)

        val target = repo().resolveContinueWatchingTarget(locale = "en-US", latest = latest)

        assertEquals("watched", target?.dramaId)
        assertEquals(7, target?.episode)
        assertEquals(1, server.requestCount)
    }

    @Test fun continueWatchingStartsTheFirstCachedHomeDramaWithoutRefreshing() = runBlocking {
        list("cached-first", "cached-second")
        repo().homePage(0, locale = "en-US")

        val target = repo().resolveContinueWatchingTarget(locale = "en-US", latest = null)

        assertEquals("cached-first", target?.dramaId)
        assertEquals(1, target?.episode)
        assertEquals(1, server.requestCount)
    }

    @Test fun continueWatchingFetchesOnlyTheHomeFirstPageOnCacheMiss() = runBlocking {
        list("remote-first", "remote-second")

        val target = repo().resolveContinueWatchingTarget(locale = "en-US", latest = null)

        assertEquals("remote-first", target?.dramaId)
        assertEquals(1, target?.episode)
        val url = requireNotNull(request().requestUrl)
        assertEquals("/api/client/v2/dramas", url.encodedPath)
        assertEquals("0", url.queryParameter("offset"))
        assertEquals("20", url.queryParameter("limit"))
        assertEquals(1, server.requestCount)
    }

    @Test fun continueWatchingReturnsNoTargetWhenTheHomePageIsEmpty() = runBlocking {
        list()

        assertNull(repo().resolveContinueWatchingTarget(locale = "en-US", latest = null))
        assertEquals(1, server.requestCount)
    }

    @Test fun detailGenresSurviveListRefreshAndCacheRestoreWithoutBecomingBadges() = runBlocking {
        val repository = repo()
        val item = drama("same").put("tags", JSONArray("""[" Family ", "", null, {}, "Family", "Life"]"""))
        server.enqueue(MockResponse().setBody(JSONObject().put("code", 0).put("result", item).toString()))
        val detail = repository.detail("same", locale = "en-US").first
        assertEquals(listOf("Family", "Life"), detail.genres)
        assertEquals("", detail.tag)

        list("same")
        repository.homeFeed(locale = "en-US")
        assertEquals(detail.genres, repository.cachedDetail("same", locale = "en-US")?.first?.genres)
        assertEquals(detail.genres, repo().cachedDetail("same", locale = "en-US")?.first?.genres)
    }

    @Test fun everyContentSnapshotSurvivesRepositoryRecreationWithoutNetwork() = runBlocking {
        val first = repo()
        list("home"); val home = first.homePage(0, locale = "en-US")
        banner("banner"); val banners = first.banners(locale = "en-US")
        list("related"); val related = first.homeFeed(locale = "en-US")
        list("search"); val search = first.search("hello", locale = "en-US")
        list("feed", cursor = "old-cursor"); val feed = first.forYouFeedPage(locale = "en-US")
        detail("detail"); val fullDetail = first.detail("detail", locale = "en-US")
        val restored = repo()
        assertEquals(home, restored.cachedHomePage(locale = "en-US"))
        assertEquals(banners, restored.cachedBanners(locale = "en-US"))
        assertEquals(related, restored.cachedHomeFeed(locale = "en-US"))
        assertEquals(search, restored.cachedSearch("hello", locale = "en-US"))
        assertEquals(feed.dramas, restored.cachedForYouFeedPage(locale = "en-US")!!.dramas)
        assertEquals(fullDetail, restored.cachedDetail("detail", locale = "en-US"))
        assertEquals("subtitle-detail", restored.cachedDetail("detail", locale = "en-US")!!.second.single().captions["es-MX"]!!.url)
        assertEquals(6, server.requestCount)
    }

    @Test fun networkFailureKeepsDiskAndSuccessfulRefreshReplacesIt() = runBlocking {
        list("old"); repo().homePage(0, locale = "en-US")
        val restored = repo()
        assertEquals("old", restored.cachedHomePage(locale = "en-US")!!.single().id)
        server.enqueue(MockResponse().setResponseCode(503))
        try { restored.homePage(0, locale = "en-US"); fail("Expected refresh failure") } catch (_: IOException) { }
        assertEquals("old", repo().cachedHomePage(locale = "en-US")!!.single().id)
        list("new"); restored.homePage(0, locale = "en-US")
        assertEquals("new", repo().cachedHomePage(locale = "en-US")!!.single().id)
        list(); restored.homePage(0, locale = "en-US")
        assertTrue(repo().cachedHomePage(locale = "en-US")!!.isEmpty())
    }

    @Test fun queryLanguageAndChannelAllIsolateSnapshotsAndMemory() = runBlocking {
        val source = repo()
        list("paid"); source.homePage(0, locale = "en-US")
        assertNull(source.cachedHomePage(locale = "pt-BR"))
        assertNull(source.cachedHomePage(limit = 5, locale = "en-US"))
        assertNull(source.cachedBanners(locale = "en-US"))
        channel = UserChannelType.NATURAL
        assertNull(source.cachedDrama("paid", locale = "en-US"))
        assertNull(source.cachedHomePage(locale = "en-US"))
        list("natural"); source.homePage(0, locale = "en-US")
        assertEquals("natural", repo().cachedHomePage(locale = "en-US")!!.single().id)
        channel = UserChannelType.PAID
        assertEquals("paid", repo().cachedHomePage(locale = "en-US")!!.single().id)
        list("search"); source.search("one", locale = "en-US")
        assertNull(repo().cachedSearch("two", locale = "en-US"))
    }

    @Test fun fallbackSnapshotBelongsToRequestedRegionAndDoesNotPersistUnsupportedStatus() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":42200,"message":"不支持的语言代码"}"""))
        list("english-fallback")
        repo().homePage(0, locale = "ja-JP")
        assertEquals("ja-JP", request().requestUrl!!.queryParameter("locale"))
        assertEquals("en-US", request().requestUrl!!.queryParameter("locale"))
        val restored = repo()
        assertEquals("english-fallback", restored.cachedHomePage(locale = "ja-JP")!!.single().id)
        assertNull(restored.cachedHomePage(locale = "en-US"))
        list("now-japanese"); restored.homePage(0, locale = "ja-JP")
        assertEquals("ja-JP", request().requestUrl!!.queryParameter("locale"))
    }

    @Test fun cachedFeedIsPreviewOnlyAndRefreshStartsANewCursorChain() = runBlocking {
        list("old", cursor = "stale-cursor"); repo().forYouFeedPage(locale = "en-US"); request()
        val restored = repo()
        val preview = restored.cachedForYouFeedPage(locale = "en-US")!!
        assertNull(preview.nextCursor); assertNull(preview.seed)
        list("new", cursor = "fresh-cursor")
        val refreshed = restored.forYouFeedPage(locale = "en-US")
        assertNull(request().requestUrl!!.queryParameter("cursor"))
        assertEquals("fresh-cursor", refreshed.nextCursor)
    }

    @Test fun detailPreviewCanBeForcedFreshAndConfirmedDeletionEvictsIt() = runBlocking {
        detail("same"); repo().detail("same", locale = "en-US"); request()
        val restored = repo()
        assertNotNull(restored.cachedDetail("same", locale = "en-US"))
        detail("same"); restored.detail("same", locale = "en-US", forceRefresh = true); request()
        server.enqueue(MockResponse().setBody("""{"code":40402,"message":"短剧不存在或未发布"}"""))
        try { restored.detail("same", locale = "en-US", forceRefresh = true); fail("Expected deletion") }
        catch (error: DramaApiException) { assertEquals(40402, error.code) }
        assertNull(restored.cachedDrama("same", locale = "en-US"))
        assertNull(restored.cachedDetail("same", locale = "en-US"))
        assertNull(repo().cachedDetail("same", locale = "en-US"))
        assertEquals(3, server.requestCount)
    }

    @Test fun diskWriteFailureDoesNotFailSuccessfulNetworkRead() = runBlocking {
        directory = temporary.newFile()
        list("network")
        assertEquals("network", repo().homePage(0, locale = "en-US").single().id)
    }
}

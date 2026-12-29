package com.kineticafeel.shortdrama.data

import com.kineticafeel.shortdrama.data.net.DramaApi
import com.kineticafeel.shortdrama.data.net.DramaApiException
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import net.corekit.core.controller.ChannelUserController.UserChannelType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class DramaRepositoryLocaleTest {
    private lateinit var server: MockWebServer
    private lateinit var repo: DramaRepository

    @Before fun setUp() {
        server = MockWebServer().apply { start() }
        repo = repository()
    }

    @After fun tearDown() { server.shutdown() }

    private fun repository(channel: UserChannelType = UserChannelType.PAID): DramaRepository =
        DramaRepository(
            DramaApi(OkHttpClient(), server.url("/api/").toString()),
            localeResolver = { it ?: "en-US" },
            channelProvider = { channel },
        )

    private fun drama(id: String, title: String = id, owned: Boolean = true) = JSONObject()
        .put("id", id).put("title", title).put("total_episodes", 1)
        .put("cover", "https://example.com/$title.jpg")
        .put("copyright", if (owned) "owned" else "unlicensed")

    private fun enqueueList(vararg dramas: JSONObject, nextCursor: String? = null) {
        val result = JSONObject().put("next_cursor", nextCursor ?: JSONObject.NULL).put("seed", "seed")
        server.enqueue(MockResponse().setBody(JSONObject().put("code", 0)
            .put("items", JSONArray(dramas.toList())).put("total", dramas.size)
            .put("result", result).toString()))
    }

    private fun enqueueBanner(vararg dramas: JSONObject) {
        server.enqueue(MockResponse().setBody(JSONObject().put("code", 0)
            .put("result", JSONObject().put("items", JSONArray(dramas.toList()))).toString()))
    }

    private fun enqueueDetail(id: String, title: String, locale: String) {
        val episode = JSONObject().put("episode_no", 1).put("video_url", "https://example.com/video.mp4")
            .put("captions", JSONObject().put("tr-TR", JSONObject().put("url", "https://example.com/tr.srt").put("format", "srt")))
        server.enqueue(MockResponse().setBody(JSONObject().put("code", 0)
            .put("result", drama(id, title).put("locale", locale).put("episodes", JSONArray().put(episode))).toString()))
    }

    private fun unsupported() = MockResponse().setBody("""{"code":42200,"message":"不支持的语言代码"}""")
    private fun request(): RecordedRequest = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
    private fun RecordedRequest.locale() = requestUrl!!.queryParameter("locale")

    @Test fun allReadEndpointsSendTheRequestedRegion() = runBlocking {
        enqueueList(drama("list"))
        assertEquals("list", repo.homePage(0, locale = "tr-TR").single().id)
        assertEquals("tr-TR", request().locale())
        enqueueBanner(drama("banner"))
        repo.banners(locale = "ms-MY")
        request().let { assertEquals("ms-MY", it.locale()); assertEquals("banner", it.requestUrl!!.queryParameter("type")) }
        enqueueList(drama("feed"))
        repo.forYouFeedPage(locale = "es-MX")
        request().let { assertEquals("es-MX", it.locale()); assertEquals("/api/client/v2/dramas/feed", it.requestUrl!!.encodedPath) }
        enqueueList(drama("search"))
        repo.search("hola", locale = "es-MX")
        request().let { assertEquals("es-MX", it.locale()); assertEquals("hola", it.requestUrl!!.queryParameter("keyword")) }
        enqueueDetail("detail", "Türkçe", "tr-TR")
        val detail = repo.detail("detail", locale = "tr-TR")
        assertEquals("tr-TR", request().locale())
        assertEquals("Türkçe", detail.first.title)
        assertEquals("tr-TR", detail.first.locale)
        assertEquals(setOf("tr-TR"), detail.second.single().captions.keys)
    }

    @Test fun unsupportedLocaleIsRememberedAcrossEndpointsAndPagination() = runBlocking {
        server.enqueue(unsupported())
        enqueueList(drama("first"))
        assertEquals("first", repo.homePage(0, limit = 1, locale = "ja-JP").single().id)
        assertEquals("ja-JP", request().locale())
        assertEquals("en-US", request().locale())
        enqueueList(drama("second"))
        repo.homePage(1, limit = 1, locale = "ja-JP")
        request().let { assertEquals("en-US", it.locale()); assertEquals("1", it.requestUrl!!.queryParameter("offset")) }
        enqueueBanner(drama("banner"))
        repo.banners(locale = "ja-JP")
        assertEquals("en-US", request().locale())
        enqueueDetail("detail", "English", "en-US")
        repo.detail("detail", locale = "ja-JP")
        assertEquals("en-US", request().locale())
        enqueueList(drama("search"))
        repo.search("hello", locale = "ja-JP")
        assertEquals("en-US", request().locale())
        assertEquals(6, server.requestCount)
        // A different unsupported region must still be tried independently.
        server.enqueue(unsupported()); enqueueBanner(drama("other"))
        repo.banners(locale = "en-GB")
        assertEquals("en-GB", request().locale()); assertEquals("en-US", request().locale())
    }

    @Test fun emptyFirstPageFallsBackAndKeepsEnglishForLaterPages() = runBlocking {
        enqueueList(); enqueueList(drama("english"))
        assertEquals("english", repo.homePage(0, limit = 1, locale = "zh-CN").single().id)
        assertEquals("zh-CN", request().locale()); assertEquals("en-US", request().locale())
        enqueueList()
        assertTrue(repo.homePage(1, limit = 1, locale = "zh-CN").isEmpty())
        assertEquals("en-US", request().locale())
        // Empty data is not cached as an unsupported locale; a new first page rechecks it.
        enqueueList(drama("new-chinese"))
        assertEquals("new-chinese", repo.homePage(0, locale = "zh-CN").single().id)
        assertEquals("zh-CN", request().locale())
        assertEquals(4, server.requestCount)
    }

    @Test fun emptyLaterPageDoesNotRestartWithEnglishContent() = runBlocking {
        enqueueList(drama("turkish")); repo.homePage(0, limit = 1, locale = "tr-TR"); request()
        enqueueList()
        assertTrue(repo.homePage(1, limit = 1, locale = "tr-TR").isEmpty())
        assertEquals("tr-TR", request().locale())
        assertEquals(2, server.requestCount)
    }

    @Test fun emptyRecommendationPoolFallsBackWithoutDisablingTheLocale() = runBlocking {
        enqueueBanner(); enqueueBanner(drama("english-banner"))
        assertEquals("english-banner", repo.banners(locale = "ms-MY").single().id)
        assertEquals("ms-MY", request().locale()); assertEquals("en-US", request().locale())
        enqueueList(drama("malay"))
        repo.homeFeed(locale = "ms-MY")
        assertEquals("ms-MY", request().locale())
    }

    @Test fun feedFallbackBindsEnglishToTheReturnedCursor() = runBlocking {
        enqueueList(); enqueueList(drama("first"), nextCursor = "english-cursor")
        val first = repo.forYouFeedPage(locale = "zh-CN")
        assertEquals("first", first.dramas.single().id)
        assertEquals("zh-CN", request().locale()); assertEquals("en-US", request().locale())
        enqueueList(drama("second"))
        repo.forYouFeedPage(cursor = first.nextCursor, locale = "zh-CN")
        request().let { assertEquals("en-US", it.locale()); assertEquals("english-cursor", it.requestUrl!!.queryParameter("cursor")) }
    }

    @Test fun naturalPaginationIsIsolatedByLocaleAndKeepsCopyrightFiltering() = runBlocking {
        repo = repository(UserChannelType.NATURAL)
        enqueueList(drama("tr-1"), drama("tr-2"), drama("hidden", owned = false))
        assertEquals("tr-1", repo.homePage(0, limit = 1, locale = "tr-TR").single().id)
        assertEquals("tr-TR", request().locale())
        enqueueList(drama("ms-1"), drama("ms-2"))
        assertEquals("ms-1", repo.homePage(0, limit = 1, locale = "ms-MY").single().id)
        assertEquals("ms-MY", request().locale())
        assertEquals("tr-2", repo.homePage(1, limit = 5, locale = "tr-TR").single().id)
        assertEquals("ms-2", repo.homePage(1, limit = 5, locale = "ms-MY").single().id)
        assertEquals(2, server.requestCount)
    }

    @Test fun naturalEmptyVisiblePoolFallsBackThenUsesEnglishPager() = runBlocking {
        repo = repository(UserChannelType.NATURAL)
        enqueueList(drama("not-owned", owned = false))
        enqueueList(drama("owned-1"), drama("owned-2"), drama("hidden", owned = false))
        assertEquals("owned-1", repo.homePage(0, limit = 1, locale = "pt-BR").single().id)
        assertEquals("pt-BR", request().locale()); assertEquals("en-US", request().locale())
        assertEquals("owned-2", repo.homePage(1, limit = 5, locale = "pt-BR").single().id)
        assertEquals(2, server.requestCount)
    }

    @Test fun detailAndCardCachesDoNotLeakBetweenLanguages() = runBlocking {
        enqueueDetail("same-id", "English", "en-US")
        assertEquals("English", repo.detail("same-id", locale = "en-US").first.title); request()
        assertNull(repo.cachedDrama("same-id", locale = "es-MX"))
        enqueueList(drama("same-id", "Español"))
        repo.homePage(0, locale = "es-MX"); request()
        // A cached English episode list must not cause a Spanish detail request to be skipped.
        enqueueDetail("same-id", "Español detalle", "es-MX")
        assertEquals("Español detalle", repo.detail("same-id", locale = "es-MX").first.title); request()
        assertEquals("English", repo.detail("same-id", locale = "en-US").first.title)
        assertEquals("Español detalle", repo.cachedDrama("same-id", locale = "es-MX")!!.title)
        assertEquals(3, server.requestCount)
    }

    @Test fun emptySearchIsNotTreatedAsMissingLanguage() = runBlocking {
        enqueueList()
        assertTrue(repo.search("no matching title", locale = "tr-TR").isEmpty())
        assertEquals("tr-TR", request().locale())
        assertEquals(1, server.requestCount)
    }

    @Test fun unrelatedParameterAndHttpErrorsDoNotTriggerLanguageFallback() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"code":42200,"message":"cursor 无效"}"""))
        try { repo.forYouFeedPage(locale = "tr-TR"); fail("Expected parameter error") }
        catch (error: DramaApiException) { assertEquals(42200, error.code) }
        request()
        server.enqueue(MockResponse().setResponseCode(500))
        try { repo.homePage(0, locale = "tr-TR"); fail("Expected HTTP error") }
        catch (_: IOException) { }
        assertEquals("tr-TR", request().locale())
        assertEquals(2, server.requestCount)
    }

    @Test fun failedEnglishFallbackReturnsOneFailureAndDoesNotLoop() = runBlocking {
        server.enqueue(unsupported()); server.enqueue(MockResponse().setResponseCode(500))
        var failures = 0
        try { repo.homePage(0, locale = "ja-JP"); fail("Expected failure") }
        catch (_: IOException) { failures++ }
        assertEquals(1, failures)
        assertEquals("ja-JP", request().locale()); assertEquals("en-US", request().locale())
        assertEquals(2, server.requestCount)
    }

    @Test fun cancellationDoesNotStartFallbackOrCacheUnsupportedLocale() = runBlocking {
        server.enqueue(unsupported().setBodyDelay(200, TimeUnit.MILLISECONDS))
        val job = async(Dispatchers.Default) { repo.homePage(0, locale = "ja-JP") }
        assertEquals("ja-JP", request().locale())
        job.cancelAndJoin()
        assertEquals(1, server.requestCount)
        enqueueList(drama("now-supported"))
        repo.homePage(0, locale = "ja-JP")
        assertEquals("ja-JP", request().locale())
    }
}

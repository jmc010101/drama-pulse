package com.kineticafeel.shortdrama.data.net

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.json.JSONObject

class DramaApiV2Test {
    private lateinit var server: MockWebServer
    private lateinit var api: DramaApi
    @Before fun setup() {
        server = MockWebServer().apply { start() }
        api = DramaApi(OkHttpClient(), server.url("/api/").toString()) { "stable-user" }
    }
    @After fun cleanup() { server.shutdown() }
    private fun response(body: String) { server.enqueue(MockResponse().setBody(body)) }

    @Test fun v2ReadsPreserveEpisodeIdentityCountsCaptionsAndUnknownCategories() = runBlocking {
        val episode = """{"id":"ep-1","episode_no":1,"video_url":"video","like_count":123,"is_liked":true,"play_count":321,"captions":{"en-US":{"url":"sub","format":"vtt"}}}"""
        val drama = """{"id":"drama","title":"Title","total_episodes":2,"type":"new-category","favorite_count":400,"is_favorited":true,"first_episode":$episode,"episodes":[$episode]}"""
        response("""{"code":0,"result":$drama}""")
        val (d, episodes) = api.getDrama("drama", "en-US")
        assertEquals("/api/client/v2/dramas/drama?locale=en-US", server.takeRequest().path)
        assertEquals("new-category", d.typeCode)
        assertEquals(400L, d.favoriteCount)
        assertEquals(true, d.isFavorited)
        assertEquals("ep-1", episodes.single().id)
        assertEquals(123L, episodes.single().likeCount)
        assertEquals(true, episodes.single().isLiked)
        assertEquals("sub", episodes.single().captions["en-US"]!!.url)
        assertEquals(episodes.single(), d.firstEpisode)
        response("""{"code":0,"items":[$drama],"result":{"next_cursor":"next","seed":"seed"}}""")
        assertEquals("ep-1", api.feedDramas().dramas.single().firstEpisode!!.id)
        server.takeRequest().let {
            assertEquals("/api/client/v2/dramas/feed", it.requestUrl!!.encodedPath)
            assertEquals("true", it.requestUrl!!.queryParameter("first_ep"))
            assertEquals("stable-user", it.getHeader("ExternalId"))
        }
        response("""{"code":0,"result":{"items":[$drama],"updated_at":null}}""")
        assertEquals("drama", api.recommendDramas("banner").single().id)
        assertEquals("/api/client/v2/dramas/recommend?type=banner", server.takeRequest().path)
        response("""{"code":0,"items":[$drama]}""")
        api.listDramas(name = "hello")
        server.takeRequest().let {
            assertEquals("/api/client/v2/dramas", it.requestUrl!!.encodedPath)
            assertEquals("hello", it.requestUrl!!.queryParameter("keyword"))
            assertNull(it.requestUrl!!.queryParameter("name"))
            assertNull(it.requestUrl!!.queryParameter("first_ep"))
        }
    }

    @Test fun interactionsUseCorrectGranularityMethodsAndStableIdentity() = runBlocking {
        for (selected in listOf(true, false)) {
            response("""{"code":0,"result":{"favorite_count":9}}""")
            assertEquals(9L, api.setFavorite("drama", selected))
            server.takeRequest().let {
                assertEquals(if (selected) "POST" else "DELETE", it.method)
                assertEquals("/api/client/v2/dramas/drama/favorite", it.path)
                assertEquals("stable-user", it.getHeader("ExternalId"))
            }
            response("""{"code":0,"result":{"like_count":7}}""")
            assertEquals(7L, api.setLike("episode", selected))
            server.takeRequest().let {
                assertEquals(if (selected) "POST" else "DELETE", it.method)
                assertEquals("/api/client/v2/episodes/episode/like", it.path)
            }
        }
        response("""{"code":0,"result":{"play_count":3,"total_play_count":6}}""")
        api.reportPlay("drama", "episode")
        server.takeRequest().let {
            assertEquals("POST", it.method)
            assertEquals("/api/client/v2/dramas/drama/play", it.path)
            assertEquals("episode", JSONObject(it.body.readUtf8()).getString("episode_id"))
        }
    }

    @Test fun playServiceUnavailableDoesNotTriggerOkHttpAutomaticReplay() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503).addHeader("Retry-After", "0"))
        server.enqueue(MockResponse().setBody("""{"code":0,"result":{}}"""))
        try { api.reportPlay("d", "e"); fail("Expected failure") } catch (_: java.io.IOException) { }
        assertEquals(1, server.requestCount)
    }

    @Test fun playRedirectIsNotFollowedOrReplayed() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(307).addHeader("Location", server.url("/retry")))
        try { api.reportPlay("d", "e"); fail("Expected HTTP failure") } catch (_: java.io.IOException) { }
        assertEquals(1, server.requestCount)
    }
}

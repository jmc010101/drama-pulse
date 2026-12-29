package com.kineticafeel.shortdrama.data.net

import com.kineticafeel.shortdrama.BuildConfig
import com.kineticafeel.shortdrama.data.CaptionTrack
import com.kineticafeel.shortdrama.data.Drama
import com.kineticafeel.shortdrama.data.DramaCopyright
import com.kineticafeel.shortdrama.data.DramaFeedPage
import com.kineticafeel.shortdrama.data.DramaType
import com.kineticafeel.shortdrama.data.DramaTypeFilter
import com.kineticafeel.shortdrama.data.Episode
import com.kineticafeel.shortdrama.data.formatDramaCount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.corekit.core.log.CoreLogger
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.logging.HttpLoggingInterceptor
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * 短剧接口客户端：OkHttp（签名拦截器）+ org.json 手解析。
 *
 * 主要接口：列表 `/client/v2/dramas`、随机 Feed `/client/v2/dramas/feed`、推荐 `/client/v2/dramas/recommend`、
 * 详情 `/client/v2/dramas/{id}`。
 * 业务错误（HTTP 200 但 code != 0）与 HTTP 错误都抛 [IOException]，由上层 runCatching 兜。
 */
class DramaApi(
    private val client: OkHttpClient = defaultClient(),
    private val baseUrl: String = ApiConfig.BASE_URL,
    private val externalId: () -> String? = { DramaIdentity.current() },
) {

    /**
     * 短剧列表。
     * @param name          非空时使用 V2 keyword 搜索
     * @param locale        返回标题、简介和封面使用的语言代码
     * @param contentType   短剧类型筛选；ALL 不传 type，返回真人剧 + 漫剧
     */
    suspend fun listDramas(
        offset: Int = 0,
        limit: Int = 20,
        name: String? = null,
        locale: String? = null,
        contentType: DramaTypeFilter = DramaTypeFilter.ALL,
    ): List<Drama> = withContext(Dispatchers.IO) {
        val url = baseUrl.toHttpUrl()
            .newBuilder()
            .addPathSegments("client/v2/dramas")
            .addQueryParameter("offset", offset.toString())
            .addQueryParameter("limit", limit.toString())
            .apply {
                name?.takeIf { it.isNotBlank() }?.let { addQueryParameter("keyword", it) }
                locale?.takeIf { it.isNotBlank() }?.let { addQueryParameter("locale", it) }
                contentType.wire.takeIf { it.isNotBlank() }?.let { addQueryParameter("type", it) }
            }
            .build()
            .toString()
        val items = get(endpoint = "list", url = url).optJSONArray("items") ?: return@withContext emptyList()
        val dramas = (0 until items.length()).map { parseDrama(items.getJSONObject(it)) }
        CoreLogger.d(
            "$LOG: list parsed count=${dramas.size}, offset=$offset, limit=$limit, " +
                "name=${name.orEmpty()}, locale=${locale.orEmpty()}, " +
                "contentType=${contentType.name}"
        )
        dramas
    }

    /**
     * 随机短剧 Feed，用于 For u 无限刷剧。
     * @param cursor 上一页返回的 next_cursor；首次请求传 null
     * @param firstEp true 时返回 first_episode（且仅返回有可播首集的剧）
     * @param locale 返回标题、简介和封面使用的语言代码
     * @param contentType 短剧类型筛选；ALL 不传 type，返回真人剧 + 漫剧
     */
    suspend fun feedDramas(
        limit: Int = 20,
        cursor: String? = null,
        firstEp: Boolean = true,
        locale: String? = null,
        contentType: DramaTypeFilter = DramaTypeFilter.ALL,
    ): DramaFeedPage = withContext(Dispatchers.IO) {
        val url = baseUrl.toHttpUrl()
            .newBuilder()
            .addPathSegments("client/v2/dramas/feed")
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("first_ep", firstEp.toString())
            .apply {
                cursor?.takeIf { it.isNotBlank() }?.let { addQueryParameter("cursor", it) }
                locale?.takeIf { it.isNotBlank() }?.let { addQueryParameter("locale", it) }
                when (contentType) {
                    DramaTypeFilter.COMIC -> addQueryParameter("exclude_type", "live")
                    DramaTypeFilter.LIVE -> addQueryParameter("exclude_type", "comic")
                    DramaTypeFilter.ALL -> Unit
                }
            }
            .build()
            .toString()
        val json = get(endpoint = "feed", url = url)
        val items = json.optJSONArray("items")
        val dramas = if (items == null) {
            emptyList()
        } else {
            (0 until items.length()).map { parseDrama(items.getJSONObject(it)) }
        }
        val meta = json.optJSONObject("result")
        val page = DramaFeedPage(
            dramas = dramas,
            nextCursor = meta?.stringOrEmpty("next_cursor")?.takeIf { it.isNotBlank() },
            seed = meta?.stringOrEmpty("seed")?.takeIf { it.isNotBlank() },
            total = json.optInt("total", dramas.size),
        )
        CoreLogger.d(
            "$LOG: feed parsed count=${page.dramas.size}, limit=$limit, " +
                "nextCursor=${!page.nextCursor.isNullOrBlank()}, locale=${locale.orEmpty()}, " +
                "contentType=${contentType.name}"
        )
        page
    }

    /** 推荐短剧，按 OMS 推荐组配置顺序返回。 */
    suspend fun recommendDramas(type: String, locale: String? = null): List<Drama> = withContext(Dispatchers.IO) {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("client/v2/dramas/recommend")
            .addQueryParameter("type", type)
            .apply { locale?.takeIf { it.isNotBlank() }?.let { addQueryParameter("locale", it) } }
            .build().toString()
        val items = get(endpoint = "recommend", url = url).optJSONObject("result")?.optJSONArray("items") ?: return@withContext emptyList()
        val dramas = (0 until items.length()).map { parseDrama(items.getJSONObject(it)) }
        CoreLogger.d("$LOG: recommend parsed count=${dramas.size}, type=$type")
        dramas
    }

    /** 短剧详情，返回 (drama, episodes)。episodes 按集号升序、过滤掉无 video_url 的集。 */
    suspend fun getDrama(id: String, locale: String? = null): Pair<Drama, List<Episode>> = withContext(Dispatchers.IO) {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("client/v2/dramas")
            .addPathSegment(id)
            .apply { locale?.takeIf { it.isNotBlank() }?.let { addQueryParameter("locale", it) } }
            .build().toString()
        val result = get(endpoint = "detail", url = url).optJSONObject("result")
            ?: throw IOException("详情返回缺少 result")
        val drama = parseDrama(result)
        val epsArr = result.optJSONArray("episodes")
        val episodes = buildList {
            if (epsArr != null) for (i in 0 until epsArr.length()) {
                val e = epsArr.getJSONObject(i)
                val videoUrl = e.stringOrEmpty("video_url")
                if (videoUrl.isNotBlank()) {
                    add(
                        parseEpisode(e, id)
                    )
                }
            }
        }.sortedBy { it.index }
        CoreLogger.d("$LOG: detail parsed id=$id, title=${drama.title}, episodeCount=${episodes.size}")
        drama to episodes
    }

    /** 发签名 GET，校验 HTTP 与业务 code，返回外层 JSON。 */
    private fun get(endpoint: String, url: String): JSONObject {
        CoreLogger.d("$LOG: $endpoint request GET $url")
        client.newCall(requestBuilder(url).get().build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            CoreLogger.d("$LOG: $endpoint response http=${resp.code}, body=${body.take(MAX_LOG_BODY)}")
            if (!resp.isSuccessful) {
                CoreLogger.w("$LOG: $endpoint HTTP error code=${resp.code}, body=${body.take(500)}")
                throw IOException("HTTP ${resp.code}: ${body.take(200)}")
            }
            val json = JSONObject(body)
            val code = json.optInt("code", 0)
            if (code != 0) {
                CoreLogger.w("$LOG: $endpoint business error code=$code, message=${json.optString("message")}")
                throw DramaApiException(code, json.optString("message"))
            }
            return json
        }
    }

    private fun parseDrama(o: JSONObject): Drama {
        val firstEpisode = o.optJSONObject("first_episode")
        val firstUrl = firstEpisode?.stringOrEmpty("video_url")?.takeIf { it.isNotBlank() }
        return Drama(
            id = o.getString("id"),
            title = o.stringOrEmpty("title"),
            episodes = o.optInt("total_episodes"),
            cover = o.stringOrEmpty("cover"),
            description = o.stringOrEmpty("description"),
            type = DramaType.fromWire(o.stringOrEmpty("type")),
            copyright = DramaCopyright.fromWire(o.stringOrEmpty("copyright")),
            firstEpisodeUrl = firstUrl,
            firstEpisodeCaptions = firstEpisode?.parseCaptions().orEmpty(),
            locale = o.stringOrEmpty("locale").takeIf { it.isNotBlank() },
            favoriteCount = o.nullableLong("favorite_count"),
            isFavorited = o.nullableBoolean("is_favorited"),
            favorites = o.nullableLong("favorite_count")?.toString().orEmpty(),
            views = formatDramaCount(o.nullableLong("total_play_count")),
            genres = o.optJSONArray("tags")?.let { tags ->
                (0 until tags.length()).mapNotNull { index ->
                    (tags.opt(index) as? String)?.trim()?.takeIf { it.isNotEmpty() }
                }.distinct()
            }.orEmpty(),
            firstEpisode = firstEpisode?.let { parseEpisode(it, o.getString("id")) },
            typeCode = o.stringOrEmpty("type").takeIf { it.isNotBlank() },
        )
    }

    private fun parseEpisode(o: JSONObject, dramaId: String) = Episode(
        dramaId = dramaId,
        index = o.optInt("episode_no", 1),
        videoUrl = o.stringOrEmpty("video_url"),
        captions = o.parseCaptions(),
        id = o.stringOrEmpty("id").takeIf { it.isNotBlank() },
        likeCount = o.nullableLong("like_count"),
        isLiked = o.nullableBoolean("is_liked"),
        playCount = o.nullableLong("play_count"),
    )

    private fun JSONObject.nullableLong(key: String): Long? =
        if (!has(key) || isNull(key)) null else getLong(key).coerceAtLeast(0)

    private fun JSONObject.nullableBoolean(key: String): Boolean? =
        if (!has(key) || isNull(key)) null else getBoolean(key)

    private fun requestBuilder(url: String): Request.Builder = Request.Builder().url(url).apply {
        externalId()?.takeIf { it.isNotBlank() }?.let { header("ExternalId", it) }
    }

    suspend fun setFavorite(dramaId: String, selected: Boolean): Long =
        mutate("dramas/$dramaId/favorite", selected).getLong("favorite_count").coerceAtLeast(0)

    suspend fun setLike(episodeId: String, selected: Boolean): Long =
        mutate("episodes/$episodeId/like", selected).getLong("like_count").coerceAtLeast(0)

    private suspend fun mutate(path: String, selected: Boolean): JSONObject = withContext(Dispatchers.IO) {
        check(!externalId().isNullOrBlank()) { "Missing stable drama user identity" }
        val request = requestBuilder(baseUrl.toHttpUrl().newBuilder().addPathSegments("client/v2/$path").build().toString())
        if (selected) request.post(ByteArray(0).toRequestBody()) else request.delete()
        executeMutation(client, request.build())
    }

    /** Non-idempotent: never retry a play request after an ambiguous network failure. */
    suspend fun reportPlay(dramaId: String, episodeId: String) = withContext(Dispatchers.IO) {
        val url = baseUrl.toHttpUrl().newBuilder().addPathSegments("client/v2/dramas")
            .addPathSegment(dramaId).addPathSegment("play").build().toString()
        val body = JSONObject().put("episode_id", episodeId).toString().toRequestBody("application/json".toMediaType())
        val sent = java.util.concurrent.atomic.AtomicBoolean(false)
        val once = client.newBuilder().retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false)
            .addNetworkInterceptor { chain ->
                // Also blocks OkHttp's automatic follow-up for 503 + Retry-After: 0.
                if (!sent.compareAndSet(false, true)) throw IOException("Play report cannot be replayed")
                chain.proceed(chain.request())
            }.build()
        executeMutation(once, requestBuilder(url).post(body).build())
        Unit
    }

    private fun executeMutation(http: OkHttpClient, request: Request): JSONObject {
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val json = JSONObject(response.body?.string().orEmpty())
            val code = json.optInt("code", 0)
            if (code != 0) throw DramaApiException(code, json.optString("message"))
            return json.getJSONObject("result")
        }
    }

    /** org.json 的 optString 对 JSON null 会回 "null" 字符串，这里统一成空串。 */
    private fun JSONObject.stringOrEmpty(key: String): String =
        if (isNull(key)) "" else optString(key)

    private fun JSONObject.parseCaptions(): Map<String, CaptionTrack> {
        val captionsJson = optJSONObject("captions") ?: return emptyMap()
        return buildMap {
            val keys = captionsJson.keys()
            while (keys.hasNext()) {
                val languageTag = keys.next()
                val caption = captionsJson.optJSONObject(languageTag) ?: continue
                val url = caption.stringOrEmpty("url")
                if (url.isBlank()) continue
                put(
                    languageTag,
                    CaptionTrack(
                        url = url,
                        format = caption.stringOrEmpty("format"),
                    )
                )
            }
        }
    }

    companion object {
        private const val LOG = "DramaApi"
        private const val MAX_LOG_BODY = 4000

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .addInterceptor(SignInterceptor())
            .apply {
                if (BuildConfig.FLAVOR == "dev") {
                    addInterceptor(HttpLoggingInterceptor().setLevel(HttpLoggingInterceptor.Level.BASIC))
                }
            }
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}

internal class DramaApiException(val code: Int, val apiMessage: String) :
    IOException("接口错误 code=$code: $apiMessage") {
    val isUnsupportedLocale: Boolean
        get() = code == 42200 && apiMessage.contains("不支持的语言代码")
}

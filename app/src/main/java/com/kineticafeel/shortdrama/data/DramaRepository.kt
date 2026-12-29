package com.kineticafeel.shortdrama.data

import android.content.Context
import com.kineticafeel.shortdrama.data.net.DramaApi
import com.kineticafeel.shortdrama.data.net.DramaApiException
import com.kineticafeel.shortdrama.data.net.ApiConfig
import com.kineticafeel.shortdrama.data.net.DramaIdentity
import com.kineticafeel.shortdrama.data.db.AppDatabase
import com.kineticafeel.shortdrama.data.db.DramaStateEntity
import java.io.File
import org.json.JSONArray
import com.kineticafeel.shortdrama.i18n.currentAppLanguage
import com.kineticafeel.shortdrama.i18n.resolveDramaLocale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.corekit.core.controller.ChannelUserController

internal data class ContinueWatchingTarget(val dramaId: String, val episode: Int)

/** Network responses plus memory/disk snapshots, isolated by language, region and content channel. */
class DramaRepository internal constructor(
    private val api: DramaApi,
    private val localeResolver: (String?) -> String = ::resolveDramaLocale,
    private val channelProvider: () -> ChannelUserController.UserChannelType = DramaContentChannelController::currentChannel,
    @Volatile private var diskCache: DramaDiskCache? = null,
    @Volatile private var recommendationHistory: ForYouRecommendationHistory? = null,
) {
    private data class ContentKey(val id: String, val locale: String, val channel: ChannelUserController.UserChannelType)
    private data class CursorKey(val cursor: String, val locale: String, val channel: ChannelUserController.UserChannelType)
    private data class LocalizedResult<T>(val value: T, val locale: String)
    private class HomePager(var locale: String) {
        val owned = mutableListOf<Drama>()
        var rawOffset = 0
        var exhausted = false
    }

    private val dramaCache = ConcurrentHashMap<ContentKey, Drama>()
    private val episodeCache = ConcurrentHashMap<ContentKey, List<Episode>>()
    private val feedCursorLocales = ConcurrentHashMap<CursorKey, String>()
    private val unsupportedLocales = ConcurrentHashMap.newKeySet<String>()
    private val homeMutex = Mutex()
    private val homePagers = mutableMapOf<Pair<String, ChannelUserController.UserChannelType>, HomePager>()
    private var textCatalog: DramaTextCatalog? = null
    private var appContext: Context? = null
    private var engagement: EngagementRepository? = null

    /** 首页/详情「猜你喜欢」；语言不可用或内容为空时回退英语。 */
    suspend fun homeFeed(limit: Int = 50, locale: String? = null): List<Drama> {
        if (limit <= 0) return emptyList()
        val requested = requestLocale(locale)
        val channel = channelProvider()
        val result = withLocaleFallback(requested, isEmpty = { it.isEmpty() }) { effective ->
            if (channel == ChannelUserController.UserChannelType.NATURAL) {
                loadOwnedList(limit = limit, locale = effective)
            } else {
                api.listDramas(offset = 0, limit = limit, locale = effective)
            }
        }
        result.value.forEach { engagement?.acceptRemote(it) }
        diskCache?.write(snapshotKey("homeFeed", requested, channel, limit), DramaSnapshot(result.value, result.locale))
        return result.value.cached(requested, channel).localized(locale)
    }

    /** 首页分页沿用第一页实际使用的语言，避免回退后分页混入另一语种。 */
    suspend fun homePage(offset: Int, limit: Int = 20, locale: String? = null): List<Drama> {
        if (limit <= 0) return emptyList()
        val requested = requestLocale(locale)
        val channel = channelProvider()
        val safeOffset = offset.coerceAtLeast(0)
        return homeMutex.withLock {
            val key = requested to channel
            if (safeOffset == 0) homePagers[key] = HomePager(requested)
            var pager = homePagers.getOrPut(key) { HomePager(requested) }
            val result = withLocaleFallback(
                pager.locale,
                allowFallback = safeOffset == 0,
                isEmpty = { it.isEmpty() },
            ) { effective ->
                if (pager.locale != effective) {
                    pager = HomePager(effective)
                    homePagers[key] = pager
                }
                if (channel == ChannelUserController.UserChannelType.NATURAL) {
                    loadOwnedHomePage(safeOffset, limit, pager)
                } else {
                    api.listDramas(offset = safeOffset, limit = limit, locale = effective)
                }
            }
            result.value.forEach { engagement?.acceptRemote(it) }
            diskCache?.write(snapshotKey("home", requested, channel, safeOffset, limit), DramaSnapshot(result.value, result.locale))
            result.value.cached(requested, channel).localized(locale)
        }
    }

    internal suspend fun resolveContinueWatchingTarget(
        locale: String,
        latest: DramaStateEntity?,
    ): ContinueWatchingTarget? {
        if (latest != null) return ContinueWatchingTarget(latest.dramaId, latest.lastEpisodeIndex)
        val drama = cachedHomePage(locale = locale)?.firstOrNull()
            ?: homePage(offset = 0, locale = locale).firstOrNull()
        return drama?.let { ContinueWatchingTarget(it.id, episode = 1) }
    }

    /** 随机分页绑定 cursor 的实际语言；只在首次请求时尝试英语兜底。 */
    suspend fun forYouFeedPage(
        limit: Int = 20,
        cursor: String? = null,
        locale: String? = null,
    ): DramaFeedPage {
        val requested = requestLocale(locale)
        val channel = channelProvider()
        val effective = cursor?.let { feedCursorLocales[CursorKey(it, requested, channel)] } ?: requested
        val result = withLocaleFallback(
            effective,
            allowFallback = cursor == null && limit > 0,
            isEmpty = { it.dramas.isEmpty() && it.nextCursor.isNullOrBlank() },
        ) { contentLocale ->
            if (channel == ChannelUserController.UserChannelType.NATURAL) {
                loadOwnedForYouPage(limit = limit, cursor = cursor, locale = contentLocale)
            } else {
                api.feedDramas(limit = limit, cursor = cursor, firstEp = true, locale = contentLocale)
            }
        }
        val page = result.value
        page.dramas.forEach { engagement?.acceptRemote(it) }
        page.nextCursor?.let { feedCursorLocales[CursorKey(it, requested, channel)] = result.locale }
        diskCache?.write(snapshotKey("feed", requested, channel, limit, cursor),
            DramaSnapshot(page.dramas, result.locale, nextCursor = page.nextCursor, seed = page.seed, total = page.total))
        return page.copy(dramas = page.dramas.cached(requested, channel).localized(locale))
    }

    /** Only the initial page uses recommendations. The disk snapshot and cursor remain pure Feed. */
    internal suspend fun forYouInitialPage(limit: Int = 20, locale: String? = null): ForYouInitialPage = coroutineScope {
        val history = recommendationHistory
        val channel = channelProvider()
        val recommendations = async {
            optionalRecommendation {
                if (history == null) return@optionalRecommendation null
                val result = withLocaleFallback(requestLocale(locale), isEmpty = { it.isEmpty() }) { effective ->
                    api.recommendDramas(type = "recommend", locale = effective)
                        .filter { isDramaVisibleForChannel(it.copyright, channel) }
                }
                val started = history.startedIds()
                result.copy(value = result.value.distinctBy { it.id }.filterNot { it.id in started })
            }
        }
        val feed = forYouFeedPage(limit = limit, locale = locale)
        val recommended = recommendations.await() ?: return@coroutineScope ForYouInitialPage(feed, emptySet())
        val permits = Semaphore(3)
        val prepared = recommended.value.map { drama ->
            async {
                permits.withPermit {
                    optionalRecommendation {
                        val feedDrama = feed.dramas.firstOrNull { it.id == drama.id }
                        var episode = drama.firstEpisode ?: feedDrama?.firstEpisode
                        var cover = drama.cover.ifBlank { feedDrama?.cover.orEmpty() }
                        if (episode?.videoUrl.isNullOrBlank() || cover.isBlank()) {
                            val cached = optionalRecommendation { cachedDetail(drama.id, locale = recommended.locale) }
                            if (cached != null) {
                                if (!isDramaVisibleForChannel(cached.first.copyright, channel)) return@optionalRecommendation null
                                cover = cover.ifBlank { cached.first.cover }
                                if (episode?.videoUrl.isNullOrBlank()) {
                                    episode = cached.second.firstOrNull { it.index == 1 && it.videoUrl.isNotBlank() }
                                }
                            }
                        }
                        if (episode?.videoUrl.isNullOrBlank() || cover.isBlank()) {
                            // One detail request can supply both fields. A cover-only failure must
                            // not discard a recommendation that already has a playable episode.
                            val details = optionalRecommendation {
                                detail(drama.id, locale = recommended.locale, forceRefresh = true)
                            }
                            if (details != null) {
                                if (!isDramaVisibleForChannel(details.first.copyright, channel)) return@optionalRecommendation null
                                cover = cover.ifBlank { details.first.cover }
                                if (episode?.videoUrl.isNullOrBlank()) {
                                    episode = details.second.firstOrNull { it.index == 1 && it.videoUrl.isNotBlank() }
                                }
                            }
                        }
                        val first = episode?.takeIf { it.index == 1 && it.videoUrl.isNotBlank() }
                            ?: return@optionalRecommendation null
                        drama.copy(cover = cover, firstEpisode = first, firstEpisodeUrl = first.videoUrl, firstEpisodeCaptions = first.captions)
                    }
                }
            }
        }.awaitAll().filterNotNull()
        // Another screen may have started playback while these requests were in flight.
        val started = optionalRecommendation { history?.startedIds() } ?: return@coroutineScope ForYouInitialPage(feed, emptySet())
        val fresh = prepared.filterNot { it.id in started }
        fresh.forEach { engagement?.acceptRemote(it) }
        val localized = fresh.cached(requestLocale(locale), channel).localized(locale)
        ForYouInitialPage(
            feed.copy(dramas = (localized + feed.dramas).distinctBy { it.id }),
            fresh.mapTo(mutableSetOf()) { it.id },
        )
    }

    internal suspend fun recordForYouRecommendationStarted(dramaId: String) {
        recommendationHistory?.recordStarted(dramaId)
    }

    private suspend fun <T> optionalRecommendation(block: suspend () -> T): T? = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null // An optional recommendation must not prevent the Feed from loading.
    }

    /** 推荐池不存在或当前渠道没有可见推荐时，回退英语推荐池。 */
    suspend fun banners(limit: Int = 10, locale: String? = null): List<Drama> {
        if (limit <= 0) return emptyList()
        val requested = requestLocale(locale)
        val channel = channelProvider()
        val result = withLocaleFallback(requested, isEmpty = { it.isEmpty() }) { effective ->
            api.recommendDramas(type = "banner", locale = effective)
                .filter { isDramaVisibleForChannel(it.copyright, channel) }
                .take(limit)
        }
        result.value.forEach { engagement?.acceptRemote(it) }
        diskCache?.write(snapshotKey("banners", requested, channel, limit), DramaSnapshot(result.value, result.locale))
        return result.value.cached(requested, channel).localized(locale)
    }

    /** 搜索仅在语言不支持时回退；没有匹配结果不代表该语种没有内容。 */
    suspend fun search(name: String, limit: Int = 30, locale: String? = null): List<Drama> {
        if (limit <= 0) return emptyList()
        val requested = requestLocale(locale)
        val channel = channelProvider()
        val result = withLocaleFallback(requested) { effective ->
            if (channel == ChannelUserController.UserChannelType.NATURAL) {
                loadOwnedList(limit = limit, name = name, locale = effective)
            } else {
                api.listDramas(offset = 0, limit = limit, name = name, locale = effective)
            }
        }
        result.value.forEach { engagement?.acceptRemote(it) }
        diskCache?.write(snapshotKey("search", requested, channel, name, limit), DramaSnapshot(result.value, result.locale))
        return result.value.cached(requested, channel).localized(locale)
    }

    /** Existing callers still receive one result. Screens can read cachedDetail then force a refresh. */
    suspend fun detail(id: String, locale: String? = null, forceRefresh: Boolean = false): Pair<Drama, List<Episode>> {
        if (!forceRefresh) cachedDetail(id, locale)?.let { return it }
        val requested = requestLocale(locale)
        val channel = channelProvider()
        val key = ContentKey(id, requested, channel)
        val diskKey = snapshotKey("detail", requested, channel, id)
        val result = try {
            withLocaleFallback(requested) { api.getDrama(id, locale = it) }
        } catch (error: DramaApiException) {
            if (error.code == 40402) {
                dramaCache.remove(key)
                episodeCache.remove(key)
                diskCache?.remove(diskKey)
            }
            throw error
        }
        val (drama, episodes) = result.value
        engagement?.acceptRemote(drama, episodes)
        dramaCache[key] = drama
        episodeCache[key] = episodes
        diskCache?.write(diskKey, DramaSnapshot(listOf(drama), result.locale, episodes = episodes))
        return drama.localized(locale) to episodes
    }

    fun cachedDrama(id: String, locale: String? = null): Drama? =
        dramaCache[ContentKey(id, requestLocale(locale), channelProvider())]?.localized(locale)

    suspend fun cachedDetail(id: String, locale: String? = null): Pair<Drama, List<Episode>>? {
        val requested = requestLocale(locale)
        val channel = channelProvider()
        val key = ContentKey(id, requested, channel)
        val drama = dramaCache[key]
        val episodes = episodeCache[key]
        if (drama != null && episodes != null) return drama.localized(locale) to episodes
        val snapshot = diskCache?.read(snapshotKey("detail", requested, channel, id)) ?: return null
        val storedDrama = snapshot.dramas.singleOrNull()?.takeIf { it.id == id } ?: return null
        dramaCache[key] = storedDrama
        episodeCache[key] = snapshot.episodes
        return storedDrama.localized(locale) to snapshot.episodes
    }

    suspend fun cachedHomePage(limit: Int = 20, locale: String? = null): List<Drama>? =
        cachedList("home", locale, 0, limit)

    suspend fun cachedBanners(limit: Int = 10, locale: String? = null): List<Drama>? =
        cachedList("banners", locale, limit)

    suspend fun cachedHomeFeed(limit: Int = 50, locale: String? = null): List<Drama>? =
        cachedList("homeFeed", locale, limit)

    suspend fun cachedSearch(name: String, limit: Int = 30, locale: String? = null): List<Drama>? =
        cachedList("search", locale, name, limit)

    /** Display-only preview: never restore an old random-feed cursor into a new session. */
    suspend fun cachedForYouFeedPage(limit: Int = 20, locale: String? = null): DramaFeedPage? {
        val requested = requestLocale(locale)
        val channel = channelProvider()
        val snapshot = diskCache?.read(snapshotKey("feed", requested, channel, limit, null)) ?: return null
        return DramaFeedPage(snapshot.dramas.cached(requested, channel).localized(locale), null, null, snapshot.total)
    }

    private suspend fun cachedList(kind: String, locale: String?, vararg args: Any?): List<Drama>? {
        val requested = requestLocale(locale)
        val channel = channelProvider()
        val snapshot = diskCache?.read(snapshotKey(kind, requested, channel, *args)) ?: return null
        return snapshot.dramas.cached(requested, channel).localized(locale)
    }

    private fun snapshotKey(kind: String, locale: String, channel: ChannelUserController.UserChannelType, vararg args: Any?): String =
        JSONArray(listOf(kind, locale, channel.name) + args.toList()).toString()

    private suspend fun loadOwnedHomePage(offset: Int, limit: Int, pager: HomePager): List<Drama> {
        val targetSize = offset + limit
        while (pager.owned.size < targetSize && !pager.exhausted) {
            val batch = api.listDramas(
                offset = pager.rawOffset,
                limit = MAX_API_PAGE_SIZE,
                locale = pager.locale,
            )
            pager.rawOffset += batch.size
            pager.owned += batch.filter {
                isDramaVisibleForChannel(it.copyright, ChannelUserController.UserChannelType.NATURAL)
            }
            pager.exhausted = batch.size < MAX_API_PAGE_SIZE
        }
        return pager.owned.drop(offset).take(limit)
    }

    private suspend fun loadOwnedList(limit: Int, locale: String, name: String? = null): List<Drama> {
        val owned = mutableListOf<Drama>()
        var rawOffset = 0
        var exhausted = false
        while (owned.size < limit && !exhausted) {
            val batch = api.listDramas(
                offset = rawOffset,
                limit = MAX_API_PAGE_SIZE,
                name = name,
                locale = locale,
            )
            rawOffset += batch.size
            owned += batch.filter {
                isDramaVisibleForChannel(it.copyright, ChannelUserController.UserChannelType.NATURAL)
            }
            exhausted = batch.size < MAX_API_PAGE_SIZE
        }
        return owned.take(limit)
    }

    private suspend fun loadOwnedForYouPage(limit: Int, cursor: String?, locale: String): DramaFeedPage {
        if (limit <= 0) return DramaFeedPage(emptyList(), cursor, null, 0)
        val owned = mutableListOf<Drama>()
        val seenCursors = mutableSetOf<String>()
        var requestCursor = cursor
        var nextCursor = cursor
        var seed: String? = null
        var total = 0
        var scannedPages = 0
        while (owned.size < limit && scannedPages < MAX_OWNED_FEED_SCAN_PAGES) {
            val page = api.feedDramas(limit = MAX_API_PAGE_SIZE, cursor = requestCursor, firstEp = true, locale = locale)
            scannedPages++
            if (seed == null) seed = page.seed
            total = page.total
            owned += page.dramas.filter {
                isDramaVisibleForChannel(it.copyright, ChannelUserController.UserChannelType.NATURAL)
            }
            nextCursor = page.nextCursor
            val canContinue = page.dramas.isNotEmpty() &&
                !nextCursor.isNullOrBlank() &&
                nextCursor != requestCursor &&
                seenCursors.add(nextCursor)
            if (!canContinue) break
            requestCursor = nextCursor
        }
        // 不截断多收集的 owned，避免 cursor 前进后丢掉内容。
        return DramaFeedPage(dramas = owned, nextCursor = nextCursor, seed = seed, total = total)
    }

    private suspend fun <T> withLocaleFallback(
        locale: String,
        allowFallback: Boolean = true,
        isEmpty: (T) -> Boolean = { false },
        load: suspend (String) -> T,
    ): LocalizedResult<T> {
        currentCoroutineContext().ensureActive()
        val canFallback = allowFallback && locale != ENGLISH_LOCALE
        if (canFallback && locale in unsupportedLocales) {
            return LocalizedResult(load(ENGLISH_LOCALE), ENGLISH_LOCALE)
        }
        try {
            val value = load(locale)
            currentCoroutineContext().ensureActive()
            if (!canFallback || !isEmpty(value)) return LocalizedResult(value, locale)
        } catch (error: DramaApiException) {
            currentCoroutineContext().ensureActive()
            // 42200 也用于无效 cursor 等参数，不能把这些错误当作语言不支持。
            if (!canFallback || !error.isUnsupportedLocale) throw error
            unsupportedLocales.add(locale)
        }
        currentCoroutineContext().ensureActive()
        return LocalizedResult(load(ENGLISH_LOCALE), ENGLISH_LOCALE)
    }

    private fun requestLocale(locale: String?): String =
        localeResolver(locale ?: appContext?.currentAppLanguage()?.tag)

    private fun List<Drama>.cached(locale: String, channel: ChannelUserController.UserChannelType): List<Drama> =
        onEach { incoming ->
            dramaCache.compute(ContentKey(incoming.id, locale, channel)) { _, old ->
                incoming.copy(
                    firstEpisode = incoming.firstEpisode ?: old?.firstEpisode,
                    firstEpisodeUrl = incoming.firstEpisodeUrl ?: old?.firstEpisodeUrl,
                    firstEpisodeCaptions = incoming.firstEpisodeCaptions.ifEmpty { old?.firstEpisodeCaptions.orEmpty() },
                    genres = incoming.genres.ifEmpty { old?.genres.orEmpty() },
                    favoriteCount = incoming.favoriteCount ?: old?.favoriteCount,
                    isFavorited = incoming.isFavorited ?: old?.isFavorited,
                )
            }
        }

    private fun attachContext(context: Context) {
        appContext = context.applicationContext
        engagement = EngagementRepository.get(context)
        if (recommendationHistory == null) synchronized(this) {
            if (recommendationHistory == null) {
                DramaIdentity.initialize(context)
                val owner = cacheHash("${ApiConfig.BASE_URL}|${ApiConfig.APP_ID}|${requireNotNull(DramaIdentity.current())}")
                recommendationHistory = ForYouRecommendationHistory(AppDatabase.get(context).recommendationHistoryDao(), owner)
            }
        }
        if (diskCache == null) synchronized(this) {
            if (diskCache == null) {
                try {
                    val namespace = cacheHash("${ApiConfig.BASE_URL}|${ApiConfig.APP_ID}")
                    diskCache = DramaDiskCache(File(context.applicationContext.noBackupFilesDir, "drama_responses/$namespace"))
                } catch (_: Exception) {
                    // Storage initialization is optional too; network requests must remain usable.
                }
            }
        }
        if (textCatalog == null) textCatalog = DramaTextCatalog.get(context)
    }

    private fun Drama.localized(locale: String?): Drama = textCatalog?.localize(this, locale) ?: this
    private fun List<Drama>.localized(locale: String?): List<Drama> = map { it.localized(locale) }

    companion object {
        private const val ENGLISH_LOCALE = "en-US"
        private const val MAX_API_PAGE_SIZE = 100
        private const val MAX_OWNED_FEED_SCAN_PAGES = 10
        @Volatile private var instance: DramaRepository? = null

        fun get(context: Context? = null): DramaRepository {
            val repo = instance ?: synchronized(this) {
                instance ?: DramaRepository(DramaApi()).also { instance = it }
            }
            context?.let(repo::attachContext)
            return repo
        }
    }
}

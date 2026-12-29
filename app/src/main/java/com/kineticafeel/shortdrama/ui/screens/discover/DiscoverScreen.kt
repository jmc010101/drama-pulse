package com.kineticafeel.shortdrama.ui.screens.discover

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toRect
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.analytics.TrackReelPerksPage
import com.kineticafeel.shortdrama.config.LocalMoneyEnabled
import com.kineticafeel.shortdrama.data.Drama
import com.kineticafeel.shortdrama.data.DramaContentChannelController
import com.kineticafeel.shortdrama.data.DramaRepository
import com.kineticafeel.shortdrama.i18n.dramaLocale
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.ui.components.BalanceTipBubble
import com.kineticafeel.shortdrama.ui.components.BalanceTipController
import com.kineticafeel.shortdrama.ui.components.BannerCarousel
import com.kineticafeel.shortdrama.ui.components.BrandWordmark
import com.kineticafeel.shortdrama.ui.components.WalletBadge
import com.kineticafeel.shortdrama.ui.components.coinCount
import com.kineticafeel.shortdrama.ui.components.formatCashBalance
import com.kineticafeel.shortdrama.data.economy.RewardWallet
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.ui.navigation.LocalSelectTab
import com.kineticafeel.shortdrama.ui.navigation.TAB_KEY_TASKS
import com.kineticafeel.shortdrama.ui.components.DramaCard
import com.kineticafeel.shortdrama.ui.components.HomeTreasureChestButton
import com.kineticafeel.shortdrama.ui.components.LocalHomeTreasureChestController
import com.kineticafeel.shortdrama.ui.components.rememberBalanceTipController
import com.kineticafeel.shortdrama.ui.guide.HighlightInset
import com.kineticafeel.shortdrama.ui.guide.HomeGuideRequest
import com.kineticafeel.shortdrama.ui.guide.LocalHomeGuideController
import com.kineticafeel.shortdrama.ui.guide.homeGuideHintText
import com.kineticafeel.shortdrama.ui.guide.homeGuideScrollDistance
import com.kineticafeel.shortdrama.ui.modifier.enterOnVisible
import com.kineticafeel.shortdrama.ui.navigation.LocalAppNavigator
import com.kineticafeel.shortdrama.ui.navigation.LocalHomeRefreshTick
import com.kineticafeel.shortdrama.ui.navigation.LocalTabVisible
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.theme.BackgroundBlack
import com.kineticafeel.shortdrama.ui.theme.ScrimBlack50
import com.kineticafeel.shortdrama.ui.theme.ScrimBlack70
import com.kineticafeel.shortdrama.ui.theme.SearchHint
import com.kineticafeel.shortdrama.ui.theme.TextSecondary
import com.kineticafeel.shortdrama.ui.theme.WhiteAlpha10
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** 首页列表每页条数。 */
private const val PAGE_SIZE = 20

/** 首页卡片与顶栏左右外边距，对应 Figma 首页节点 7067:107。 */
private val HORIZONTAL_MARGIN = 16.dp

/** 卡片行间距，对应 Figma 首页 7067:145 的 12dp。 */
private val ROW_SPACING = 12.dp

/** Banner 底到首行卡片的间距（设计稿 16，按需求收窄到 8）。 */
private val BANNER_BOTTOM_GAP = 8.dp

/** Figma 首页 7067:145：三列卡片宽 116dp，列间 12dp。 */
private val CARD_COLUMN_GAP = 12.dp

/**
 * 让内容无视所在格子的左右内边距，满铺到屏幕两侧边缘。
 *
 * LazyVerticalGrid 的跨列项仍被夹在 contentPadding 之内，单纯 requiredWidth(屏宽) 会在右侧差一个
 * 边距。这里故意把宽度撑到「屏宽 + 左右各一个边距」再左移一个边距，让 Banner 两侧都溢出屏幕、
 * 由网格裁掉多出的部分，从而严丝合缝贴边。Banner 封面是 ZOOM 裁剪，多出的 [horizontal] 不可见。
 */
private fun Modifier.fullBleed(horizontal: Dp): Modifier = composed {
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    requiredWidth(screenWidth + horizontal * 2).offset(x = -horizontal)
}

/**
 * 让节点在布局里少占 [amount] 高度（不裁剪内容，只压缩它与下个元素之间的间距）。
 *
 * 用于把 Banner→首行的间距压到比网格 verticalArrangement（[ROW_SPACING]）更小：
 * 网格在两行之间固定塞 [ROW_SPACING]，无法用正向 Spacer 减到它以下，于是让 Banner
 * 少占这点高度、首行上移补偿。Banner 底部是渐隐到背景色的过渡区，少占几 dp 不可见。
 */
private fun Modifier.consumeBottom(amount: Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val reduce = amount.roundToPx().coerceIn(0, placeable.height)
    layout(placeable.width, placeable.height - reduce) { placeable.place(0, 0) }
}

/**
 * 「发现 / Discover」首页 —— 复刻设计稿「首页-热门」。
 *
 * 数据来自后端 [DramaRepository]：
 *  - 顶部沉浸式 Banner（[BannerCarousel]）取推荐位短剧封面，点击进入对应剧；
 *  - 3 列短剧卡片网格（[LazyVerticalGrid] + [DramaCard]）取列表接口，滑到底自动加载下一页（每页 [PAGE_SIZE] 条）。
 */
@Composable
fun DiscoverScreen() {
    val context = LocalContext.current
    val appLanguageTag = LocalAppLanguage.current.dramaLocale()
    val moneyEnabled = LocalMoneyEnabled.current
    val balanceTipController = if (moneyEnabled) rememberBalanceTipController() else null
    val navigator = LocalAppNavigator.current
    val tabVisible = LocalTabVisible.current
    val homeRefreshTick = LocalHomeRefreshTick.current
    val repo = remember(context) { DramaRepository.get(context) }
    val contentChannel by DramaContentChannelController.channel.collectAsState()
    val gridState = rememberLazyGridState()
    val impressedContent = remember { mutableSetOf<String>() }

    TrackReelPerksPage(ReelPerksAnalytics.Page.DISCOVER, visible = tabVisible)

    var feed by remember(appLanguageTag, contentChannel) { mutableStateOf<List<Drama>>(emptyList()) }
    var banners by remember(appLanguageTag, contentChannel) { mutableStateOf<List<Drama>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadFailed by remember { mutableStateOf(false) }
    var reloadTick by remember { mutableIntStateOf(0) }

    // 分页：feed 累加的页；hasMore=false 表示已到底；loadingMore 防并发重复拉。
    var hasMore by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }

    suspend fun reloadFirstPage() {
        refreshing = true
        hasMore = false // A persisted preview cannot provide a live pagination session.
        loading = feed.isEmpty()
        loadFailed = false
        loadingMore = false
        gridState.scrollToItem(0)
        coroutineScope {
            val f = async { repo.cachedHomePage(limit = PAGE_SIZE, locale = appLanguageTag) }
            val b = async { repo.cachedBanners(locale = appLanguageTag) }
            f.await()?.let { feed = it }
            b.await()?.let { banners = it }
        }
        loading = feed.isEmpty()
        // Refresh independently so one failed endpoint cannot discard the other's new content.
        coroutineScope {
            val f = async {
                runCatching { repo.homePage(offset = 0, limit = PAGE_SIZE, locale = appLanguageTag) }
                    .onSuccess { feed = it; hasMore = it.size >= PAGE_SIZE }
                    .onFailure {
                        if (it is kotlinx.coroutines.CancellationException) throw it
                        loadFailed = true
                    }
            }
            val b = async {
                runCatching { repo.banners(locale = appLanguageTag) }
                    .onSuccess { banners = it }
                    .onFailure {
                        if (it is kotlinx.coroutines.CancellationException) throw it
                        loadFailed = true
                    }
            }
            f.await()
            b.await()
        }
        loading = false
        refreshing = false
    }

    // 首屏、手动重试、语言或内容渠道变化时，重载第一页 feed + 轮播。
    LaunchedEffect(reloadTick, appLanguageTag, contentChannel) {
        reloadFirstPage()
    }

    // 网络恢复后重试失败的刷新；成功加载的列表保留当前位置。
    // 当前已有请求在进行时也不重复发起。
    LaunchedEffect(homeRefreshTick) {
        if (homeRefreshTick > 0 && (feed.isEmpty() || loadFailed) && !refreshing) {
            reloadFirstPage()
        }
    }

    // 加载下一页：从当前 feed.size 作 offset 续拉，结果追加。
    suspend fun loadMore() {
        if (loading || refreshing || loadingMore || !hasMore) return
        loadingMore = true
        runCatching { repo.homePage(offset = feed.size, limit = PAGE_SIZE, locale = appLanguageTag) }
            .onSuccess { page ->
                feed = (feed + page).distinctBy { it.id }
                if (page.size < PAGE_SIZE) hasMore = false
            }
            // 续拉失败不打断已有内容，下次滑到底会再试
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            .also { loadingMore = false }
    }

    // 最后一个可见 item 进入末尾 6 个范围内即触发续拉。用 snapshotFlow 收集，
    // 避免把 loadingMore 作为 LaunchedEffect 的 key —— 否则 loadMore 里置 true 会把自己这个协程取消掉。
    val nearBottom by remember {
        derivedStateOf {
            val layout = gridState.layoutInfo
            val total = layout.totalItemsCount
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: -1
            total > 0 && lastVisible >= total - 6
        }
    }
    LaunchedEffect(appLanguageTag, contentChannel) {
        snapshotFlow { nearBottom && !refreshing && !loading && hasMore }
            .collect { atBottom ->
                if (atBottom && hasMore && !loadingMore && feed.isNotEmpty()) loadMore()
            }
    }

    // 推荐位为空时，退回用列表前几条当轮播
    val bannerDramas = banners.ifEmpty { feed.take(5) }

    Box(
        Modifier
            .fillMaxSize()
            .background(BackgroundBlack),
    ) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(3),
            modifier = Modifier
                .fillMaxSize()
                .then(homeGuideModifier(gridState, feed.firstOrNull(), balanceTipController)),
            // ReelPerks 首页：左右 16dp、列间 12dp、行间 12dp。
            contentPadding = PaddingValues(
                start = HORIZONTAL_MARGIN,
                end = HORIZONTAL_MARGIN,
                bottom = 24.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(CARD_COLUMN_GAP),
            verticalArrangement = Arrangement.spacedBy(ROW_SPACING),
        ) {
            // Banner：整行跨列，且抵消 contentPadding 的左右边距做到沉浸式满铺
            item(span = { GridItemSpan(maxLineSpan) }, key = "banner") {
                // 网格在 Banner 与首行间固定塞了一个 ROW_SPACING；这里让 Banner 少占
                // (ROW_SPACING - BANNER_BOTTOM_GAP)，把实际间距收到设定的 BANNER_BOTTOM_GAP。
                HeroBanner(
                    bannerDramas = bannerDramas,
                    onOpen = { drama, position ->
                        ReelPerksAnalytics.contentClick(
                            dramaId = drama.id,
                            contentType = ReelPerksAnalytics.ContentType.BANNER,
                            sourcePage = ReelPerksAnalytics.Page.DISCOVER,
                            position = position,
                        )
                        navigator.openPlayer(
                            dramaId = drama.id,
                            source = ReelPerksAnalytics.PlaySource.BANNER,
                        )
                    },
                    onImpression = { drama, position ->
                        val key = "banner:${drama.id}:$position"
                        if (impressedContent.add(key)) {
                            ReelPerksAnalytics.contentImpression(
                                dramaId = drama.id,
                                contentType = ReelPerksAnalytics.ContentType.BANNER,
                                sourcePage = ReelPerksAnalytics.Page.DISCOVER,
                                position = position,
                            )
                        }
                    },
                    modifier = Modifier
                        .fullBleed(HORIZONTAL_MARGIN)
                        .consumeBottom(ROW_SPACING - BANNER_BOTTOM_GAP),
                )
            }

            if (feed.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "trending") {
                    Text(
                        text = stringResource(R.string.home_trending),
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            itemsIndexed(feed, key = { _, d -> d.id }) { index, drama ->
                DramaCard(
                    drama = drama,
                    onClick = {
                        ReelPerksAnalytics.contentClick(
                            dramaId = drama.id,
                            contentType = ReelPerksAnalytics.ContentType.CARD,
                            sourcePage = ReelPerksAnalytics.Page.DISCOVER,
                            position = index,
                        )
                        navigator.openPlayer(
                            dramaId = drama.id,
                            source = ReelPerksAnalytics.PlaySource.CARD,
                        )
                    },
                    modifier = Modifier.enterOnVisible(colIndex = index % 3),
                )
                LaunchedEffect(drama.id, index) {
                    val key = "card:${drama.id}:$index"
                    if (impressedContent.add(key)) {
                        ReelPerksAnalytics.contentImpression(
                            dramaId = drama.id,
                            contentType = ReelPerksAnalytics.ContentType.CARD,
                            sourcePage = ReelPerksAnalytics.Page.DISCOVER,
                            position = index,
                        )
                    }
                }
            }

            // 分页页脚：整行跨列。续拉中转圈，到底显示「没有更多」（feed 非空时才显示）
            if (feed.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "footer") {
                    if (loadFailed && !refreshing) {
                        RetryBox(message = stringResource(R.string.drama_load_failed), onRetry = { reloadTick++ })
                    } else {
                        ListFooter(loadingMore = loadingMore || refreshing, hasMore = hasMore)
                    }
                }
            }
        }

        // 首次加载 / 失败态（已有数据时不打断）
        if (feed.isEmpty()) {
            when {
                loading -> CircularProgressIndicator(
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center),
                )
                loadFailed -> RetryBox(
                    message = stringResource(R.string.drama_load_failed),
                    modifier = Modifier.align(Alignment.Center),
                    onRetry = { reloadTick++ },
                )
            }
        }

        // 右下角宝箱入口（金钱相关，由总开关控制）。与 Tasks 共用 MainScreen 提供的同一控制器。
        val treasureChestController = LocalHomeTreasureChestController.current
        if (moneyEnabled && treasureChestController != null) {
            val treasureChestState = treasureChestController.state
            if (treasureChestState.isVisible) {
                HomeTreasureChestButton(
                    state = treasureChestState,
                    scrollState = gridState,
                    onClaim = com.kineticafeel.shortdrama.ui.components.rememberChestClaim(treasureChestController),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 4.dp, bottom = 18.dp),
                )
            }
        }

        // 顶栏（搜索框 + 余额）：作为根布局顶部 overlay，脱离 Banner 的 fullBleed 坐标，
        // 边距与卡片网格同用 HORIZONTAL_MARGIN，保证左右对齐。
        TopBar(
            balanceTipController = balanceTipController,
            onSearch = { origin -> navigator.openSearch(origin) },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = HORIZONTAL_MARGIN, vertical = 6.dp),
        )
    }
}

// 首卡前有 Banner 和 Trending 两个跨列项。
private const val FIRST_DRAMA_INDEX = 2

private data class HomeGuideLayout(val viewportHeight: Int, val card: IntRect?)

@Composable
private fun homeGuideModifier(
    gridState: LazyGridState,
    drama: Drama?,
    balanceTipController: BalanceTipController?,
): Modifier {
    val controller = LocalHomeGuideController.current ?: return Modifier
    if (drama == null || !LocalTabVisible.current) return Modifier
    val hint = homeGuideHintText(balanceTipController?.specialTierResolution) ?: return Modifier
    val density = LocalDensity.current
    val inset = with(density) { HighlightInset.roundToPx() }
    val margin = with(density) { HORIZONTAL_MARGIN.roundToPx() }
    var gridOrigin by remember { mutableStateOf<Offset?>(null) }

    DisposableEffect(controller) {
        onDispose { controller.request = null }
    }
    val origin = gridOrigin
    LaunchedEffect(controller, gridState, drama, hint, origin, inset, margin) {
        if (origin == null) return@LaunchedEffect
        snapshotFlow {
            if (gridState.isScrollInProgress) return@snapshotFlow null
            val layout = gridState.layoutInfo
            if (layout.viewportEndOffset <= 0 || layout.totalItemsCount <= FIRST_DRAMA_INDEX) return@snapshotFlow null
            val item = layout.visibleItemsInfo.firstOrNull { it.key == drama.id }
            if (item == null) {
                // 只在首卡还在视口下方时尝试露出它，用户已滑过首卡则不拉回。
                val lastIndex = layout.visibleItemsInfo.lastOrNull()?.index ?: return@snapshotFlow null
                if (lastIndex >= FIRST_DRAMA_INDEX) return@snapshotFlow null
            }

            // 直接取网格测得的完整尺寸，避免 boundsInRoot() 裁掉剧名、集数或计入入场动画位移。
            HomeGuideLayout(layout.viewportEndOffset, item?.let { IntRect(it.offset, it.size) })
        }.collect { layout ->
            val card = layout?.card
            val distance = card?.let { homeGuideScrollDistance(it.top, it.height, layout.viewportHeight, inset) }
            controller.request = if (card != null && distance == 0) {
                // 网格 item 的 offset 不含左右 contentPadding。
                val bounds = card.toRect().translate(origin + Offset(margin.toFloat(), 0f))
                HomeGuideRequest(drama, bounds, hint)
            } else null

            if (layout == null || !gridState.canScrollForward) return@collect
            if (card == null) {
                // 小屏尚未测量首卡，先让它进入视口，再按实测高度补齐滚动距离。
                gridState.scrollToItem(FIRST_DRAMA_INDEX, 1 - layout.viewportHeight)
            } else if (distance != null && distance > 0) {
                launch { gridState.animateScrollBy(distance.toFloat()) }
            }
        }
    }
    return Modifier.onGloballyPositioned { gridOrigin = it.positionInRoot() }
}

/** 首页顶部 Banner：推荐位封面轮播 + 首页专属遮罩。无数据时显示同高占位。 */
@Composable
private fun HeroBanner(
    bannerDramas: List<Drama>,
    onOpen: (Drama, Int) -> Unit,
    onImpression: (Drama, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (bannerDramas.isNotEmpty()) {
        BannerCarousel(
            images = bannerDramas.map { it.cover },
            modifier = modifier,
            onClick = { idx -> bannerDramas.getOrNull(idx)?.let { onOpen(it, idx) } },
            onImpression = { idx -> bannerDramas.getOrNull(idx)?.let { onImpression(it, idx) } },
        ) {
            BannerOverlay()
        }
    } else {
        Box(
            modifier
                .fillMaxWidth()
                .height(422.dp)
                .background(Color(0xFF1A1A1A)),
        ) {
            BannerOverlay()
        }
    }
}

/** Banner 叠加层：仅压暗遮罩（顶栏由 DiscoverScreen 根布局统一对齐，不放这里以免被 fullBleed 偏移污染）。 */
@Composable
private fun BannerOverlay() {
    // 顶部黑色遮罩：压暗状态栏 + 搜索框区域
    Box(
        Modifier
            .fillMaxWidth()
            .height(220.dp)
            .background(
                Brush.verticalGradient(
                    0.0f to ScrimBlack70,
                    0.6f to ScrimBlack50,
                    1.0f to Color.Transparent,
                )
            )
    )
    // 底部渐隐到背景色
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0.55f to Color.Transparent,
                    1.0f to BackgroundBlack,
                )
            )
    )
}

/** Discover 顶栏把搜索与两种余额入口放在两侧，现金余额下方保留提现提示。 */
@Composable
private fun TopBar(
    balanceTipController: BalanceTipController?,
    onSearch: (Offset) -> Unit,
    modifier: Modifier = Modifier,
) {
    val showCoinEntry = balanceTipController != null
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showCoinEntry) {
                DiscoverSearchButton(onSearch)
            } else {
                Box(Modifier.width(118.dp).height(29.dp), contentAlignment = Alignment.Center) {
                    BrandWordmark(fontSize = with(LocalDensity.current) { 20.dp.toSp() })
                }
            }

            Spacer(Modifier.weight(1f))

            if (showCoinEntry) {
                val navigator = LocalAppNavigator.current
                val context = LocalContext.current
                val selectTab = LocalSelectTab.current
                val market = LocalCurrencyController.current.market
                val language = LocalAppLanguage.current.contentTag
                val wallet = remember(context) { RewardWallet.get(context) }
                val coins by wallet.coins.collectAsState(0L)
                val cashMicros by wallet.cashMicros.collectAsState(0L)
                WalletBadge(coinCount(coins, language), isCoin = true, onClick = { selectTab(TAB_KEY_TASKS) })
                Spacer(Modifier.width(4.dp))
                WalletBadge(formatCashBalance(cashMicros, market),
                    isCoin = false, onClick = navigator::openWithdraw)
            } else {
                DiscoverSearchButton(onSearch)
            }
        }

        // 余额提示气泡：挂在余额胶囊正下方、右对齐。仅金钱功能开启时随余额胶囊一同出现；
        // 冷启动展示、可关闭。点气泡与点余额胶囊同入口（进提现页）。
        if (balanceTipController != null) {
            val navigator = LocalAppNavigator.current
            BalanceTipBubble(
                controller = balanceTipController,
                onClick = { navigator.openWithdraw() },
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun DiscoverSearchButton(onSearch: (Offset) -> Unit) {
    var rootPosition by remember { mutableStateOf(Offset.Zero) }
    Image(
        painter = painterResource(R.drawable.ic_reelperks_search),
        contentDescription = stringResource(R.string.search_hint),
        modifier = Modifier
            .size(30.dp)
            .onGloballyPositioned { rootPosition = it.positionInRoot() }
            .noRippleClickable { onSearch(rootPosition) },
    )
}

/** 加载失败时的重试块。 */
@Composable
private fun RetryBox(
    message: String,
    modifier: Modifier = Modifier,
    onRetry: () -> Unit,
) {
    Column(
        modifier = modifier.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = message, color = TextSecondary, fontSize = 14.sp)
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.retry),
            color = Color.White,
            fontSize = 14.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(100))
                .background(WhiteAlpha10)
                .noRippleClickable(onClick = onRetry)
                .padding(horizontal = 20.dp, vertical = 8.dp),
        )
    }
}

/** 列表底部页脚：续拉中显示转圈，到底显示「没有更多」。 */
@Composable
private fun ListFooter(
    loadingMore: Boolean,
    hasMore: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            loadingMore -> CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.dp,
                modifier = Modifier.size(22.dp),
            )
            !hasMore -> Text(
                text = stringResource(R.string.list_no_more),
                color = TextSecondary,
                fontSize = 13.sp,
            )
        }
    }
}

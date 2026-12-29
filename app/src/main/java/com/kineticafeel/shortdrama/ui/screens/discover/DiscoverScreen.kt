package com.kineticafeel.shortdrama.ui.screens.discover

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.data.economy.RewardWallet
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.i18n.dramaLocale
import com.kineticafeel.shortdrama.ui.components.BalanceTipBubble
import com.kineticafeel.shortdrama.ui.components.BalanceTipController
import com.kineticafeel.shortdrama.ui.components.BannerCarousel
import com.kineticafeel.shortdrama.ui.components.BrandWordmark
import com.kineticafeel.shortdrama.ui.components.DramaCard
import com.kineticafeel.shortdrama.ui.components.FittedAmountText
import com.kineticafeel.shortdrama.ui.components.HomeTreasureChestButton
import com.kineticafeel.shortdrama.ui.components.LocalHomeTreasureChestController
import com.kineticafeel.shortdrama.ui.components.WalletBadge
import com.kineticafeel.shortdrama.ui.components.coinCount
import com.kineticafeel.shortdrama.ui.components.formatCashBalance
import com.kineticafeel.shortdrama.ui.components.rememberBalanceTipController
import com.kineticafeel.shortdrama.ui.guide.HighlightInset
import com.kineticafeel.shortdrama.ui.guide.HomeGuideRequest
import com.kineticafeel.shortdrama.ui.guide.LocalHomeGuideController
import com.kineticafeel.shortdrama.ui.guide.homeGuideHintText
import com.kineticafeel.shortdrama.ui.guide.homeGuideScrollDistance
import com.kineticafeel.shortdrama.ui.modifier.enterOnVisible
import com.kineticafeel.shortdrama.ui.navigation.LocalAppNavigator
import com.kineticafeel.shortdrama.ui.navigation.LocalHomeRefreshTick
import com.kineticafeel.shortdrama.ui.navigation.LocalSelectTab
import com.kineticafeel.shortdrama.ui.navigation.LocalTabVisible
import com.kineticafeel.shortdrama.ui.navigation.TAB_KEY_TASKS
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.theme.BackgroundBlack
import com.kineticafeel.shortdrama.ui.theme.CardSurface
import com.kineticafeel.shortdrama.ui.theme.SunsetAction
import com.kineticafeel.shortdrama.ui.theme.TextSecondary
import com.kineticafeel.shortdrama.ui.theme.WhiteAlpha10
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** 首页列表每页条数。 */
private const val PAGE_SIZE = 20

// 375dp 画板：两侧各 16dp，三列封面之间 9.5dp。
private val HORIZONTAL_MARGIN = 16.dp
private val ROW_SPACING = 12.dp
private val CARD_COLUMN_GAP = 9.5.dp

// Figma 线性渐变的第一行变换给出色标位置 t = a·x/width + b·y/height + c。
// 将它换算成 Compose 需要的渐变起止点，避免固定像素坐标导致不同屏宽和密度下光影偏移。
private fun Size.homeGradient(a: Float, b: Float, c: Float, vararg stops: Pair<Float, Color>): Brush {
    val normal = Offset(a / width, b / height)
    val axis = normal / normal.getDistanceSquared()
    return Brush.linearGradient(*stops, start = axis * -c, end = axis * (1f - c))
}

private fun Modifier.homeBackground() = background(BackgroundBlack).drawWithCache {
    val baseSize = Size(size.width, 594.dp.toPx())
    val lightSize = Size(size.width, 504.dp.toPx())
    val shadeSize = Size(size.width, 366.dp.toPx())
    val base = Brush.verticalGradient(
        0f to Color(0xFF8D291C), 0.24f to Color(0xFF602018), 0.6f to Color(0xFF321518),
        0.92f to Color(0xFF150F12), 1f to BackgroundBlack,
        endY = baseSize.height,
    )
    // Android 部分渲染路径会先预乘透明度。补上原稿色标间的四等分采样，
    // 保留渐隐段的色相，尤其是暗部从深褐色过渡到透明红色的部分。
    val light = lightSize.homeGradient(
        -0.62f, 0.88f, 0.6f,
        0f to Color(0xABFF651E), 0.1325f to Color(0x8DFE5C1F), 0.265f to Color(0x6FFD5221),
        0.3975f to Color(0x51FB4922), 0.53f to Color(0x33FA3F23), 1f to Color(0x00FF432B),
    )
    val shade = shadeSize.homeGradient(
        0.85f, 0.15f, 0f,
        0f to Color(0xBA160D12), 0.175f to Color(0x8C220E14), 0.35f to Color(0x5D2E0F16),
        0.525f to Color(0x2F3A0F17), 0.7f to Color(0x00461019), 1f to Color(0x00451211),
    )
    onDrawBehind {
        drawRect(base, size = baseSize)
        drawRect(light, size = lightSize)
        drawRect(shade, size = shadeSize)
    }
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

    Box(Modifier.fillMaxSize().homeBackground()) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(3),
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = if (moneyEnabled) 119.dp else 55.dp)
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
            item(span = { GridItemSpan(maxLineSpan) }, key = "banner") {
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
                    modifier = Modifier.layout { measurable, constraints ->
                        val width = constraints.maxWidth + (HORIZONTAL_MARGIN * 2).roundToPx()
                        val content = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                        layout(constraints.maxWidth, content.height) { content.place(-HORIZONTAL_MARGIN.roundToPx(), 0) }
                    },
                )
            }

            if (feed.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "trending") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Image(painterResource(R.drawable.sunset_trending), null, Modifier.size(18.dp, 21.dp))
                        Text(stringResource(R.string.home_trending), color = Color.White, fontSize = 20.sp,
                            fontWeight = FontWeight.Bold)
                    }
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
                    homeStyle = true,
                    scrollState = gridState,
                    onClaim = com.kineticafeel.shortdrama.ui.components.rememberChestClaim(treasureChestController),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 4.dp, bottom = 18.dp),
                )
            }
        }

        // 提示气泡盖在轮播上方，关闭时不挤动列表。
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
                HomeGuideRequest(drama, bounds, hint, contentBottom = origin.y + layout.viewportHeight)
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
        )
    } else {
        Box(modifier.fillMaxWidth().height(355.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(252.dp, 336.dp).clip(RoundedCornerShape(18.dp)).background(CardSurface))
        }
    }
}

@Composable
private fun TopBar(
    balanceTipController: BalanceTipController?,
    onSearch: (Offset) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(36.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Image(painterResource(R.drawable.sunset_mark), null, Modifier.size(34.dp))
            BrandWordmark(fontSize = 21.sp)
            Spacer(Modifier.weight(1f))
            DiscoverSearchButton(onSearch)
        }
        if (balanceTipController != null) {
            val navigator = LocalAppNavigator.current
            val context = LocalContext.current
            val selectTab = LocalSelectTab.current
            val market = LocalCurrencyController.current.market
            val language = LocalAppLanguage.current.contentTag
            val wallet = remember(context) { RewardWallet.get(context) }
            val coins by wallet.coins.collectAsState(0L)
            val cashMicros by wallet.cashMicros.collectAsState(0L)
            val shape = RoundedCornerShape(16.dp)
            Row(
                Modifier.padding(top = 7.dp).fillMaxWidth().height(55.dp)
                    .background(Brush.horizontalGradient(listOf(Color(0xB8170E10), Color(0x8F35110D))), shape)
                    .border(1.dp, Color(0x2EFFE7C8), shape).padding(horizontal = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // 三列等宽，分隔线放在第一列内，让现金列与下方气泡始终共用中轴。
                Box(Modifier.weight(1f)) {
                    WalletBadge(coinCount(coins, language), isCoin = true, onClick = { selectTab(TAB_KEY_TASKS) },
                        modifier = Modifier.fillMaxWidth().padding(end = 6.dp))
                    Spacer(Modifier.align(Alignment.CenterEnd).width(1.dp).height(24.dp).background(WhiteAlpha10))
                }
                WalletBadge(formatCashBalance(cashMicros, market), isCoin = false, onClick = navigator::openWithdraw,
                    modifier = Modifier.weight(1f))
                Row(
                    modifier = Modifier.weight(1f).height(33.dp).clip(CircleShape)
                        .background(SunsetAction).border(0.8.dp, Color(0x52FFE0B2), CircleShape)
                        .clickable { navigator.openWithdraw() }.padding(start = 10.dp, end = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    FittedAmountText(stringResource(R.string.withdraw), Color.White, 13.sp, FontWeight.Bold,
                        Modifier.weight(1f), TextAlign.Center)
                    Icon(painterResource(R.drawable.sunset_withdraw_chevron), null, tint = Color.White)
                }
            }
            BalanceTipBubble(
                controller = balanceTipController,
                onClick = { navigator.openWithdraw() },
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun DiscoverSearchButton(onSearch: (Offset) -> Unit) {
    var rootPosition by remember { mutableStateOf(Offset.Zero) }
    Row(
        modifier = Modifier.widthIn(max = 146.dp).height(34.dp)
            .background(Color(0x4D190A0B), CircleShape).border(1.dp, Color(0x42FFDBBF), CircleShape)
            .onGloballyPositioned { rootPosition = it.positionInRoot() }
            .noRippleClickable { onSearch(rootPosition) }.padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Icon(painterResource(R.drawable.sunset_search), null, tint = Color.White, modifier = Modifier.size(16.dp))
        Text(stringResource(R.string.search_hint), color = Color.White, fontSize = 13.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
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

package com.kineticafeel.shortdrama.ui.screens.search

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.analytics.TrackReelPerksPage
import com.kineticafeel.shortdrama.data.Drama
import com.kineticafeel.shortdrama.data.DramaContentChannelController
import com.kineticafeel.shortdrama.data.DramaRepository
import com.kineticafeel.shortdrama.data.SearchHistoryRepository
import com.kineticafeel.shortdrama.i18n.dramaLocale
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.ui.components.DramaCover
import com.kineticafeel.shortdrama.ui.navigation.LocalAppNavigator
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.theme.BackgroundBlack
import com.kineticafeel.shortdrama.ui.theme.SearchHint
import com.kineticafeel.shortdrama.ui.theme.TextPrimary
import com.kineticafeel.shortdrama.ui.theme.TextSecondary
import com.kineticafeel.shortdrama.ui.theme.WhiteAlpha10
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot

private val TagText = Color(0xFFD9D9D9)
private const val DEBOUNCE_MS = 300L

/**
 * 搜索页（复刻设计稿 1494-38 / 1494-188）：复用列表接口的 `name` 参数做标题模糊搜索。
 *
 * - 顶部：返回箭头 + 圆角搜索框（自动聚焦、输入非空显清除按钮）。
 * - 输入防抖 [DEBOUNCE_MS] 后查询；空查询不请求、不展示。
 * - 结果：行式条目（封面 84×112 + 标题/简介/标签），点击进播放页。
 * - 查询非空且结果为空 → 居中「No videos yet」缺省态。
 */
@Composable
fun SearchScreen(
    revealOrigin: Offset?,
    source: String,
    onBack: () -> Unit,
) {
    val navigator = LocalAppNavigator.current
    val context = LocalContext.current
    val appLanguageTag = LocalAppLanguage.current.dramaLocale()
    val repo = remember(context) { DramaRepository.get(context) }
    val contentChannel by DramaContentChannelController.channel.collectAsState()
    val historyRepo = remember { SearchHistoryRepository.create(context) }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    // 历史搜索关键词（Room 持久化，最近优先）
    val history by historyRepo.observeRecent().collectAsState(initial = emptyList())

    // 点结果进播放页、返回时保持搜索现场；真正关闭搜索页时由 close() 统一清空。
    var query by rememberSaveable { mutableStateOf("") }
    var resultIds by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var lastSearchedQuery by rememberSaveable { mutableStateOf("") }
    var pendingSubmitKeyword by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingKeywordSource by rememberSaveable { mutableStateOf<String?>(null) }
    val results = resultIds.mapNotNull { repo.cachedDrama(it, locale = appLanguageTag) }
    var loading by remember { mutableStateOf(false) }
    // 是否已对当前关键词发起过查询（用于区分「初始空」与「搜了但没结果」）
    var searched by rememberSaveable { mutableStateOf(false) }
    var initialFocusHandled by rememberSaveable { mutableStateOf(false) }
    var revealOpened by rememberSaveable { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val impressedContent = remember { mutableSetOf<String>() }

    TrackReelPerksPage(ReelPerksAnalytics.Page.SEARCH, source = source)

    // 圆形揭示进度：0=收起，1=完全展开。进入时展开。
    val reveal = remember { Animatable(if (revealOpened) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!revealOpened) {
            reveal.animateTo(1f, tween(360, easing = FastOutSlowInEasing))
            revealOpened = true
        }
    }

    // 退场：先收起键盘 + 播放收拢动画，结束后再真正出栈
    fun close() {
        if (closing) return
        closing = true
        keyboard?.hide()
        scope.launch {
            reveal.animateTo(0f, tween(280, easing = FastOutSlowInEasing))
            query = ""
            resultIds = emptyList()
            lastSearchedQuery = ""
            loading = false
            searched = false
            initialFocusHandled = false
            revealOpened = false
            onBack()
        }
    }

    // 系统返回键：走带动画的 close（内层 BackHandler 优先于 MainScreen 的）
    BackHandler { close() }

    // 列表滚动 → 收起软键盘并清焦点
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .collect { scrolling -> if (scrolling) keyboard?.hide() }
    }

    // 防抖查询：关键词变化后等 DEBOUNCE_MS 再请求；空词清空结果
    LaunchedEffect(query, appLanguageTag, contentChannel) {
        val q = query.trim()
        if (q.isEmpty()) {
            resultIds = emptyList()
            lastSearchedQuery = ""
            loading = false
            searched = false
            return@LaunchedEffect
        }
        loading = true
        delay(DEBOUNCE_MS)
        val cached = repo.cachedSearch(q, locale = appLanguageTag)
        resultIds = cached.orEmpty().map { it.id }
        searched = cached != null
        val r = runCatching { repo.search(q, locale = appLanguageTag) }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            .getOrElse { cached.orEmpty() }
        resultIds = r.map { it.id }
        lastSearchedQuery = q
        loading = false
        searched = true
        if (pendingSubmitKeyword == q) {
            ReelPerksAnalytics.searchSubmit(
                keyword = q,
                keywordSource = pendingKeywordSource ?: "input",
                resultCount = r.size,
            )
            pendingSubmitKeyword = null
            pendingKeywordSource = null
        }
    }

    // 把一次「真实搜索」写入历史（点结果 / 软键盘 Search / 点历史 tag 时触发，避免逐字防抖污染）
    fun commitSearch(term: String, keywordSource: String) {
        val t = term.trim()
        if (t.isEmpty()) return
        pendingSubmitKeyword = t
        pendingKeywordSource = keywordSource
        if (t == lastSearchedQuery && searched) {
            ReelPerksAnalytics.searchSubmit(
                keyword = t,
                keywordSource = keywordSource,
                resultCount = results.size,
            )
            pendingSubmitKeyword = null
            pendingKeywordSource = null
        }
        scope.launch { historyRepo.record(t) }
    }

    Column(
        Modifier
            .fillMaxSize()
            .circularReveal(reveal.value, revealOrigin)
            .background(BackgroundBlack)
            .statusBarsPadding(),
    ) {
        SearchHeader(
            query = query,
            autoFocus = !initialFocusHandled && !closing,
            onAutoFocusHandled = { initialFocusHandled = true },
            onQueryChange = { query = it },
            onClear = { query = "" },
            onSearch = { commitSearch(query, "input") },
            onBack = { close() },
        )

        Box(Modifier.fillMaxSize()) {
            when {
                query.isBlank() -> if (history.isNotEmpty()) {
                    SearchHistorySection(
                        history = history,
                        onTagClick = { tag ->
                            query = tag
                            commitSearch(tag, "history")
                        },
                        onClear = { scope.launch { historyRepo.clear() } },
                    )
                }
                loading && results.isEmpty() -> CircularProgressIndicator(
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center),
                )
                searched && results.isEmpty() -> EmptyState(
                    modifier = Modifier.align(Alignment.Center),
                )
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp),
                ) {
                    itemsIndexed(results, key = { _, item -> item.id }) { index, drama ->
                        LaunchedEffect(drama.id, index) {
                            val key = "${drama.id}:$index"
                            if (impressedContent.add(key)) {
                                ReelPerksAnalytics.contentImpression(
                                    dramaId = drama.id,
                                    contentType = ReelPerksAnalytics.ContentType.SEARCH_RESULT,
                                    sourcePage = ReelPerksAnalytics.Page.SEARCH,
                                    position = index,
                                )
                            }
                        }
                        SearchResultRow(
                            drama = drama,
                            onClick = {
                                commitSearch(query, "input")
                                ReelPerksAnalytics.contentClick(
                                    dramaId = drama.id,
                                    contentType = ReelPerksAnalytics.ContentType.SEARCH_RESULT,
                                    sourcePage = ReelPerksAnalytics.Page.SEARCH,
                                    position = index,
                                )
                                keyboard?.hide()
                                focusManager.clearFocus()
                                navigator.openPlayer(
                                    dramaId = drama.id,
                                    source = ReelPerksAnalytics.PlaySource.SEARCH,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}

/* ------------------------------- 头部搜索框 ------------------------------- */

@Composable
private fun SearchHeader(
    query: String,
    autoFocus: Boolean,
    onAutoFocusHandled: () -> Unit,
    onQueryChange: (String) -> Unit,
    onClear: () -> Unit,
    onSearch: () -> Unit,
    onBack: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    var fieldValue by remember {
        mutableStateOf(TextFieldValue(query, selection = TextRange(query.length)))
    }

    LaunchedEffect(query) {
        if (query != fieldValue.text) {
            fieldValue = TextFieldValue(query, selection = TextRange(query.length))
        }
    }

    LaunchedEffect(autoFocus) {
        if (autoFocus) {
            focusRequester.requestFocus()
            onAutoFocusHandled()
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_arrow_back),
            contentDescription = stringResource(R.string.cd_back),
            tint = TextPrimary,
            modifier = Modifier
                .size(24.dp)
                .noRippleClickable(onClick = onBack),
        )
        Spacer(Modifier.width(4.dp))
        Row(
            modifier = Modifier
                .weight(1f)
                .height(38.dp)
                .clip(RoundedCornerShape(100))
                .background(WhiteAlpha10)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_search),
                contentDescription = stringResource(R.string.cd_search),
                tint = SearchHint,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.search_hint),
                        color = SearchHint,
                        fontSize = 14.sp,
                    )
                }
                BasicTextField(
                    value = fieldValue,
                    onValueChange = { value ->
                        fieldValue = value
                        onQueryChange(value.text)
                    },
                    singleLine = true,
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
                    textStyle = LocalTextStyle.current.merge(
                        TextStyle(color = Color.White, fontSize = 14.sp),
                    ),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        imeAction = ImeAction.Search,
                    ),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                        onSearch = { onSearch() },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
            }
            if (query.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Image(
                    painter = painterResource(R.drawable.search_clear),
                    contentDescription = stringResource(R.string.cd_clear),
                    modifier = Modifier
                        .size(18.dp)
                        .noRippleClickable(onClick = onClear),
                )
            }
        }
    }
}

/* ------------------------------- 结果条目 ------------------------------- */

@Composable
private fun SearchResultRow(
    drama: Drama,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(112.dp)
            .noRippleClickable(onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        DramaCover(
            url = drama.cover,
            contentDescription = null,
            modifier = Modifier
                .size(width = 84.dp, height = 112.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .height(112.dp),
        ) {
            Text(
                text = drama.title,
                color = TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 20.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = drama.description,
                color = TextSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            val visibleGenres = drama.genres.take(2)
            if (visibleGenres.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    visibleGenres.forEach { TagChip(it) }
                }
            }
        }
    }
}

@Composable
private fun TagChip(label: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(WhiteAlpha10)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, color = TagText, fontSize = 12.sp)
    }
}

/* ------------------------------- 历史搜索 ------------------------------- */

/**
 * 历史搜索区（查询为空且有历史时展示）：
 * 标题行（「Recent searches」+ 右侧清空按钮）+ 关键词 tag 流式换行。
 * 点 tag 回填到搜索框并触发搜索；点清空按钮清空全部历史。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchHistorySection(
    history: List<String>,
    onTagClick: (String) -> Unit,
    onClear: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.search_history_title),
                color = TextPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            Icon(
                painter = painterResource(R.drawable.ic_delete),
                contentDescription = stringResource(R.string.cd_clear_history),
                tint = SearchHint,
                modifier = Modifier
                    .size(20.dp)
                    .noRippleClickable(onClick = onClear),
            )
        }
        Spacer(Modifier.height(16.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            history.forEach { term ->
                HistoryChip(label = term, onClick = { onTagClick(term) })
            }
        }
    }
}

@Composable
private fun HistoryChip(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(100))
            .background(WhiteAlpha10)
            .noRippleClickable(onClick = onClick)
            .widthIn(max = 220.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = TagText,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/* ------------------------------- 缺省态 ------------------------------- */

@Composable
private fun EmptyState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(R.drawable.search_empty),
            contentDescription = null,
            modifier = Modifier.size(160.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.search_empty),
            color = SearchHint,
            fontSize = 14.sp,
        )
    }
}

/* ------------------------------- 揭示动画 ------------------------------- */

/**
 * 圆形揭示：把内容裁剪为一个从顶部搜索区生长的圆。
 * [progress] 0→1 展开、1→0 收拢；半径 = progress × 能覆盖整屏的最大半径。
 */
private fun Modifier.circularReveal(progress: Float, origin: Offset?): Modifier = drawWithContent {
    if (progress >= 1f) {
        drawContent()
        return@drawWithContent
    }
    val revealOrigin = origin ?: Offset(x = size.width * 0.5f, y = size.height * 0.06f)
    // 覆盖全屏所需的最大半径（原点到最远角）
    val maxRadius = hypot(
        maxOf(revealOrigin.x, size.width - revealOrigin.x),
        maxOf(revealOrigin.y, size.height - revealOrigin.y),
    )
    val radius = maxRadius * progress.coerceIn(0f, 1f)
    val path = Path().apply {
        addOval(
            androidx.compose.ui.geometry.Rect(
                center = revealOrigin,
                radius = radius,
            )
        )
    }
    clipPath(path) { this@drawWithContent.drawContent() }
}

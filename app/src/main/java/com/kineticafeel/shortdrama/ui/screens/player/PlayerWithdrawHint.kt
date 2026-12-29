package com.kineticafeel.shortdrama.ui.screens.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.config.SpecialWithdrawTierResolution
import com.kineticafeel.shortdrama.config.SpecialWithdrawUnavailableReason
import com.kineticafeel.shortdrama.config.WithdrawConfigManager
import com.kineticafeel.shortdrama.config.WithdrawTier
import com.kineticafeel.shortdrama.config.specialWithdrawEnabled
import com.kineticafeel.shortdrama.config.resolveSpecialWithdrawTier
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.data.economy.EconomyDao
import com.kineticafeel.shortdrama.data.economy.EconomyDatabase
import com.kineticafeel.shortdrama.data.economy.LotteryState
import com.kineticafeel.shortdrama.data.economy.LotteryStore
import com.kineticafeel.shortdrama.data.economy.WithdrawalStatus
import com.kineticafeel.shortdrama.data.economy.WithdrawalRecordEntity
import com.kineticafeel.shortdrama.data.economy.realPayoutCountsByTierId
import com.kineticafeel.shortdrama.i18n.currentAppLanguage
import com.kineticafeel.shortdrama.ui.theme.PlayerControlPurple
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

/** 浮窗文字：Reel Perks 播放页使用纯白，保持图标的对比度。 */
private val HintBaseText = Color.White

/** 浮窗文字换行宽度上限（设计稿文本块 124dp，两行展示）。 */
private val HintTextMaxWidth = 124.dp

/** 浮窗所在顶栏行高（与 [TopBar] 的 44dp 同高，竖直居中对齐设计稿 2454:1402）。 */
private val HintRowHeight = 44.dp

/** 浮窗文字自适应字号：上限（设计稿 11sp）与下限（长文案 / 大系统字号时逐步缩小到此为止）。 */
private val HintFontSize = 11.sp
private const val HintMinFontSizeSp = 7f

/** 播放器右上角提现进度浮窗的展示内容。 */
sealed interface PlayerWithdrawHint {
    /** 距最近可及的特殊档还差 [episodes] 集；[tier] 为该档（金额展示用）。 */
    data class NeedEpisodes(val episodes: Int, val tier: WithdrawTier) : PlayerWithdrawHint

    /** 特殊档已全部提现完。 */
    data object AllUnlocked : PlayerWithdrawHint
}

/**
 * 播放器右上角「提现进度提醒」浮窗的状态控制器（设计稿 2454:1368）。
 *
 * 提醒目标：**阶梯式从低到高**——把当前用户可及的特殊档（[WithdrawTier.isSpecial]）按金额升序排列
 * （0.1 → 0.3 → 远程配置新增档…），取**第一个观看要求未完成**的档展示其剩余集数；观看要求
 * 完成后继续检查右侧下一档，剩余 0 集时隐藏集数提示。「可及」与提现页
 * [com.kineticafeel.shortdrama.ui.screens.withdraw.WithdrawController.visibleTiers]
 * 同口径：非巴西不展示特殊档（浮窗整体不出现）、revealCheckIn 未达标隐藏、lotteryGated 档（如 0.3）
 * 须抽奖完成后才纳入、unlockCheckIn 未达标视为锁定。档位来自 withdraw_config（本地兜底 + Remote
 * Config 覆盖），集数门槛随配置动态变化。
 *
 * 「已提现」按提现记录金额匹配（特殊档金额与普通档不重叠，如 0.1/0.3 vs 100+），FAILED 记录不算；
 * 特殊档全部提现完切换为 [PlayerWithdrawHint.AllUnlocked] 文案。
 */
@Stable
class PlayerWithdrawHintController internal constructor(
    initialTiers: List<WithdrawTier>,
    private val dao: EconomyDao,
    private val lotteryStore: LotteryStore,
    private val loadLatestTiers: (suspend () -> List<WithdrawTier>)? = null,
) {
    /** 当前是否巴西地区展示（统一取自 [com.kineticafeel.shortdrama.config.SpecialWithdrawGate]）。
     *  由 [rememberPlayerWithdrawHintController] 每次重组同步。 */
    var supportsSpecialWithdraw by mutableStateOf(false)

    /**
     * 入场果冻动效是否已播放过。浮窗位于顶栏内、随 chrome 反复进出组合，
     * 动效只在本次进入播放器后的首次出现播放一次，之后直接以终态展示。
     */
    var enterPlayed by mutableStateOf(false)

    private var tiers by mutableStateOf(initialTiers)
    private var watchedEpisodes by mutableIntStateOf(0)
    private var maxCheckInStreak by mutableIntStateOf(0)
    private var lotteryState by mutableStateOf(LotteryState())

    /** 非 FAILED 提现记录的金额（分）集合，用于按金额判定特殊档「是否已提现过」。 */
    private var withdrawnCents by mutableStateOf<Set<Long>>(emptySet())
    private var withdrawalRecords by mutableStateOf<List<WithdrawalRecordEntity>>(emptyList())

    // 观看进度 / 提现记录首轮读出前不展示，避免先按 0 集闪出错误档位再跳变。
    private var watchSynced by mutableStateOf(false)
    private var withdrawalsSynced by mutableStateOf(false)

    private val watchProgressTracker = PlayerWatchProgressNoticeTracker()
    private val _watchProgressNotices = MutableSharedFlow<PlayerWatchProgressNotice>(extraBufferCapacity = 1)
    internal val watchProgressNotices = _watchProgressNotices.asSharedFlow()

    /** 当前应展示的提醒；null = 不展示浮窗（数据未就绪 / 非巴西 / 无可提醒档位）。 */
    val hint: PlayerWithdrawHint?
        get() = when (val resolution = currentResolution()) {
            is SpecialWithdrawTierResolution.Pending -> PlayerWithdrawHint.NeedEpisodes(
                episodes = resolution.remainingEpisodes,
                tier = resolution.tier,
            )

            is SpecialWithdrawTierResolution.Ready -> PlayerWithdrawHint.NeedEpisodes(
                episodes = 0,
                tier = resolution.tier,
            )

            is SpecialWithdrawTierResolution.Unavailable -> {
                if (resolution.reason == SpecialWithdrawUnavailableReason.ALL_TIERS_WITHDRAWN) {
                    PlayerWithdrawHint.AllUnlocked
                } else {
                    null
                }
            }

            null -> null
        }

    private fun currentResolution(watched: Int = watchedEpisodes): SpecialWithdrawTierResolution? {
        if (!watchSynced || !withdrawalsSynced) return null
        return resolveSpecialWithdrawTier(
            tiers = tiers,
            supportsSpecialWithdraw = supportsSpecialWithdraw,
            watchedEpisodes = watched,
            maxCheckInStreak = maxCheckInStreak,
            lotteryDrawn = lotteryState.drawn,
            pendingLotteryWatchThreshold = lotteryState.pendingWatchThreshold,
            withdrawnCents = withdrawnCents,
            realPayoutCountsByTierId = realPayoutCountsByTierId(tiers, withdrawalRecords),
        )
    }

    /** 并发收集观看进度 / 签到 / 抽奖 / 提现记录，并应用一次在线档位覆盖。 */
    internal suspend fun observe() = coroutineScope {
        launch {
            dao.observeWithdrawWatchProgress().collect { progress ->
                val notice = watchProgressTracker.onProgress(progress.total, progress.baseline, ::currentResolution)
                watchedEpisodes = progress.eligibleEpisodes
                watchSynced = true
                if (notice != null) _watchProgressNotices.tryEmit(notice)
            }
        }
        launch {
            dao.observeCheckIn().collect {
                maxCheckInStreak = (it?.maxStreakCount ?: 0).coerceAtLeast(0)
            }
        }
        launch { lotteryStore.state.collect { lotteryState = it } }
        launch {
            dao.observeWithdrawals().collect { records ->
                withdrawalRecords = records
                withdrawnCents = records
                    .filter { it.status != WithdrawalStatus.FAILED.wire }
                    .mapTo(mutableSetOf()) { it.amountCents }
                withdrawalsSynced = true
            }
        }
        // 在线档位覆盖失败不应连带取消本地状态收集，单独兜底（与提现页处理一致）。
        launch { runCatching { applyLatestConfigOnce() } }
    }

    private suspend fun applyLatestConfigOnce() {
        tiers = loadLatestTiers?.invoke() ?: return
    }
}

/** 创建并记住一个 [PlayerWithdrawHintController]，进入播放器时并发收集提现相关状态。 */
@Composable
fun rememberPlayerWithdrawHintController(): PlayerWithdrawHintController {
    val context = LocalContext.current.applicationContext
    val appLanguage = context.currentAppLanguage()
    val controller = remember {
        PlayerWithdrawHintController(
            initialTiers = WithdrawConfigManager.load(context, appLanguage).tiers,
            dao = EconomyDatabase.get(context).economyDao(),
            lotteryStore = LotteryStore.get(context),
            loadLatestTiers = {
                WithdrawConfigManager.refreshFromRemote(context, appLanguage)
                WithdrawConfigManager.load(context, appLanguage).tiers
            },
        )
    }
    // 巴西专属引导位统一开关（首页/播放器首次引导 + 本浮窗三处同源）。
    controller.supportsSpecialWithdraw = specialWithdrawEnabled()
    LaunchedEffect(controller) { controller.observe() }
    return controller
}

/**
 * 播放器顶栏右侧的提现进度浮窗（设计稿 7067:1464）：Reel Perks 紫色药丸，替换原「Up to $9.99」促销
 * 徽标的位置，随顶栏 chrome 一同淡入淡出。
 *
 * 文案两态（数值纯白高亮）：
 *  - 还差集数：「Need 5 more episodes to cash out $0.1」（集数 / 金额随最近可及特殊档动态变化）；
 *  - 全部提完：「All withdrawal rewards are unlocked」。
 *
 * 入场动效与首页 [com.kineticafeel.shortdrama.ui.components.BalanceTipBubble] 同参数：
 * spring 低阻尼「果冻」过冲弹入 + 透明度淡入，以右缘为锚点弹出；chrome 反复显隐时只播首次。
 */
@Composable
fun PlayerWithdrawHintFloat(
    controller: PlayerWithdrawHintController,
    modifier: Modifier = Modifier,
) {
    val hint = controller.hint ?: return
    if (hint is PlayerWithdrawHint.NeedEpisodes && hint.episodes == 0) return
    val currency = LocalCurrencyController.current

    val text = when (hint) {
        is PlayerWithdrawHint.NeedEpisodes -> {
            val count = hint.episodes.toString()
            val amount = currency.formatTierAmount(hint.tier)
            highlightWhite(
                full = stringResource(R.string.player_withdraw_hint_need, hint.episodes, amount),
                parts = listOf(count, amount),
            )
        }

        PlayerWithdrawHint.AllUnlocked -> AnnotatedString(
            stringResource(R.string.player_withdraw_hint_all_unlocked),
        )
    }

    // 果冻入场：spring 低阻尼过冲弹入 + 透明度淡入。顶栏随 chrome 反复进出组合，
    // 只在首次出现播放（播放过则直接以终态起始），避免每次点亮 chrome 都重弹一次。
    val enter = remember { Animatable(if (controller.enterPlayed) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!controller.enterPlayed) {
            enter.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessMediumLow),
            )
            controller.enterPlayed = true
        }
    }

    // 文字自适应（同 ClaimPill 模式）：固定最多 2 行，从 11sp 逐步缩小到刚好放下为止，
    // 避免长文案（葡语）或大系统字号下折到第 3 行被外层行高裁掉。文案变化时重新收敛。
    var fontSize by remember(text) { mutableStateOf(HintFontSize) }
    var measured by remember(text) { mutableStateOf(false) }

    // 外层与顶栏行同高（仅约束下限、不裁内容），药丸在行内竖直居中。
    Box(
        modifier = modifier.heightIn(min = HintRowHeight),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(
            modifier = Modifier
                .graphicsLayer {
                    val s = enter.value
                    alpha = s.coerceIn(0f, 1f)
                    scaleX = s
                    scaleY = s
                    // 以右缘中心为锚点弹入，贴合屏幕右上角的出现位置。
                    transformOrigin = TransformOrigin(1f, 0.5f)
                }
                .clip(RoundedCornerShape(100))
                .background(PlayerControlPurple)
                .padding(horizontal = 8.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                color = HintBaseText,
                fontSize = fontSize,
                lineHeight = (fontSize.value + 3f).sp,
                fontWeight = FontWeight.Medium,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = 2,
                // 测量收敛前先不绘制，避免大字闪一帧（同 ClaimPill）。
                modifier = Modifier
                    .widthIn(max = HintTextMaxWidth)
                    .drawWithContent { if (measured) drawContent() },
                onTextLayout = { result ->
                    if (result.hasVisualOverflow && fontSize.value > HintMinFontSizeSp) {
                        fontSize = (fontSize.value - 0.5f).sp
                    } else {
                        measured = true
                    }
                },
            )
        }
    }
}

/** 把 [full] 中依次出现的 [parts] 各首个匹配片段标为纯白（其余保持默认的淡粉白）。 */
private fun highlightWhite(full: String, parts: List<String>) = buildAnnotatedString {
    var cursor = 0
    for (part in parts) {
        if (part.isEmpty()) continue
        val idx = full.indexOf(part, startIndex = cursor)
        if (idx < 0) continue
        if (idx > cursor) append(full.substring(cursor, idx))
        withStyle(SpanStyle(color = Color.White)) { append(part) }
        cursor = idx + part.length
    }
    if (cursor < full.length) append(full.substring(cursor))
}

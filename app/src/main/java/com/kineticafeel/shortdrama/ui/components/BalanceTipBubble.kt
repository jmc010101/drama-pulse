package com.kineticafeel.shortdrama.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.config.SpecialWithdrawTierResolution
import com.kineticafeel.shortdrama.config.WithdrawConfigManager
import com.kineticafeel.shortdrama.config.WithdrawTier
import com.kineticafeel.shortdrama.config.specialWithdrawEnabled
import com.kineticafeel.shortdrama.config.resolveSpecialWithdrawTier
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.data.economy.BalanceStore
import com.kineticafeel.shortdrama.data.economy.EconomyDao
import com.kineticafeel.shortdrama.data.economy.EconomyDatabase
import com.kineticafeel.shortdrama.data.economy.LotteryState
import com.kineticafeel.shortdrama.data.economy.LotteryStore
import com.kineticafeel.shortdrama.data.economy.WithdrawalStatus
import com.kineticafeel.shortdrama.data.economy.WithdrawalRecordEntity
import com.kineticafeel.shortdrama.data.economy.realPayoutCountsByTierId
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.theme.CoinGold
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.ceil

/** 非巴西地区的提现目标金额（基准美元值）。与 withdraw_config 的 $300 档（tier_04）同口径。 */
private const val WITHDRAW_TARGET_USD = 300.0

/** 气泡整体缩小到 0 时的入场起点；spring 会先过冲再回落到 1，形成「果冻弹入」。 */
private const val ENTER_FROM_SCALE = 0f

/**
 * 尾巴距气泡右缘的内边距。气泡右缘与余额胶囊右缘对齐，胶囊中心约在右缘左侧 52dp；
 * 尾巴宽 12dp（apex 在 end 内边距 + 6dp 处），故取 ~46dp 让 apex 正对胶囊中心。
 */
private val TAIL_END_PADDING = 46.dp

/**
 * 首页余额提示气泡的状态控制器：只持有「原始数据 + 本次运行是否已关闭」，
 * 文案与展示口径（币种 / 本地化）交由 [BalanceTipBubble] 在 Compose 上下文里拼装。
 *
 * 余额、累计观看进度、抽奖、签到与提现记录均与提现页同源，由 [observe] 持续同步；当前目标档位
 * 统一交给 [resolveSpecialWithdrawTier] 解析，远端新增特殊档无需在本入口单独适配。
 */
@Stable
class BalanceTipController internal constructor(
    private val balanceStore: BalanceStore,
    private val dao: EconomyDao,
    private val lotteryStore: LotteryStore,
    initialTiers: List<WithdrawTier>,
) {
    /** 当前是否巴西地区展示。由 [rememberBalanceTipController] 每次重组同步。 */
    var supportsSpecialWithdraw by mutableStateOf(false)

    /** 现金余额（美元基准值），null = 尚未读出（此时非巴西气泡先不弹）。 */
    var balance by mutableStateOf<Double?>(null)
        private set

    /** 本轮有效观看进度 = 累计观看集数 − 上次提现基线（兜底不为负）。 */
    var watchedEpisodes by mutableIntStateOf(0)
        private set

    private var tiers by mutableStateOf(initialTiers)
    private var maxCheckInStreak by mutableIntStateOf(0)
    private var lotteryState by mutableStateOf(LotteryState())
    private var withdrawnCents by mutableStateOf<Set<Long>>(emptySet())
    private var withdrawalRecords by mutableStateOf<List<WithdrawalRecordEntity>>(emptyList())
    private var watchSynced by mutableStateOf(false)
    private var checkInSynced by mutableStateOf(false)
    private var lotterySynced by mutableStateOf(false)
    private var withdrawalsSynced by mutableStateOf(false)

    /** 本次运行内用户是否已点关闭。冷启动重置（不持久化），故下次冷启动气泡恢复。 */
    var dismissed by mutableStateOf(false)
        private set

    /** 非巴西地区还差多少金额达标（差额 = 目标 − 余额，兜底不为负）；余额未读出时为 null。 */
    val shortfall: Double?
        get() = balance?.let { (WITHDRAW_TARGET_USD - it).coerceAtLeast(0.0) }

    /** 巴西区当前动态提醒档位；数据首轮同步前返回 null，避免先闪出错误目标。 */
    val specialTierResolution: SpecialWithdrawTierResolution?
        get() {
            if (!watchSynced || !checkInSynced || !lotterySynced || !withdrawalsSynced) return null
            return resolveSpecialWithdrawTier(
                tiers = tiers,
                supportsSpecialWithdraw = supportsSpecialWithdraw,
                watchedEpisodes = watchedEpisodes,
                maxCheckInStreak = maxCheckInStreak,
                lotteryDrawn = lotteryState.drawn,
                pendingLotteryWatchThreshold = lotteryState.pendingWatchThreshold,
                withdrawnCents = withdrawnCents,
                realPayoutCountsByTierId = realPayoutCountsByTierId(tiers, withdrawalRecords),
            )
        }

    /** 目标金额（美元基准值），供文案展示。 */
    val targetAmount: Double get() = WITHDRAW_TARGET_USD

    fun dismiss() {
        dismissed = true
    }

    fun updateWithdrawTiers(latest: List<WithdrawTier>) {
        tiers = latest
    }

    /** 并发收集余额、观看进度和档位可用条件，持续回填状态。 */
    internal suspend fun observe() = coroutineScope {
        launch { balanceStore.balance.collect { balance = it } }
        launch {
            dao.observeWithdrawWatchProgress().collect {
                watchedEpisodes = it.eligibleEpisodes
                watchSynced = true
            }
        }
        launch {
            dao.observeCheckIn().collect {
                maxCheckInStreak = (it?.maxStreakCount ?: 0).coerceAtLeast(0)
                checkInSynced = true
            }
        }
        launch {
            lotteryStore.state.collect {
                lotteryState = it
                lotterySynced = true
            }
        }
        launch {
            dao.observeWithdrawals().collect { records ->
                withdrawalRecords = records
                withdrawnCents = records
                    .filter { it.status != WithdrawalStatus.FAILED.wire }
                    .mapTo(mutableSetOf()) { it.amountCents }
                withdrawalsSynced = true
            }
        }
    }
}

/** 创建并记住一个 [BalanceTipController]，进入首页时并发收集余额 / 累计观看进度。 */
@Composable
fun rememberBalanceTipController(): BalanceTipController {
    val context = LocalContext.current.applicationContext
    val appLanguage = LocalAppLanguage.current
    val config by remember(context, appLanguage) {
        WithdrawConfigManager.configFlow(context, appLanguage)
    }.collectAsState(initial = WithdrawConfigManager.load(context, appLanguage))
    val controller = remember {
        BalanceTipController(
            balanceStore = BalanceStore.get(context),
            dao = EconomyDatabase.get(context).economyDao(),
            lotteryStore = LotteryStore.get(context),
            initialTiers = config.tiers,
        )
    }
    controller.updateWithdrawTiers(config.tiers)
    // 语言可运行时切换：每次重组按统一巴西推广门禁同步，巴西 / 非巴西两套文案随之互斥切换。
    controller.supportsSpecialWithdraw = specialWithdrawEnabled()
    LaunchedEffect(controller) { controller.observe() }
    return controller
}

/**
 * 首页搜索栏下方、余额胶囊正下方的余额提示气泡（轻量 Tips）。冷启动展示、右上角可关闭。
 *
 * 文案按地区互斥：
 *  - 非巴西：未达标「Need $XXX for $300 withdraw」（XXX = 300 − 余额，实时更新）/ 达标「You can withdraw now!」；
 *  - 巴西：未达标「Watch XXX more episodes to cash out」（XXX = 当前特殊档剩余集数）/ 当前可用档全部达标
 *    「Your withdrawal is available」。
 *
 * 无对应条件（巴西但配置无看剧门槛、或余额尚未读出）时不渲染。整体带「果冻」动效：spring 过冲弹入 + 轻微循环挤压。
 */
@Composable
fun BalanceTipBubble(
    controller: BalanceTipController,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (controller.dismissed) return

    val text = balanceTipMessage(controller) ?: return

    // 果冻入场：spring 低阻尼过冲弹入 + 透明度淡入（首次组合触发一次）。
    val enter = remember { Animatable(ENTER_FROM_SCALE) }
    LaunchedEffect(Unit) {
        enter.animateTo(
            targetValue = 1f,
            animationSpec = spring(dampingRatio = 0.42f, stiffness = Spring.StiffnessMediumLow),
        )
    }

    Box(
        modifier = modifier.graphicsLayer {
            val s = enter.value
            alpha = s.coerceIn(0f, 1f)
            // 入场缩放从右上角（贴近尾巴 / 余额胶囊）为锚点，弹入更自然。
            scaleX = s
            scaleY = s
            transformOrigin = TransformOrigin(0.86f, 0f)
        },
    ) {
        // 尾巴锚定在气泡右侧固定距离处（≈余额胶囊中心正下方），apex 朝上；
        // 用 End 对齐 + 固定 end 内边距，文案宽度随地区变化时尾巴仍稳定指向胶囊。
        Column(horizontalAlignment = Alignment.End) {
            Canvas(
                modifier = Modifier
                    .padding(end = TAIL_END_PADDING)
                    .size(width = 12.dp, height = 7.dp),
            ) {
                val tail = Path().apply {
                    moveTo(size.width / 2f, 0f)
                    lineTo(0f, size.height)
                    lineTo(size.width, size.height)
                    close()
                }
                drawPath(tail, color = BubbleBackground)
            }
            // Text 换行时会填满约束宽度，导致背景比文字宽出一块。故先在 widthIn 上限内自由换行，
            // 用 onTextLayout 量出最长行宽，再把气泡宽度收缩到「最长行 + 左右内边距」，让背景严丝合缝包裹文字。
            val density = LocalDensity.current
            val hPadding = 12.dp
            val hPaddingPx = with(density) { hPadding.roundToPx() }
            var contentWidthPx by remember(text) { mutableStateOf<Int?>(null) }
            val widthMod = contentWidthPx?.let { w ->
                Modifier.width(with(density) { (w + hPaddingPx * 2).toDp() })
            } ?: Modifier.widthIn(max = 176.dp)
            Text(
                text = text,
                color = Color.White,
                fontSize = 12.sp,
                onTextLayout = { result ->
                    var maxLine = 0
                    for (i in 0 until result.lineCount) {
                        val lineWidth = result.getLineRight(i) - result.getLineLeft(i)
                        maxLine = maxOf(maxLine, ceil(lineWidth).toInt())
                    }
                    if (contentWidthPx != maxLine) contentWidthPx = maxLine
                },
                modifier = Modifier
                    .then(widthMod)
                    .clip(RoundedCornerShape(12.dp))
                    .background(BubbleBackground)
                    .noRippleClickable(onClick)
                    .padding(horizontal = hPadding, vertical = 8.dp),
            )
        }
        // 独立覆盖层扩大关闭热区，不撑大气泡；18dp 圆底及叉号保持原位。
        Box(modifier = Modifier.matchParentSize()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 20.dp, y = (-16).dp)
                    .size(48.dp)
                    .noRippleClickable { controller.dismiss() },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.4f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.cd_close),
                        tint = Color.White,
                        modifier = Modifier.size(11.dp),
                    )
                }
            }
        }
    }
}

/** 气泡底色：纯黑半透明（≈60%），与设计稿一致的通透感，压在 Banner 上文字仍清晰。 */
private val BubbleBackground = Color(0x99000000)

/** 把 [full] 中依次出现的 [parts] 各首个匹配片段标为金色 Medium（其余保持传入的默认色）。 */
private fun highlightGold(full: String, parts: List<String>) = buildAnnotatedString {
    var cursor = 0
    for (part in parts) {
        if (part.isEmpty()) continue
        val idx = full.indexOf(part, startIndex = cursor)
        if (idx < 0) continue
        if (idx > cursor) append(full.substring(cursor, idx))
        withStyle(SpanStyle(color = CoinGold, fontWeight = FontWeight.Medium)) {
            append(part)
        }
        cursor = idx + part.length
    }
    if (cursor < full.length) append(full.substring(cursor))
}

/** 首页与常驻通知复用同一条件和文案；关闭首页气泡不会关闭提现进度通知。 */
@Composable
fun balanceTipMessage(controller: BalanceTipController): androidx.compose.ui.text.AnnotatedString? =
    balanceTipMessage(controller, LocalContext.current, LocalCurrencyController.current::formatCompact)

internal fun balanceTipMessage(
    controller: BalanceTipController,
    context: android.content.Context,
    formatAmount: (Double) -> String,
): androidx.compose.ui.text.AnnotatedString? {
    if (!controller.supportsSpecialWithdraw) {
        return balanceAmountTipMessage(
            balance = controller.balance, target = controller.targetAmount, formatAmount = formatAmount,
            goalMessage = { context.getString(R.string.balance_tip_goal, it) },
            needMessage = { need, goal -> context.getString(R.string.balance_tip_need_amount, need, goal) },
            readyMessage = { context.getString(R.string.balance_tip_can_withdraw) },
        )
    }
    return when (val resolution = controller.specialTierResolution) {
        is SpecialWithdrawTierResolution.Ready -> buildAnnotatedString {
            withStyle(SpanStyle(color = CoinGold, fontWeight = FontWeight.Medium)) {
                append(context.getString(R.string.balance_tip_available))
            }
        }
        is SpecialWithdrawTierResolution.Pending -> {
            val count = resolution.remainingEpisodes.toString()
            highlightGold(context.getString(R.string.balance_tip_watch_more, resolution.remainingEpisodes), listOf(count))
        }
        else -> null
    }
}

/** Shared non-special-market balance rules and copy for the home bubble and B notification. */
internal fun balanceAmountTipMessage(
    balance: Double?, target: Double, formatAmount: (Double) -> String,
    goalMessage: (String) -> String, needMessage: (String, String) -> String, readyMessage: () -> String,
): AnnotatedString? {
    if (balance == null || !balance.isFinite() || balance < 0 || !target.isFinite() || target <= 0) return null
    if (balance >= target) return buildAnnotatedString {
        withStyle(SpanStyle(color = CoinGold, fontWeight = FontWeight.Medium)) { append(readyMessage()) }
    }
    val goal = formatAmount(target)
    val need = formatAmount((target - balance).coerceAtLeast(0.0))
    // Zero and tiny balances must not render identical remaining/target amounts twice.
    return if (balance == 0.0 || need == goal) {
        highlightGold(goalMessage(goal), listOf(goal))
    } else {
        highlightGold(needMessage(need, goal), listOf(need, goal))
    }
}

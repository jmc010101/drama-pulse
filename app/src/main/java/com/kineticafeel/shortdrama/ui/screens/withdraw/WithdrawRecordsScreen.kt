package com.kineticafeel.shortdrama.ui.screens.withdraw

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.analytics.TrackReelPerksPage
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.WithdrawConfigManager
import com.kineticafeel.shortdrama.data.LocalCurrencyController
import com.kineticafeel.shortdrama.data.economy.RewardEntryEntity
import com.kineticafeel.shortdrama.data.economy.WithdrawalRecord
import com.kineticafeel.shortdrama.data.economy.WithdrawalRepository
import com.kineticafeel.shortdrama.data.economy.WithdrawalStatus
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.ui.screens.player.noRippleClickable
import com.kineticafeel.shortdrama.ui.theme.BadgeOrange
import com.kineticafeel.shortdrama.ui.theme.ReelPerksRewardPurple
import com.kineticafeel.shortdrama.ui.theme.TextSecondary
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val HistoryCardSurface = Color(0xFF1A1A23)
internal val HistoryRowDivider = Color(0xFF2A2A33)
private val HistorySurface = Color(0xFF060606)
private val StatusPending = BadgeOrange            // 待审核（橙）
private val StatusCredited = Color(0xFF1AA251)     // 已到账（绿）
private val StatusFailed = Color(0xFFFF4D5E)       // 失败（红）
private val HorizontalMargin = 16.dp

internal val HistoryTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

/**
 * 奖励历史的提现页签沿用提现状态查询与姓名更正入口，奖励页签读取已提交的流水。
 */
@Composable
fun WithdrawRecordsScreen(
    onBack: () -> Unit,
    showRewardsFirst: Boolean = false,
    rewards: List<RewardEntryEntity>? = null,
    canDouble: (RewardEntryEntity) -> Boolean = { false },
    onDouble: (RewardEntryEntity) -> Unit = {},
) {
    val (showRewards, selectRewards) = remember(showRewardsFirst) { mutableStateOf(showRewardsFirst) }
    TrackReelPerksPage("reward_history")
    // 提现页签保留原有的提现记录曝光和离开埋点。
    TrackReelPerksPage(ReelPerksAnalytics.Page.WITHDRAW_RECORDS, visible = !showRewards)
    Column(Modifier.fillMaxSize().background(HistorySurface).statusBarsPadding()) {
        RecordsTopBar(onBack)
        RecordsTabs(showRewards, selectRewards)
        if (showRewards) {
            // 两个页签都等待 Room 首条结果，避免有记录时短暂闪出空态。
            rewards?.let { RewardHistoryList(it, canDouble, onDouble) }
        } else {
            WithdrawalHistoryTab(onBack)
        }
    }
}

@Composable
private fun WithdrawalHistoryTab(onBack: () -> Unit) {
    val context = LocalContext.current
    val appLanguage = LocalAppLanguage.current
    val currency = LocalCurrencyController.current
    val repository = remember { WithdrawalRepository.get(context) }
    val payoutGateway = remember { WithdrawPayoutController.get(context) }
    val market = AppMarket.current(appLanguage)
    val recordsController = remember(repository, payoutGateway, market) {
        WithdrawRecordsController(repository, payoutGateway,
            allowNameMismatchRefund = market.supportsPayeeNameCorrection) { record ->
            // Keep same-numbered orders from different payout markets isolated.
            !market.supportsPayeeNameCorrection || record.matchesNameCheckedMarket(market)
        }
    }
    val observedRecords by remember(repository) { repository.observeRecords() }.collectAsState(initial = null)
    val withdrawConfig by remember(context, appLanguage) {
        WithdrawConfigManager.configFlow(context, appLanguage)
    }.collectAsState(initial = WithdrawConfigManager.load(context, appLanguage))
    val paymentStore = remember { PaymentAccountStore.get(context) }
    var selectedRecord by remember(market) { mutableStateOf<WithdrawalRecord?>(null) }
    var editingRecord by remember(market) { mutableStateOf<WithdrawalRecord?>(null) }

    // Only an explicit detail click checks a single order; list refresh remains batched.
    LaunchedEffect(selectedRecord?.id, market) {
        selectedRecord?.takeIf {
            it.matchesNameCheckedMarket(market)
        }?.let { recordsController.refreshRecord(it) }
    }

    LaunchedEffect(recordsController) {
        recordsController.refreshPendingRecords()
    }

    val records = observedRecords ?: return
    val zone = ZoneId.systemDefault()
    val monthLocale = remember(appLanguage) { Locale.forLanguageTag(appLanguage.tag) }
    // 倒序记录按「年-月」连续分组，组头取该月份的本地化名称。
    val groups = remember(records, monthLocale, zone) { groupByMonth(records, zone, monthLocale) }
    val formatRecordAmount: (WithdrawalRecord) -> String = { record ->
        currency.formatWithdrawalRecordAmount(record, withdrawConfig.tiers)
    }

    Box(Modifier.fillMaxSize()) {
        if (groups.isEmpty()) {
            HistoryEmptyState(R.string.withdraw_history_empty)
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = HorizontalMargin),
                contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                groups.forEach { group ->
                    item(key = group.key) {
                        MonthSection(
                            group = group,
                            formatAmount = formatRecordAmount,
                            onRecordClick = { selectedRecord = it },
                        )
                    }
                }
            }
        }

        selectedRecord?.let { selected ->
            val record = records.firstOrNull { it.id == selected.id } ?: selected
            val nameMismatch = record.matchesNameCheckedMarket(market) &&
                record.status == WithdrawalStatus.FAILED && isPayeeNameMismatch(3, record.failureReason)
            WithdrawRecordDetailDialog(
                amount = formatRecordAmount(record),
                method = record.method,
                account = record.account,
                status = stringResource(record.status.labelRes()),
                time = formatTime(record.createdAtMillis),
                recordNo = record.serverRecordNo?.takeIf { it.isNotBlank() },
                onDismiss = { selectedRecord = null },
                nameMismatch = nameMismatch,
                nameMismatchMessageRes = if (record.indonesiaWallet != null) R.string.wallet_name_mismatch else R.string.pix_name_mismatch,
                onCorrectAccount = if (nameMismatch) {
                    { editingRecord = record; selectedRecord = null }
                } else null,
            )
        }
        editingRecord?.let { record ->
            val saved = paymentStore.account.value
            val initial = record.accountForNameCorrection(saved)
            LinkPixAccountDialog(
                paymentMethod = initial.method,
                initial = initial,
                targetOrg = initial.targetOrg,
                nameMismatch = true,
                onConfirm = { updated ->
                    ReelPerksAnalytics.paymentAccountBind(updated, isEdit = initial == saved)
                    paymentStore.bind(updated)
                    editingRecord = null
                    // Return to the regular withdrawal flow; never resubmit a historical order.
                    onBack()
                },
                onDismiss = { editingRecord = null },
            )
        }
    }
}

@Composable
private fun RecordsTopBar(onBack: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(44.dp),
    ) {
        val interaction = remember { MutableInteractionSource() }
        Icon(
            painter = painterResource(R.drawable.ic_arrow_back),
            contentDescription = stringResource(R.string.cd_back),
            tint = Color.White,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 8.dp)
                .size(40.dp)
                .clickable(interactionSource = interaction, indication = null, onClick = onBack)
                .padding(8.dp),
        )
        Text(
            text = stringResource(R.string.reward_wallet_history),
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.align(Alignment.Center),
        )
    }
}

@Composable
private fun RecordsTabs(showRewards: Boolean, select: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = HorizontalMargin).padding(top = 16.dp)
            .clip(RoundedCornerShape(50)).background(HistoryCardSurface).selectableGroup(),
    ) {
        for (choice in listOf(true, false)) {
            val selected = showRewards == choice
            Box(
                modifier = Modifier.weight(1f).heightIn(min = 42.dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (selected) ReelPerksRewardPurple else Color.Transparent)
                    .selectable(selected = selected, role = Role.Tab, onClick = { select(choice) })
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    stringResource(if (choice) R.string.reward_history_rewards else R.string.reward_history_withdrawals),
                    color = if (selected) Color.White else TextSecondary,
                    fontSize = 14.sp,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun MonthSection(
    group: MonthGroup,
    formatAmount: (WithdrawalRecord) -> String,
    onRecordClick: (WithdrawalRecord) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            text = group.label,
            color = Color.White,
            fontSize = 16.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(HistoryCardSurface)
                .padding(horizontal = 16.dp, vertical = 7.dp),
        ) {
            group.records.forEachIndexed { index, record ->
                RecordRow(
                    record = record,
                    amountText = formatAmount(record),
                    onClick = { onRecordClick(record) },
                )
                if (index != group.records.lastIndex) {
                    HorizontalDivider(color = HistoryRowDivider)
                }
            }
        }
    }
}

@Composable
private fun RecordRow(record: WithdrawalRecord, amountText: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .noRippleClickable(onClick = onClick)
            .heightIn(min = 70.dp)
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_reelperks_dollar),
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                )
                Text(
                    text = amountText,
                    color = Color.White,
                    fontSize = 18.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Text(
                text = formatTime(record.createdAtMillis),
                color = TextSecondary,
                fontSize = 14.sp,
                lineHeight = 16.sp,
            )
        }
        val statusColor = record.status.color()
        Text(
            text = stringResource(record.status.labelRes()),
            color = statusColor,
            fontSize = 14.sp,
            lineHeight = 16.sp,
            textAlign = TextAlign.End,
        )
    }
}

private fun WithdrawalStatus.labelRes(): Int = when (this) {
    WithdrawalStatus.PENDING -> R.string.withdraw_status_pending
    WithdrawalStatus.CREDITED -> R.string.withdraw_status_credited
    WithdrawalStatus.FAILED -> R.string.withdraw_status_failed
}

private fun WithdrawalStatus.color(): Color = when (this) {
    WithdrawalStatus.PENDING -> StatusPending
    WithdrawalStatus.CREDITED -> StatusCredited
    WithdrawalStatus.FAILED -> StatusFailed
}

private fun formatTime(millis: Long): String =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(HistoryTimeFormatter)

/* ----------------------------- 分组 ----------------------------- */

private data class MonthGroup(val key: String, val label: String, val records: List<WithdrawalRecord>)

/** 把倒序记录按「年-月」连续分组（保持倒序），组头用该月份的本地化名称。 */
private fun groupByMonth(
    records: List<WithdrawalRecord>,
    zone: ZoneId,
    locale: Locale,
): List<MonthGroup> {
    if (records.isEmpty()) return emptyList()
    val monthFormatter = DateTimeFormatter.ofPattern("LLLL", locale)
    val result = mutableListOf<MonthGroup>()
    var currentKey: String? = null
    var bucket = mutableListOf<WithdrawalRecord>()
    var currentLabel = ""
    for (record in records) {
        val date = Instant.ofEpochMilli(record.createdAtMillis).atZone(zone).toLocalDate()
        val key = "${date.year}-${date.monthValue}"
        if (key != currentKey) {
            if (bucket.isNotEmpty()) result.add(MonthGroup(currentKey!!, currentLabel, bucket))
            bucket = mutableListOf()
            currentKey = key
            currentLabel = date.format(monthFormatter)
                .replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
        }
        bucket.add(record)
    }
    if (bucket.isNotEmpty()) result.add(MonthGroup(currentKey!!, currentLabel, bucket))
    return result
}

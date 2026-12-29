package com.kineticafeel.shortdrama.ui.screens.withdraw

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kineticafeel.shortdrama.R
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.data.economy.RewardEntryEntity
import com.kineticafeel.shortdrama.i18n.LocalAppLanguage
import com.kineticafeel.shortdrama.ui.components.RewardCoinIcon
import com.kineticafeel.shortdrama.ui.components.RewardInlineCoin
import com.kineticafeel.shortdrama.ui.components.WalletAdMark
import com.kineticafeel.shortdrama.ui.components.formatWalletCash
import com.kineticafeel.shortdrama.ui.components.rewardInlineCoin
import com.kineticafeel.shortdrama.ui.components.rewardInlineCoinContent
import com.kineticafeel.shortdrama.ui.components.walletCoinNumber
import com.kineticafeel.shortdrama.ui.theme.ReelPerksRewardPurple
import com.kineticafeel.shortdrama.ui.theme.TextSecondary
import java.math.BigDecimal
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class RewardHistoryRow(val entry: RewardEntryEntity, val totalAmount: Long, val doubled: Boolean)

/** 双倍有独立入账流水，历史列表把它显示在原领取日期下。 */
internal fun rewardHistoryRows(entries: List<RewardEntryEntity>): List<RewardHistoryRow> {
    val extras = entries.filter { it.baseGrantId != null }.groupBy(RewardEntryEntity::baseGrantId)
    return entries.asSequence()
        .filter { it.baseGrantId == null }
        .sortedWith(compareByDescending<RewardEntryEntity> { it.createdAtMillis }.thenByDescending { it.id })
        .map { entry ->
            val appended = extras[entry.id].orEmpty()
            RewardHistoryRow(entry, entry.amount + appended.sumOf { it.amount }, appended.isNotEmpty())
        }.toList()
}

@Composable
internal fun RewardHistoryList(
    entries: List<RewardEntryEntity>,
    canDouble: (RewardEntryEntity) -> Boolean,
    onDouble: (RewardEntryEntity) -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val language = LocalAppLanguage.current
    val locale = remember(language) { Locale.forLanguageTag(language.tag) }
    val monthFormatter = remember(locale) { DateTimeFormatter.ofPattern("LLLL", locale) }
    val groups = remember(entries, zone) {
        rewardHistoryRows(entries).groupBy { YearMonth.from(Instant.ofEpochMilli(it.entry.createdAtMillis).atZone(zone)) }
    }
    val showMonthYear = groups.keys.map { it.year }.distinct().size > 1
    val yearFormatter = remember(locale) { DateTimeFormatter.ofPattern("LLLL yyyy", locale) }
    if (groups.isEmpty()) {
        HistoryEmptyState(R.string.reward_history_empty)
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        groups.forEach { (month, records) ->
            item(key = month.toString()) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        month.format(if (showMonthYear) yearFormatter else monthFormatter)
                            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() },
                        color = Color.White,
                        fontSize = 16.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(HistoryCardSurface).padding(horizontal = 16.dp, vertical = 7.dp),
                    ) {
                        records.forEachIndexed { index, record ->
                            RewardRecordRow(
                                row = record,
                                time = Instant.ofEpochMilli(record.entry.createdAtMillis).atZone(zone).format(HistoryTimeFormatter),
                                onDouble = if (!record.doubled && record.entry.doubleEligible && canDouble(record.entry)) {
                                    { onDouble(record.entry) }
                                } else null,
                            )
                            if (index < records.lastIndex) HorizontalDivider(color = HistoryRowDivider)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun HistoryEmptyState(@StringRes message: Int) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(stringResource(message), color = TextSecondary, textAlign = TextAlign.Center)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RewardRecordRow(
    row: RewardHistoryRow,
    time: String,
    onDouble: (() -> Unit)?,
) {
    val entry = row.entry
    val isCoin = entry.asset == "COIN"
    val displayed = if (isCoin) walletCoinNumber(row.totalAmount) else formatOriginalRewardCash(entry)
    val sign = if (row.totalAmount > 0) "+" else ""
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 70.dp).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.align(Alignment.CenterVertically),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (isCoin) {
                        RewardCoinIcon(Modifier.size(20.dp))
                    } else {
                        Image(painterResource(R.drawable.ic_reelperks_dollar), null, Modifier.size(24.dp))
                    }
                    Text(sign + displayed, color = Color.White, fontSize = 18.sp, lineHeight = 22.sp,
                        fontWeight = FontWeight.SemiBold)
                }
                if (onDouble != null) {
                    RewardRecordDoubleAction(
                        text = stringResource(R.string.reward_double_extra, "$RewardInlineCoin${walletCoinNumber(entry.amount)}"),
                        onClick = onDouble,
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                }
            }
            Text(time, color = TextSecondary, fontSize = 14.sp, lineHeight = 16.sp)
        }
        Box(Modifier.weight(0.44f), contentAlignment = Alignment.CenterEnd) {
            Text(
                stringResource(entry.source.rewardSourceLabel(entry.asset)),
                color = Color.White,
                fontSize = 14.sp,
                lineHeight = 16.sp,
                textAlign = TextAlign.End,
            )
        }
    }
}

@Composable
private fun RewardRecordDoubleAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = modifier.heightIn(min = 28.dp).clip(shape)
            .background(Color(0xFF2E246E))
            .border(1.dp, ReelPerksRewardPurple, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WalletAdMark(Modifier.size(16.dp))
        Text(rewardInlineCoin(text), inlineContent = rewardInlineCoinContent(14),
            color = Color(0xFFFFCD4A),
            fontSize = 12.sp, lineHeight = 15.sp,
            fontWeight = FontWeight.Medium)
    }
}

// 使用流水保存的币种与金额，切换应用地区时仍按原交易展示。
internal fun formatOriginalRewardCash(entry: RewardEntryEntity): String {
    val amount = entry.localAmount?.toBigDecimalOrNull() ?: BigDecimal.valueOf(entry.amount, 6)
    val bookMarket = entry.market?.let(AppMarket::fromCountry) ?: AppMarket.DEFAULT
    return runCatching { formatWalletCash(amount, bookMarket, entry.currency) }
        .getOrElse { "${entry.currency} ${amount.toPlainString()}" }
}

@StringRes
private fun String.rewardSourceLabel(asset: String): Int = when (this) {
    "coin_exchange" -> R.string.reward_exchange
    "withdrawal", "withdrawal_debit", "withdrawal_refund" -> R.string.reward_history_withdrawals
    "check_in" -> R.string.reward_history_checkin
    "watch_ads_earn_cash" -> R.string.reward_history_watch_ads
    "daily_task", "rewarded_ad" -> R.string.reward_history_task
    "drama_ring" -> R.string.reward_history_watch
    "treasure_chest" -> R.string.reward_history_chest
    "new_user" -> R.string.new_user_reward_title
    "lottery" -> R.string.reward_spin_title
    "interactive_ad" -> R.string.reward_history_game
    "cash_prize_pool" -> if (asset == "COIN") R.string.reward_history_task else R.string.reward_pool_title
    else -> R.string.reward_history_official
}

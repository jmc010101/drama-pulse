package com.kineticafeel.shortdrama.data.economy

import com.kineticafeel.shortdrama.config.WithdrawTier
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToLong

/**
 * 按稳定 tierId 汇总真实提现接口成功受理次数。
 *
 * `serverRecordNo` 非空是支付服务成功创建订单并返回 Id 的持久化凭证；无论后续 payout/check 最终成功
 * 或失败，通常都占用次数；已按姓名不匹配返还的订单除外。
 *
 * 旧版本记录没有 tierId：仅当记录金额能唯一匹配当前配置中的一个档位时才兼容归档；金额无法匹配或
 * 匹配到多个档位时跳过，避免远端调价后把历史次数累计到错误档位。
 */
fun realPayoutCountsByTierId(
    tiers: List<WithdrawTier>,
    records: List<WithdrawalRecordEntity>,
): Map<String, Int> {
    val uniqueTierIdByAmount = tiers.uniqueTierIdByAmount()

    return records
        .asSequence()
        .filter { !it.serverRecordNo.isNullOrBlank() && !it.nameMismatchRefunded }
        .mapNotNull { it.resolvedTierId(uniqueTierIdByAmount) }
        .groupingBy { it }
        .eachCount()
}

/**
 * 统计 [tierId] 在 [nowMillis] 所在本地自然日内已被真实 API 成功受理的次数。
 * 计数口径与 [realPayoutCountsByTierId] 一致：仅 `serverRecordNo` 非空且未返还的记录计入，旧记录按唯一金额归档。
 */
fun realPayoutCountForTierOnLocalDay(
    tiers: List<WithdrawTier>,
    records: List<WithdrawalRecordEntity>,
    tierId: String,
    nowMillis: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
): Int {
    if (tierId.isBlank()) return 0
    val targetDate = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
    val uniqueTierIdByAmount = tiers.uniqueTierIdByAmount()
    return records.count { record ->
        !record.serverRecordNo.isNullOrBlank() && !record.nameMismatchRefunded &&
            record.resolvedTierId(uniqueTierIdByAmount) == tierId &&
            Instant.ofEpochMilli(record.createdAtMillis).atZone(zoneId).toLocalDate() == targetDate
    }
}

/** 当日本地自然日全部真实接口成功受理次数，包含已从当前配置移除的档位及无 tierId 的旧记录。 */
fun realPayoutCountOnLocalDay(
    records: List<WithdrawalRecordEntity>,
    nowMillis: Long,
    zoneId: ZoneId = ZoneId.systemDefault(),
): Int {
    val targetDate = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
    return records.count { record ->
        !record.serverRecordNo.isNullOrBlank() &&
            Instant.ofEpochMilli(record.createdAtMillis).atZone(zoneId).toLocalDate() == targetDate
    }
}

private fun List<WithdrawTier>.uniqueTierIdByAmount(): Map<Long, String> =
    groupBy { it.amountCents() }
        .mapNotNull { (amountCents, matches) ->
            matches.singleOrNull()?.id?.takeIf { it.isNotBlank() }?.let { amountCents to it }
        }
        .toMap()

private fun WithdrawalRecordEntity.resolvedTierId(uniqueTierIdByAmount: Map<Long, String>): String? =
    tierId?.takeIf { it.isNotBlank() } ?: uniqueTierIdByAmount[amountCents]

private fun WithdrawTier.amountCents(): Long = (amount * 100.0).roundToLong()

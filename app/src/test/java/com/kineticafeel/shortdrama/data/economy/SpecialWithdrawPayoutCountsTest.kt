package com.kineticafeel.shortdrama.data.economy

import com.kineticafeel.shortdrama.config.WithdrawPayout
import com.kineticafeel.shortdrama.config.WithdrawThreshold
import com.kineticafeel.shortdrama.config.WithdrawTier
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class SpecialWithdrawPayoutCountsTest {
    @Test
    fun exposureCountIncludesAllAcceptedTiersAndUsesLocalMidnight() {
        val now = Instant.parse("2026-09-28T04:00:00Z").toEpochMilli()
        val dayStart = Instant.parse("2026-09-28T03:00:00Z").toEpochMilli()
        val records = listOf(
            record("removed_tier", 2, "one", dayStart),
            record(null, 20, "legacy", now),
            record("tier_01", 10, "accepted_then_failed", now).copy(status = WithdrawalStatus.FAILED.wire),
            record("tier_01", 10, "yesterday", dayStart - 1),
            record("tier_01", 10, "tomorrow", dayStart + 86_400_000),
            record("tier_01", 10, null, now),
            record("tier_01", 10, "", now),
        )
        assertEquals(3, realPayoutCountOnLocalDay(records, now, ZoneId.of("America/Sao_Paulo")))
        assertEquals(0, realPayoutCountOnLocalDay(emptyList(), now, ZoneId.of("UTC")))
    }

    private val low = tier("tier_01", 0.1)
    private val high = tier("tier_02", 0.3)

    @Test
    fun countsOnlyRealApiRecordsPerTierId() {
        val counts = realPayoutCountsByTierId(
            tiers = listOf(low, high),
            records = listOf(
                record(tierId = low.id, amountCents = 10, recordNo = "r1"),
                record(tierId = low.id, amountCents = 10, recordNo = "r2"),
                record(tierId = high.id, amountCents = 30, recordNo = "r3"),
                record(tierId = low.id, amountCents = 10, recordNo = null),
            ),
        )

        assertEquals(mapOf(low.id to 2, high.id to 1), counts)
    }

    @Test
    fun legacyRecordWithoutTierIdUsesUniqueAmountMatch() {
        val counts = realPayoutCountsByTierId(
            tiers = listOf(low, high),
            records = listOf(record(tierId = null, amountCents = 30, recordNo = "legacy")),
        )

        assertEquals(mapOf(high.id to 1), counts)
    }

    @Test
    fun ambiguousLegacyAmountIsNotAssignedToWrongTier() {
        val duplicate = tier("duplicate", 0.1)
        val counts = realPayoutCountsByTierId(
            tiers = listOf(low, duplicate),
            records = listOf(record(tierId = null, amountCents = 10, recordNo = "legacy")),
        )

        assertEquals(emptyMap<String, Int>(), counts)
    }

    @Test
    fun dailyCountIsPerTierAndUsesLocalCalendarDay() {
        val now = Instant.parse("2026-08-03T12:00:00Z").toEpochMilli()
        val yesterday = Instant.parse("2026-08-02T12:00:00Z").toEpochMilli()
        val records = listOf(
            record(low.id, 10, "low_today_1", now),
            record(low.id, 10, "low_today_2", now),
            record(low.id, 10, "low_yesterday", yesterday),
            record(high.id, 30, "high_today", now),
            record(low.id, 10, null, now),
        )

        assertEquals(
            2,
            realPayoutCountForTierOnLocalDay(
                tiers = listOf(low, high),
                records = records,
                tierId = low.id,
                nowMillis = now,
                zoneId = ZoneId.of("UTC"),
            ),
        )
        assertEquals(
            1,
            realPayoutCountForTierOnLocalDay(
                tiers = listOf(low, high),
                records = records,
                tierId = high.id,
                nowMillis = now,
                zoneId = ZoneId.of("UTC"),
            ),
        )
    }

    private fun tier(id: String, amount: Double) = WithdrawTier(
        id = id,
        amount = amount,
        threshold = WithdrawThreshold(watch = 1),
        limit = 0,
        payout = WithdrawPayout(serviceTierIndex = 0),
    )

    private fun record(
        tierId: String?,
        amountCents: Long,
        recordNo: String?,
        createdAtMillis: Long = 1L,
    ) = WithdrawalRecordEntity(
        tierId = tierId,
        amountCents = amountCents,
        method = "PIX",
        account = "account",
        serverRecordNo = recordNo,
        status = WithdrawalStatus.PENDING.wire,
        createdAtMillis = createdAtMillis,
    )
}

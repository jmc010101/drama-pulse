package com.kineticafeel.shortdrama.data.economy

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * 现金池期次的本地日期和对应实际时刻。
 *
 * @property startsOn 期次第一天。
 * @property endsOn 下一期第一天。
 * @property startsAtMillis 开始日零点的 Unix 毫秒时间戳。
 * @property endsAtMillis 结束边界零点的 Unix 毫秒时间戳。
 */
internal data class CashPoolWindow(
    val startsOn: LocalDate,
    val endsOn: LocalDate,
    val startsAtMillis: Long,
    val endsAtMillis: Long,
)

/** 活动期按业务当地日历推算，夏令时切换时一日可以短于或长于 24 小时。 */
internal fun cashPoolWindow(today: LocalDate, startsOn: LocalDate, days: Int, zone: ZoneId): CashPoolWindow? {
    val elapsedDays = ChronoUnit.DAYS.between(startsOn, today)
    if (elapsedDays < 0 || days <= 0) return null
    val start = startsOn.plusDays(elapsedDays / days * days)
    val end = start.plusDays(days.toLong())
    return CashPoolWindow(start, end, start.atStartOfDay(zone).toInstant().toEpochMilli(),
        end.atStartOfDay(zone).toInstant().toEpochMilli())
}

/** 每位模拟参与者按 1 计入分母，实际用户沿用做任务累积的倍率。奖金按本币最小单位向下取整。 */
internal fun cashPoolPrize(pool: BigDecimal, userWeight: BigDecimal, simulatedParticipants: Int,
                          currencyDecimals: Int): BigDecimal {
    if (userWeight.signum() == 0) return BigDecimal.ZERO
    val allWeights = userWeight + simulatedParticipants.toBigDecimal()
    return pool.multiply(userWeight).divide(allWeights, currencyDecimals, RoundingMode.DOWN)
}

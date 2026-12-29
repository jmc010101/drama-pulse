package com.kineticafeel.shortdrama.data.economy

import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.CashPoolTaskConfig
import com.kineticafeel.shortdrama.config.CashPrizePoolConfig
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CashPoolRepositoryTest {
    private val market = AppMarket.UNITED_STATES
    private val zone = ZoneId.of("America/New_York")
    private val window = cashPoolWindow(LocalDate.parse("2026-12-02"), LocalDate.parse("2026-12-01"), 7, zone)!!
    private val watchTime = CashPoolTask.WATCH_TIME
    private val checkIn = CashPoolTask.CHECK_IN
    private val rules = CashPrizePoolConfig(true, 3, BigDecimal("1.00"), CashPoolTask.entries.associate { task ->
        task.taskId to when (task) {
            watchTime -> CashPoolTaskConfig(900_000L, 1, BigDecimal("0.10"), 2000L)
            checkIn -> CashPoolTaskConfig(1L, 1, BigDecimal("0.02"), 1000L)
            else -> CashPoolTaskConfig(1L, null, BigDecimal("0.10"), 2000L)
        }
    }, listOf(10..10), mapOf(market.key to BigDecimal("5000")))
    private val period = CashPoolPeriodEntity("period", market.key, market.currencyCode, "1", window.startsOn.toEpochDay(),
        7, zone.id, window.startsAtMillis, window.endsAtMillis, rules.toJson(), qualifiedEpisodes = 3,
        joinedAtMillis = window.startsAtMillis)
    private val dao = FakeCashPoolDao(period)
    private val ledger = FakeEconomyDao()
    private val wallet = RewardWallet(ledger, object : RewardTransaction {
        override suspend fun <T> run(block: suspend () -> T): T = block()
    })
    private var now = Instant.parse("2026-12-03T01:00:00Z").toEpochMilli()
    private val events = mutableListOf<Pair<String, Map<String, Any?>>>()
    private val pool = CashPoolRepository(dao, wallet, { rules }, { now }) { event, fields ->
        events += event to fields
    }

    @Test fun qualifyingDoesNotJoinOrStartAnyActivityTask() = runBlocking {
        dao.upsertPeriod(period.copy(qualifiedEpisodes = 2, joinedAtMillis = null))
        recordTime("qualifying", 1, 1, 30_000, now)
        now += 900_000
        recordTime("before-join", 1, 1, 900_000, now)
        for (task in listOf(checkIn, CashPoolTask.RING, CashPoolTask.BOX)) {
            pool.recordAction(market, task, now, "before-${task.taskId}")
        }

        val ready = pool.status(market)!!
        assertTrue(ready.qualified)
        assertEquals("not_qualified", ready.state)
        assertEquals(10, ready.participants)
        assertEquals(0, ready.multiplier.signum())
        assertEquals(0, ready.expectedPrize.signum())
        assertEquals(listOf("cash_prize_pool_qualified" to mapOf("activity_period_id" to period.id)), events)
        for (task in ready.tasks) {
            assertEquals(0L, task.progress)
            assertFalse(task.claimable)
            assertNull(pool.prepareTaskClaim(market, task.task))
        }
    }

    @Test fun qualifiedButUnjoinedPeriodEndsWithoutAPrize() = runBlocking {
        dao.upsertPeriod(period.copy(joinedAtMillis = null))
        now = window.endsAtMillis

        val next = pool.status(market)!!

        assertTrue(dao.period(period.id)!!.claimed)
        assertNull(dao.period(period.id)!!.finalPrize)
        assertFalse(next.periodId == period.id)
        assertNull(pool.claimPrize(market, period.id))
    }

    @Test fun joinIsPersistedAndKeepsExistingEpisodeHistory() = runBlocking {
        dao.upsertPeriod(period.copy(joinedAtMillis = null))
        pool.recordPlayback(market, "drama", 1, 2, EpisodePlaybackObservation(PlaybackSlice(0, 30_000, 30_000), 30_000, now, 30_000))
        now += 29_500
        pool.recordPlayback(market, "drama", 2, 2, EpisodePlaybackObservation(PlaybackSlice(0, 29_500, 29_500), 30_500, now))
        assertFalse(status(CashPoolTask.FULL_DRAMA).claimable)
        val joinedAt = now

        val joined = pool.join(market, period.id)!!
        assertTrue(joined.joined)
        assertEquals("in_progress", joined.state)
        assertEquals(11, joined.participants)
        assertEquals(BigDecimal.ONE, joined.multiplier.stripTrailingZeros())
        assertEquals(BigDecimal("454.54"), joined.expectedPrize)
        assertEquals(joinedAt, dao.period(period.id)!!.joinedAtMillis)
        assertEquals(joined, pool.status(market))
        assertEquals(listOf("reward_action_click" to mapOf(
            "action" to "cash_prize_pool_join", "activity_period_id" to period.id,
        )), events)

        now += 1_000
        assertNull(pool.join(market, period.id))
        assertEquals(joinedAt, dao.period(period.id)!!.joinedAtMillis)
        recordTime("drama", 1, 2, 30_000, joinedAt)
        assertFalse(status(CashPoolTask.WATCH_EPISODES).claimable)
        assertEquals(0L, status(watchTime).progress)
        pool.recordPlayback(market, "drama", 2, 2, EpisodePlaybackObservation(PlaybackSlice(29_500, 30_500, 1_000), 30_500, now, 30_500))
        assertTrue(status(CashPoolTask.WATCH_EPISODES).claimable)
        assertTrue(status(CashPoolTask.FULL_DRAMA).claimable)
    }

    @Test fun onlyPostJoinPartOfDelayedSamplesAndActionsCounts() = runBlocking {
        dao.upsertPeriod(period.copy(joinedAtMillis = null))
        assertNotNull(pool.join(market, period.id))
        val joinedAt = now
        now += 1_000
        recordTime("drama", 1, 1, 31_000, now)
        assertEquals(1_000L, status(watchTime).progress)
        assertFalse(status(CashPoolTask.WATCH_EPISODES).claimable)
        assertFalse(status(CashPoolTask.FULL_DRAMA).claimable)
        val actions = listOf(checkIn, CashPoolTask.RING, CashPoolTask.BOX)
        for (task in actions) {
            pool.recordAction(market, task, joinedAt - 1, "grant-${task.taskId}")
            assertFalse(status(task).claimable)
            pool.recordAction(market, task, now, "grant-${task.taskId}")
            assertTrue(status(task).claimable)
        }
    }

    @Test fun staleUnlockClickKeepsItsPeriodIdAndCannotJoinTheNextPeriod() = runBlocking {
        dao.upsertPeriod(period.copy(joinedAtMillis = null))
        now = window.endsAtMillis

        assertNull(pool.join(market, period.id))

        assertNull(dao.period(period.id)!!.joinedAtMillis)
        assertFalse(pool.status(market)!!.joined)
        assertEquals(listOf("reward_action_click" to mapOf(
            "action" to "cash_prize_pool_join", "activity_period_id" to period.id,
        )), events)
    }

    @Test fun episodesWaitForDurationAndCountOnlyOnceWhenItBecomesKnown() = runBlocking {
        val task = CashPoolTask.WATCH_EPISODES
        pool.recordPlayback(market, "drama", 2, 4, EpisodePlaybackObservation(PlaybackSlice(0, 30_000, 30_000), 0, now))
        assertFalse(status(task).claimable)
        pool.recordPlayback(market, "drama", 2, 4, EpisodePlaybackObservation(null, 60_000, ++now))
        assertTrue(status(task).claimable)
        val qualifyingCount = pool.status(market)?.qualifiedEpisodes
        pool.recordPlayback(market, "drama", 2, 4, EpisodePlaybackObservation(null, 60_000, ++now))
        assertEquals(4, qualifyingCount)
        assertEquals(4, pool.status(market)?.qualifiedEpisodes)
    }

    @Test fun shortEpisodeCountsForBothTasksWithNinetyFivePercentAndNaturalEnd() = runBlocking {
        pool.recordPlayback(market, "short", 1, 1, EpisodePlaybackObservation(PlaybackSlice(900, 18_000, 17_100), 18_000, now))
        assertFalse(status(CashPoolTask.WATCH_EPISODES).claimable)
        assertFalse(status(CashPoolTask.FULL_DRAMA).claimable)

        val end = EpisodePlaybackObservation(null, 18_000, now, naturalEndPositionMillis = 18_000)
        pool.recordPlayback(market, "short", 1, 1, end)
        assertTrue(status(CashPoolTask.WATCH_EPISODES).claimable)
        assertTrue(status(CashPoolTask.FULL_DRAMA).claimable)
        assertEquals(17_100L, status(watchTime).progress)
        assertEquals(4, pool.status(market)?.qualifiedEpisodes)

        pool.recordPlayback(market, "short", 1, 1, end)
        assertEquals(4, pool.status(market)?.qualifiedEpisodes)
        assertEquals(17_100L, status(watchTime).progress)
    }

    @Test fun effectiveWatchDoesNotCompleteDramaAndOnlyInPeriodCoverageIsEligible() = runBlocking {
        now = period.startsAtMillis + 15_000
        pool.recordPlayback(market, "drama", 1, 1, EpisodePlaybackObservation(PlaybackSlice(0, 30_000, 30_000), 45_000, now))
        now += 15_000
        pool.recordPlayback(market, "drama", 1, 1,
            EpisodePlaybackObservation(PlaybackSlice(30_000, 45_000, 15_000), 45_000, now, 45_000))
        assertTrue(status(CashPoolTask.WATCH_EPISODES).claimable)
        assertFalse(status(CashPoolTask.FULL_DRAMA).claimable)

        now += 45_000
        pool.recordPlayback(market, "drama", 1, 1,
            EpisodePlaybackObservation(PlaybackSlice(0, 45_000, 45_000), 45_000, now, 45_000))
        assertTrue(status(CashPoolTask.FULL_DRAMA).claimable)
        assertEquals(4, pool.status(market)?.qualifiedEpisodes)
    }

    @Test fun anUnknownTotalCannotCountAsACompletedDrama() = runBlocking {
        val end = EpisodePlaybackObservation(PlaybackSlice(0, 20_000, 20_000), 20_000, now, 20_000)
        pool.recordPlayback(market, "drama", 1, 0, end)

        assertTrue(status(CashPoolTask.WATCH_EPISODES).claimable)
        assertFalse(status(CashPoolTask.FULL_DRAMA).claimable)
    }

    @Test fun aLateEpisodeCountRechecksCompletedDramaOnlyOnce() = runBlocking {
        val end = EpisodePlaybackObservation(PlaybackSlice(0, 20_000, 20_000), 20_000, now, 20_000)
        pool.recordPlayback(market, "drama", 1, 0, end)
        assertFalse(status(CashPoolTask.FULL_DRAMA).claimable)
        val metadata = EpisodePlaybackObservation(null, 20_000, ++now)
        pool.recordPlayback(market, "drama", 1, 1, metadata)
        assertTrue(status(CashPoolTask.FULL_DRAMA).claimable)
        claim(CashPoolTask.FULL_DRAMA)
        pool.recordPlayback(market, "drama", 1, 1, metadata.copy(atMillis = ++now))
        pool.recordPlayback(market, "drama", 1, 1, end.copy(atMillis = ++now))
        assertFalse(status(CashPoolTask.FULL_DRAMA).claimable)
    }

    @Test fun confirmingDurationAfterJoiningDoesNotMoveEarlierPlaybackIntoTasks() = runBlocking {
        dao.upsertPeriod(period.copy(joinedAtMillis = null))
        pool.recordPlayback(market, "short", 1, 1,
            EpisodePlaybackObservation(PlaybackSlice(0, 20_000, 20_000), 0, now - 1, 20_000))
        pool.recordPlayback(market, "long", 1, 1,
            EpisodePlaybackObservation(PlaybackSlice(0, 30_000, 30_000), 0, now - 1))
        assertNotNull(pool.join(market, period.id))

        pool.recordPlayback(market, "long", 1, 1, EpisodePlaybackObservation(null, 60_000, ++now))
        assertFalse(status(CashPoolTask.WATCH_EPISODES).claimable)
        pool.recordPlayback(market, "short", 1, 1, EpisodePlaybackObservation(null, 20_000, ++now))
        assertEquals(5, pool.status(market)?.qualifiedEpisodes)
        assertFalse(status(CashPoolTask.WATCH_EPISODES).claimable)
        assertFalse(status(CashPoolTask.FULL_DRAMA).claimable)
        assertEquals(0L, status(watchTime).progress)
    }

    @Test fun lateDurationStillCreditsTheOriginalBusinessDayAfterJoining() = runBlocking {
        val midnight = Instant.parse("2026-12-03T05:00:00Z").toEpochMilli()
        pool.recordPlayback(market, "short", 1, 1,
            EpisodePlaybackObservation(PlaybackSlice(0, 20_000, 20_000), 0, midnight - 1, 20_000))
        now = midnight + 1
        pool.recordPlayback(market, "short", 1, 1, EpisodePlaybackObservation(null, 20_000, now))
        val yesterday = LocalDate.parse("2026-12-02").toEpochDay()
        for (task in listOf(CashPoolTask.WATCH_EPISODES, CashPoolTask.FULL_DRAMA)) {
            assertEquals(yesterday, dao.pendingRound(period.id, task.taskId, yesterday + 1)?.businessDay)
        }
    }

    @Test fun yesterdayConfirmedLateCannotStartAnotherRoundWhileTodayIsPending() = runBlocking {
        val episodes = CashPoolTask.WATCH_EPISODES
        val drama = CashPoolTask.FULL_DRAMA
        val tasks = rules.tasks + mapOf(
            episodes.taskId to CashPoolTaskConfig(10, 3, BigDecimal("0.10"), 2000),
            drama.taskId to CashPoolTaskConfig(1, 1, BigDecimal("0.30"), 5000),
        )
        dao.upsertPeriod(period.copy(configJson = rules.copy(tasks = tasks).toJson()))
        for (index in 1..9) {
            now += 30_000
            recordTime("other", index, 10, 30_000, now)
        }
        val end = EpisodePlaybackObservation(PlaybackSlice(0, 20_000, 20_000), 0, now + 20_000, 20_000)
        pool.recordPlayback(market, "yesterday", 1, 1, end)
        now = Instant.parse("2026-12-03T05:01:00Z").toEpochMilli()
        pool.recordPlayback(market, "today", 1, 1, end.copy(durationMillis = 20_000, atMillis = now))
        pool.recordPlayback(market, "yesterday", 1, 1, EpisodePlaybackObservation(null, 20_000, ++now))

        claim(drama)
        claim(episodes)
        assertNull(pool.prepareTaskClaim(market, drama))
        assertEquals(0L, status(episodes).progress)
        assertEquals(7000L, ledger.getCoins())
        assertMultiplier("1.40")
    }

    @Test fun replayConfirmingAnEarlierEndKeepsTheOriginalDayAndCountsReplayTime() = runBlocking {
        val yesterday = LocalDate.parse("2026-12-02").toEpochDay()
        pool.recordPlayback(market, "short", 1, 1,
            EpisodePlaybackObservation(PlaybackSlice(0, 20_000, 20_000), 0, now, 20_000))
        now = Instant.parse("2026-12-03T05:01:00Z").toEpochMilli()
        pool.recordPlayback(market, "short", 1, 1,
            EpisodePlaybackObservation(PlaybackSlice(0, 1_000, 1_000), 20_000, now))
        for (task in listOf(CashPoolTask.WATCH_EPISODES, CashPoolTask.FULL_DRAMA)) {
            assertEquals(yesterday, dao.pendingRound(period.id, task.taskId, yesterday + 1)?.businessDay)
        }
        assertEquals(21_000L, status(watchTime).progress)
    }

    @Test fun replayWhileWaitingForDurationCannotMoveAnEarlierEndPastJoining() = runBlocking {
        dao.upsertPeriod(period.copy(joinedAtMillis = null))
        pool.recordPlayback(market, "short", 1, 1,
            EpisodePlaybackObservation(PlaybackSlice(0, 20_000, 20_000), 0, now - 1, 20_000))
        assertNotNull(pool.join(market, period.id))
        now += 1_000
        pool.recordPlayback(market, "short", 1, 1,
            EpisodePlaybackObservation(PlaybackSlice(0, 1_000, 1_000), 0, now))
        pool.recordPlayback(market, "short", 1, 1, EpisodePlaybackObservation(null, 20_000, ++now))
        assertEquals(4, pool.status(market)?.qualifiedEpisodes)
        assertFalse(status(CashPoolTask.WATCH_EPISODES).claimable)
        assertFalse(status(CashPoolTask.FULL_DRAMA).claimable)
        assertEquals(1_000L, status(watchTime).progress)
    }

    @Test fun completedRoundWaitsForManualClaimBeforeCountingTheNext() = runBlocking {
        watch(900_000)
        watch(1_200_000)
        assertMultiplier("1.00")
        assertTrue(status(watchTime).claimable)
        val claim = pool.prepareTaskClaim(market, watchTime)!!
        assertNotNull(pool.claimTask(market, claim, false))
        assertNull(pool.claimTask(market, claim, false))
        assertEquals(2000L, ledger.getCoins())
        assertMultiplier("1.10")
        assertEquals(0L, status(watchTime).progress)
        assertFalse(status(watchTime).claimable)
    }

    @Test fun dailyCoinLimitStillAllowsManualMultiplierClaims() = runBlocking {
        watch(900_000)
        claim(watchTime)
        watch(900_000)
        assertTrue(status(watchTime).claimable)
        assertNull(status(watchTime).baseCoins)
        assertFalse(status(watchTime).hideCheckIn)
        claim(watchTime)
        watch(900_000)
        assertTrue(status(watchTime).claimable)
        claim(watchTime)
        assertEquals(2000L, ledger.getCoins())
        assertMultiplier("1.30")
    }

    @Test fun delayedPlaybackSamplesCountOnlyTimeAfterThePreviousClaim() = runBlocking {
        watch(900_000)
        claim(watchTime)
        val claimedAt = now
        recordTime("drama", 1, 20, 2000, claimedAt)
        assertEquals(0L, status(watchTime).progress)
        now += 1000
        recordTime("drama", 1, 20, 2000, now)
        assertEquals(1000L, status(watchTime).progress)
    }

    @Test fun multiplierOnlyRoundExpiresAtBusinessMidnightAndCanBeStartedAgain() = runBlocking {
        watch(900_000)
        claim(watchTime)
        watch(900_000)
        val yesterday = pool.prepareTaskClaim(market, watchTime)!!
        now = Instant.parse("2026-12-03T05:00:00Z").toEpochMilli()
        assertNull(pool.claimTask(market, yesterday, false))
        assertEquals(0L, status(watchTime).progress)
        assertFalse(status(watchTime).claimable)
        assertMultiplier("1.10")
        watch(900_000)
        claim(watchTime)
        assertEquals(4000L, ledger.getCoins())
    }

    @Test fun eligibleRoundCanBeClaimedNextDayAndUsesThatDaysCoinLimit() = runBlocking {
        watch(900_000)
        now = Instant.parse("2026-12-03T05:00:00Z").toEpochMilli()
        claim(watchTime)
        watch(900_000)
        claim(watchTime)
        val day = LocalDate.parse("2026-12-03").toEpochDay()
        assertEquals(1L, dao.dailyTask(period.id, watchTime.taskId, day)?.claimedGroups)
        assertEquals(2000L, ledger.getCoins())
        assertMultiplier("1.20")
    }

    @Test fun claimThatFinishesAfterMidnightConsumesOnlyTheNewDaysQuota() = runBlocking {
        watch(900_000)
        val claim = pool.prepareTaskClaim(market, watchTime)!!
        val yesterday = LocalDate.parse("2026-12-02").toEpochDay()
        now = Instant.parse("2026-12-03T05:00:00Z").toEpochMilli()
        assertNotNull(pool.claimTask(market, claim, withAd = true))
        assertNull(dao.dailyTask(period.id, watchTime.taskId, yesterday))
        assertEquals(1L, dao.dailyTask(period.id, watchTime.taskId, yesterday + 1)?.claimedGroups)
        assertNull(status(watchTime).baseCoins)
    }

    @Test fun incompleteWatchTimeCarriesThroughLocalMidnight() = runBlocking {
        now = Instant.parse("2026-12-03T04:45:00Z").toEpochMilli()
        watch(600_000)
        now = Instant.parse("2026-12-03T05:00:00Z").toEpochMilli()
        assertEquals(600_000L, status(watchTime).progress)
        watch(300_000)
        val day = LocalDate.parse("2026-12-03").toEpochDay()
        assertEquals(day, dao.pendingRound(period.id, watchTime.taskId, day)?.businessDay)
        claim(watchTime)
        assertEquals(day, wallet.entries.first().single().businessDay)
    }

    @Test fun checkInStillRecordsTodayWhenYesterdayIsUnclaimed() = runBlocking {
        pool.recordAction(market, checkIn, now, "day-one")
        assertMultiplier("1.00")
        now = Instant.parse("2026-12-03T05:00:00Z").toEpochMilli()
        pool.recordAction(market, checkIn, now, "day-two")
        claim(checkIn)
        assertFalse(status(checkIn).hideCheckIn)
        assertMultiplier("1.02")
        now = Instant.parse("2026-12-04T05:00:00Z").toEpochMilli()
        claim(checkIn)
        assertMultiplier("1.04")
        assertEquals(2000L, ledger.getCoins())
    }

    @Test fun checkInRowHidesAfterTodayIsClaimedAndReturnsOnTheNextBusinessDay() = runBlocking {
        pool.recordAction(market, checkIn, now, "day-one")
        assertFalse(status(checkIn).hideCheckIn)
        claim(checkIn)
        assertTrue(status(checkIn).hideCheckIn)
        assertFalse(status(watchTime).hideCheckIn)
        now = Instant.parse("2026-12-03T05:00:00Z").toEpochMilli()
        assertFalse(status(checkIn).hideCheckIn)
    }

    private suspend fun status(task: CashPoolTask) = pool.status(market)!!.tasks.single { it.task == task }

    private suspend fun assertMultiplier(expected: String) {
        val actual = pool.status(market)!!.multiplier
        assertEquals(BigDecimal(expected).stripTrailingZeros(), actual.stripTrailingZeros())
    }

    private suspend fun recordTime(dramaId: String, index: Int, count: Int, elapsed: Long, atMillis: Long) {
        pool.recordPlayback(market, dramaId, index, count,
            EpisodePlaybackObservation(PlaybackSlice(0, elapsed, elapsed), maxOf(60_000L, elapsed), atMillis))
    }

    private suspend fun watch(duration: Long) {
        now += duration
        recordTime("drama", 1, 20, duration, now)
    }

    private suspend fun claim(task: CashPoolTask) {
        assertNotNull(pool.claimTask(market, pool.prepareTaskClaim(market, task)!!, false))
    }
}

private class FakeCashPoolDao(initial: CashPoolPeriodEntity) : CashPoolDao {
    private val periods = mutableMapOf(initial.id to initial)
    private val episodes = mutableMapOf<Triple<String, String, Int>, CashPoolEpisodeEntity>()
    private val tasks = mutableMapOf<Pair<String, String>, CashPoolTaskEntity>()
    private val days = mutableMapOf<Triple<String, String, Long>, CashPoolDailyTaskEntity>()
    private val rounds = mutableMapOf<Long, CashPoolTaskRoundEntity>()
    private val actions = mutableSetOf<String>()

    override suspend fun latest(market: String) = periods.values.filter { it.market == market }.maxByOrNull { it.startsAtMillis }
    override suspend fun period(id: String) = periods[id]
    override suspend fun pendingPrize(market: String) =
        periods.values.firstOrNull { it.market == market && it.finalPrize != null && !it.claimed }
    override suspend fun upsertPeriod(period: CashPoolPeriodEntity) { periods[period.id] = period }
    override fun observePeriods(market: String) = flowOf(periods.values.filter { it.market == market })
    override suspend fun episode(periodId: String, dramaId: String, episodeIndex: Int) =
        episodes[Triple(periodId, dramaId, episodeIndex)]
    override suspend fun dramaCompletedAt(periodId: String, dramaId: String, totalEpisodes: Int) =
        episodes.values.filter { it.periodId == periodId && it.dramaId == dramaId && it.contentComplete && it.episodeIndex in 1..totalEpisodes }
            .takeIf { it.size == totalEpisodes }?.mapNotNull { it.naturalEndAtMillis }?.maxOrNull()
    override suspend fun upsertEpisode(episode: CashPoolEpisodeEntity) {
        episodes[Triple(episode.periodId, episode.dramaId, episode.episodeIndex)] = episode
    }
    override suspend fun tasks(periodId: String) = tasks.values.filter { it.periodId == periodId }
    override suspend fun task(periodId: String, taskId: String) = tasks[periodId to taskId]
    override suspend fun upsertTask(task: CashPoolTaskEntity) { tasks[task.periodId to task.taskId] = task }
    override suspend fun dailyTask(periodId: String, taskId: String, day: Long) = days[Triple(periodId, taskId, day)]
    override suspend fun upsertDailyTask(task: CashPoolDailyTaskEntity) {
        days[Triple(task.periodId, task.taskId, task.businessDay)] = task
    }
    override suspend fun pendingRound(periodId: String, taskId: String, day: Long) =
        rounds.values.firstOrNull {
            it.periodId == periodId && it.taskId == taskId && it.claimedAtMillis == null && it.businessDay <= day &&
                (it.coinEligible || it.businessDay == day)
        }
    override suspend fun latestRoundOnDay(periodId: String, taskId: String, day: Long) =
        rounds.values.lastOrNull { it.periodId == periodId && it.taskId == taskId && it.businessDay == day }
    override suspend fun lastRoundClaimTime(periodId: String, taskId: String) =
        rounds.values.lastOrNull { it.periodId == periodId && it.taskId == taskId && it.claimedAtMillis != null }?.claimedAtMillis
    override suspend fun insertRound(round: CashPoolTaskRoundEntity) {
        val id = rounds.size + 1L
        rounds[id] = round.copy(id = id)
    }
    override suspend fun markRoundClaimed(id: Long, atMillis: Long) {
        rounds[id] = rounds.getValue(id).copy(claimedAtMillis = atMillis)
    }
    override suspend fun insertAction(action: CashPoolActionEntity) = if (actions.add(action.grantId)) 1L else -1L
}

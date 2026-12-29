package com.kineticafeel.shortdrama.data.economy

import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.CoinBaseRewards
import com.kineticafeel.shortdrama.config.DailyTaskConfig
import com.kineticafeel.shortdrama.config.DailyTaskKind
import com.kineticafeel.shortdrama.ui.screens.tasks.TaskController
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskRewardTierTest {
    private suspend fun TaskProgressRepository.recordWatchTime(index: Int, elapsed: Long) = recordEpisodePlayback(
        "drama", index, EpisodePlaybackObservation(PlaybackSlice(0, elapsed, elapsed), 60_000, 50_000), "US",
    )

    @Test fun progressAndTransactionsUseTheSameTiersAndCaptureTermsBeforeTheAd() = runBlocking {
        val dao = FakeEconomyDao()
        val wallet = RewardWallet(dao, object : RewardTransaction {
            override suspend fun <T> run(block: suspend () -> T): T = block()
        })
        val id = TaskProgressRepository.TASK_TOTAL_DRAMA
        val copy = DailyTaskConfig(id, DailyTaskKind.PROGRESS, listOf(11, 21),
            mapOf("en" to "Watch %1\$d episodes"))
        val rewards = CoinBaseRewards(1, 1, 1, 1, 1, 1,
            listOf(6200L, 9100L), emptyList(), emptyList(), emptyList())
        val repo = TaskProgressRepository(dao, wallet, mapOf(id to copy))
        val controller = TaskController(listOf(copy), repo, rewards, "en")
        val observation = launch { controller.observe() }

        try {
            for (episode in 1..10) repo.recordWatchTime(episode, 30_001)
            yield()
            val task = controller.tasks.single()
            assertEquals("Watch 11 episodes", task.description)
            assertEquals(11, task.target)
            assertEquals(6200L, task.rewardCoins)
            assertFalse(task.claimable)
            assertNull(controller.prepareClaim(id))

            repo.recordWatchTime(11, 29_999)
            repo.recordWatchTime(10, 1)
            assertNull(controller.prepareClaim(id))
            repo.recordWatchTime(11, 1)
            yield()
            assertTrue(controller.tasks.single().claimable)
            val claim = requireNotNull(controller.prepareClaim(id))
            assertEquals(11, claim.target)
            val refreshed = TaskController(listOf(copy), repo,
                rewards.copy(totalDrama = listOf(7777L, 8888L)), "en")
            assertEquals(7777L, refreshed.prepareClaim(id)?.coins)
            assertEquals(6200L, refreshed.claim(claim, AppMarket.DEFAULT)?.entry?.amount)
            assertNull(refreshed.claim(claim, AppMarket.DEFAULT))
            yield()
            assertEquals(21, controller.tasks.single().target)
            assertEquals(9100L, controller.tasks.single().rewardCoins)

            for (episode in 12..21) repo.recordWatchTime(episode, 30_001)
            val finalClaim = requireNotNull(controller.prepareClaim(id))
            assertEquals(9100L, controller.claim(finalClaim, AppMarket.DEFAULT)?.entry?.amount)
            yield()
            val completed = controller.tasks.single()
            assertEquals("Watch 21 episodes", completed.description)
            assertEquals(21, completed.currentCount)
            assertEquals(1f, completed.progress)
            assertFalse(completed.claimable)
            assertNull(controller.prepareClaim(id))
        } finally {
            observation.cancel()
        }
    }

    @Test fun shortEpisodeQualifiesOnNaturalEndAndEnqueuesBothEventsOnlyOnce() = runBlocking {
        val dao = FakeEconomyDao()
        val wallet = RewardWallet(dao, object : RewardTransaction {
            override suspend fun <T> run(block: suspend () -> T): T = block()
        })
        val repo = TaskProgressRepository(dao, wallet, emptyMap())
        val id = TaskProgressRepository.TASK_TOTAL_DRAMA

        repo.recordEpisodePlayback("short", 1, EpisodePlaybackObservation(PlaybackSlice(900, 18_000, 17_100), 18_000, 50_000), "US")
        assertNull(dao.getTaskCounter(id))
        val end = EpisodePlaybackObservation(null, 18_000, 50_000, naturalEndPositionMillis = 18_000)
        assertTrue(repo.recordEpisodePlayback("short", 1, end, "US"))
        assertEquals(1, dao.getTaskCounter(id)?.count)
        assertFalse(repo.recordEpisodePlayback("short", 1, end, "US"))
        assertEquals(1, dao.getTaskCounter(id)?.count)
        assertEquals(listOf("video_effective_watch_qualified", "video_play_complete"), dao.playbackReports.map { it.eventName })
        assertEquals(listOf(false, true), dao.playbackReports.map { it.payoutPending })
        assertEquals(listOf(17_100L, 17_100L), dao.playbackReports.map { it.coverageDurationMillis })
    }

    @Test fun replayCanConfirmAPreviousEndWithoutBorrowingNewCoverage() = runBlocking {
        val dao = FakeEconomyDao()
        val wallet = RewardWallet(dao, object : RewardTransaction {
            override suspend fun <T> run(block: suspend () -> T): T = block()
        })
        val repo = TaskProgressRepository(dao, wallet, emptyMap())
        val end = EpisodePlaybackObservation(PlaybackSlice(0, 20_000, 20_000), 0, 20_000, 20_000)
        val replay = EpisodePlaybackObservation(PlaybackSlice(0, 1_000, 1_000), 20_000, 22_000)
        assertFalse(repo.recordEpisodePlayback("short", 1, end, "us"))
        assertTrue(repo.recordEpisodePlayback("short", 1, replay, "us"))
        assertFalse(repo.recordEpisodePlayback("short", 1, replay, "us"))
        assertEquals(listOf("video_effective_watch_qualified", "video_play_complete"), dao.playbackReports.map { it.eventName })
        assertTrue(dao.playbackReports.all { it.naturalEnd && it.watchDurationMillis == 20_000L })

        // 原先只看了 90%，补看后达到 95% 仍需再次自然播至片尾。
        val partial = end.copy(slice = PlaybackSlice(2_000, 20_000, 18_000))
        assertFalse(repo.recordEpisodePlayback("short", 2, partial, "us"))
        assertFalse(repo.recordEpisodePlayback("short", 2, replay, "us"))
        assertEquals(1, dao.getTaskCounter(TaskProgressRepository.TASK_TOTAL_DRAMA)?.count)
        assertEquals(2, dao.playbackReports.size)
    }

    @Test fun temporaryDurationShorterThanThePlayedTailCannotCreditASkippedEpisode() = runBlocking {
        val dao = FakeEconomyDao()
        val wallet = RewardWallet(dao, object : RewardTransaction {
            override suspend fun <T> run(block: suspend () -> T): T = block()
        })
        val repo = TaskProgressRepository(dao, wallet, emptyMap())
        val observations = listOf(
            EpisodePlaybackObservation(PlaybackSlice(0, 10_000, 10_000), 0, 10_000),
            EpisodePlaybackObservation(PlaybackSlice(55_000, 60_000, 5_000), 0, 15_000, 60_000),
            EpisodePlaybackObservation(null, 10_000, 16_000),
            EpisodePlaybackObservation(null, 60_000, 17_000),
        )
        for (observation in observations) repo.recordEpisodePlayback("drama", 1, observation, "us")
        assertNull(dao.getTaskCounter(TaskProgressRepository.TASK_TOTAL_DRAMA))
        assertTrue(dao.playbackReports.isEmpty())
        assertEquals(15_000L, dao.episodeWatch("drama", 1)?.elapsedMillis)
    }

    @Test fun unknownDurationWaitsAndLegacyWatchCreditIsNotAddedAgain() = runBlocking {
        val dao = FakeEconomyDao()
        val wallet = RewardWallet(dao, object : RewardTransaction {
            override suspend fun <T> run(block: suspend () -> T): T = block()
        })
        val repo = TaskProgressRepository(dao, wallet, emptyMap())
        val id = TaskProgressRepository.TASK_TOTAL_DRAMA

        repo.recordEpisodePlayback("drama", 1, EpisodePlaybackObservation(PlaybackSlice(0, 30_000, 30_000), 0, 50_000), "US")
        assertNull(dao.getTaskCounter(id))
        assertTrue(dao.playbackReports.isEmpty())
        repo.recordEpisodePlayback("drama", 1, EpisodePlaybackObservation(null, 60_000, 51_000), "US")
        repo.recordEpisodePlayback("drama", 2, EpisodePlaybackObservation(PlaybackSlice(0, 30_000, 30_000), 60_000, 52_000), "US", previouslyCredited = true)

        assertEquals(1, dao.getTaskCounter(id)?.count)
        assertEquals(listOf(1, 2), dao.playbackReports.map { it.episodeIndex })
        assertTrue(dao.playbackReports.none { it.payoutPending })
    }

    @Test fun permissionTasksDisappearAfterTheirRewardsAreClaimed() = runBlocking {
        val dao = FakeEconomyDao()
        val wallet = RewardWallet(dao, object : RewardTransaction {
            override suspend fun <T> run(block: suspend () -> T): T = block()
        })
        val configs = listOf(
            DailyTaskConfig(TaskProgressRepository.TASK_NOTIFICATION_PERMISSION, DailyTaskKind.NOTIFICATION_PERMISSION,
                listOf(1), mapOf("en" to "Enable notifications")),
            DailyTaskConfig(TaskProgressRepository.TASK_FLOATING_PERMISSION, DailyTaskKind.FLOATING_PERMISSION,
                listOf(1), mapOf("en" to "Enable floating reminders")),
        )
        val rewards = CoinBaseRewards(1, 1, 1, 1, 1, 1,
            emptyList(), emptyList(), emptyList(), emptyList())
        val repo = TaskProgressRepository(dao, wallet, configs.associateBy { it.id })
        val controller = TaskController(configs, repo, rewards, "en")
        val observation = launch { controller.observe() }

        try {
            for (config in configs) {
                repo.markPermissionGranted(config.id) { true }
                yield()
                assertTrue(requireNotNull(controller.permissionTask(config.kind, canEnable = false)).claimable)
                val claim = requireNotNull(controller.prepareClaim(config.id))
                assertEquals(1L, controller.claim(claim, AppMarket.DEFAULT)?.entry?.amount)
                yield()
                assertNull(controller.permissionTask(config.kind, canEnable = true))
            }
        } finally {
            observation.cancel()
        }
    }
}

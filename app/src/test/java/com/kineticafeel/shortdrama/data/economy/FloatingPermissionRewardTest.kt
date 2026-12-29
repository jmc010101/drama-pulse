package com.kineticafeel.shortdrama.data.economy

import com.kineticafeel.shortdrama.config.CoinBaseRewards
import com.kineticafeel.shortdrama.config.DailyTaskConfig
import com.kineticafeel.shortdrama.config.DailyTaskKind
import com.kineticafeel.shortdrama.data.economy.TaskProgressRepository.Companion.TASK_FLOATING_PERMISSION
import com.kineticafeel.shortdrama.data.economy.TaskProgressRepository.Companion.TASK_NOTIFICATION_PERMISSION
import com.kineticafeel.shortdrama.ui.screens.tasks.TaskAction
import com.kineticafeel.shortdrama.ui.screens.tasks.TaskController
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FloatingPermissionRewardTest {
    private val dao = FakeEconomyDao()
    private val mutex = Mutex()
    private val tx = object : RewardTransaction {
        private val inTransaction = object : kotlin.coroutines.AbstractCoroutineContextElement(Key) {}
        override suspend fun <T> run(block: suspend () -> T): T {
            if (kotlin.coroutines.coroutineContext[Key] != null) return block()
            return mutex.withLock { kotlinx.coroutines.withContext(inTransaction) { block() } }
        }
    }

    private val rewards = CoinBaseRewards(
        box = 1, watchRing = 1, welcome = 1, pushPermission = 850, floatingPermission = 1225, rewardedAd = 1,
        totalDrama = emptyList(), unlockDrama = emptyList(), boxReward = emptyList(), checkIn = emptyList(),
    )
    private val configs = listOf(
        DailyTaskConfig(TASK_NOTIFICATION_PERMISSION, DailyTaskKind.NOTIFICATION_PERMISSION, listOf(1), emptyMap()),
        DailyTaskConfig(TASK_FLOATING_PERMISSION, DailyTaskKind.FLOATING_PERMISSION, listOf(1), emptyMap()),
    ).associateBy { it.id }
    private val repo = TaskProgressRepository(dao, RewardWallet(dao, tx), configs)

    @Test fun confirmedPermissionsOnlyUpdateProgressAndRestoreTheClaimAction() = runBlocking {
        val controller = TaskController(configs.values.toList(), repo, rewards, "en")
        val observation = launch { controller.observe() }
        try {
            assertEquals(TaskAction.ENABLE_NOTIFICATIONS,
                controller.permissionTask(DailyTaskKind.NOTIFICATION_PERMISSION, canEnable = true)?.action)
            assertEquals(TaskAction.ENABLE_FLOATING_REMINDERS,
                controller.permissionTask(DailyTaskKind.FLOATING_PERMISSION, canEnable = true)?.action)
            for ((id, config) in configs) {
                assertNull(controller.permissionTask(config.kind, canEnable = false))
                repo.markPermissionGranted(id) { true }
                yield()
                val task = requireNotNull(controller.permissionTask(config.kind, canEnable = false))
                assertEquals(TaskAction.CLAIM, task.action)
                assertEquals(1f, task.progress)
                assertEquals(TaskCounterEntity(id, count = 1, claimedTier = 0), dao.getTaskCounter(id))
                assertNull(dao.entry("task:$id:0"))
            }
            assertNull(dao.getCoins())
        } finally {
            observation.cancel()
        }

        val refreshed = rewards.copy(pushPermission = 950, floatingPermission = 1425)
        val restored = TaskController(configs.values.toList(), repo, refreshed, "en")
        val restoredObservation = launch { restored.observe() }
        try {
            yield()
            for ((kind, coins) in listOf(DailyTaskKind.NOTIFICATION_PERMISSION to 950L, DailyTaskKind.FLOATING_PERMISSION to 1425L)) {
                val task = requireNotNull(restored.permissionTask(kind, canEnable = false))
                assertEquals(TaskAction.CLAIM, task.action)
                assertEquals(coins, task.rewardCoins)
                assertEquals(coins, restored.prepareClaim(task.id)?.coins)
            }
        } finally {
            restoredObservation.cancel()
        }
    }

    @Test fun deniedPermissionsDoNotAdvanceOrGrantEitherTask() = runBlocking {
        for (id in configs.keys) {
            repo.markPermissionGranted(id) { false }
            assertNull(dao.getTaskCounter(id))
            assertNull(repo.prepareTaskReward(id, rewards))
        }
        assertNull(dao.getCoins())
    }

    @Test fun aReachedPermissionTaskCanBeClaimedManually() = runBlocking {
        for ((id, expected) in listOf(TASK_NOTIFICATION_PERMISSION to 850L, TASK_FLOATING_PERMISSION to 1225L)) {
            dao.upsertTaskCounter(TaskCounterEntity(id, count = 1))
            val claim = requireNotNull(repo.prepareTaskReward(id, rewards))
            assertEquals(expected, claim.coins)
            val results = List(2) {
                async { repo.claimTask(claim, now = 100, market = "us") }
            }.awaitAll()
            val entry = results.filterNotNull().single().entry
            assertEquals("task:$id:0", entry.id)
            assertEquals(expected, entry.amount)
            assertEquals("COIN", entry.currency)
            assertEquals(if (id == TASK_NOTIFICATION_PERMISSION) "push_permission" else id, entry.taskId)
            assertEquals(entry, dao.entry(entry.id))
            assertEquals(TaskCounterEntity(id, count = 1, claimedTier = 1), dao.getTaskCounter(id))

            repo.markPermissionGranted(id) { true }
            assertNull(repo.prepareTaskReward(id, rewards))
        }
        assertEquals(2075L, dao.getCoins())
        assertNull(dao.getBalanceMicros())
    }

    @Test fun previouslyAwardedPermissionsStayHidden() = runBlocking {
        configs.keys.forEach { dao.upsertTaskCounter(TaskCounterEntity(it, count = 1, claimedTier = 1)) }
        val controller = TaskController(configs.values.toList(), repo, rewards, "en")
        val observation = launch { controller.observe() }
        try {
            yield()
            for ((id, config) in configs) {
                assertNull(controller.permissionTask(config.kind, canEnable = true))
                assertNull(controller.prepareClaim(id))
            }
        } finally {
            observation.cancel()
        }
    }

    private object Key : kotlin.coroutines.CoroutineContext.Key<kotlin.coroutines.CoroutineContext.Element>
}

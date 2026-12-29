package com.kineticafeel.shortdrama.floating

import org.junit.Assert.*
import org.junit.Test

class FloatingPermissionControllerTest {
    private class Store : FloatingPermissionStore {
        override var trackingSource: String? = null
        override var promptHandled = false
        override var promptFinished = false
        override var settingsPending = false
        override var settingsLeft = false
        override var taskPending = false
        override var taskCompleted = false
    }
    private val store = Store()
    private var allowed = false
    private var settingsAvailable = true
    private var settingsLaunches = 0
    private val events = mutableListOf<Pair<String, Map<String, Any>>>()
    private val analytics = FloatingAnalytics { name, values -> events += name to values }
    private fun controller() = FloatingPermissionController(store, { allowed }, {
        settingsLaunches++
        settingsAvailable
    }, analytics = analytics)

    @Test fun disabledFeatureSkipsPromptAndTaskWithoutConsumingFirstExposure() {
        val controller = controller()
        controller.applyFeatureEnabled(false)
        controller.onLaunchGatesChanged(ready = true)
        assertTrue(controller.launchResolved)
        assertFalse(controller.promptVisible)
        assertFalse(controller.showTask)
        assertFalse(store.promptHandled)
        controller.openSettings()
        controller.openSettings(fromTask = true)
        assertEquals(0, settingsLaunches)
        assertFalse(store.taskPending)

        // A later cold start can enable the feature and still show its first prompt.
        val next = controller()
        next.applyFeatureEnabled(true)
        next.onLaunchGatesChanged(ready = true)
        assertTrue(next.promptVisible)
        assertFalse(next.launchResolved)
        assertTrue(next.showTask)
    }

    @Test fun disabledFeatureDoesNotAwardPendingTaskOrBlockStartupAfterSettingsRecovery() {
        val first = controller()
        first.onLaunchGatesChanged(ready = true)
        first.dismissPrompt()
        first.openSettings(fromTask = true)
        first.onPause()
        allowed = true

        val restored = controller()
        restored.applyFeatureEnabled(false)
        restored.onResume()
        restored.onLaunchGatesChanged(ready = true)
        assertTrue(restored.launchResolved)
        assertFalse(restored.awaitingSettingsReturn)
        assertFalse(restored.promptVisible)
        assertFalse(restored.showTask)
        assertFalse(restored.canCompleteTask)
        assertTrue(store.taskPending)
        assertFalse(store.taskCompleted)

        // Preserve the pending entitlement if the feature is enabled in a later session.
        val enabledAgain = controller()
        enabledAgain.applyFeatureEnabled(true)
        assertTrue(enabledAgain.canCompleteTask)
    }

    @Test fun promptBlocksRewardsUntilDismissedAndNeverRepeatsOnNextColdStart() {
        val first = controller()
        assertFalse(first.launchResolved)
        assertFalse(first.promptVisible)
        first.onLaunchGatesChanged(ready = true)
        assertTrue(first.promptVisible)
        assertFalse(first.launchResolved)
        first.onLaunchGatesChanged(ready = true)
        assertTrue(first.promptVisible)
        first.dismissPrompt()
        assertTrue(first.launchResolved)
        val next = controller()
        next.onLaunchGatesChanged(ready = true)
        assertFalse(next.promptVisible)
        assertTrue(next.launchResolved)
    }

    @Test fun resumeTimeRevalidationDoesNotHideOrReopenPrompt() {
        val controller = controller()
        controller.onLaunchGatesChanged(ready = false)
        assertFalse(controller.promptVisible)
        assertFalse(store.promptHandled)

        // Notification result arrives before the subsequent ON_RESUME time probe settles.
        controller.onLaunchGatesChanged(ready = true)
        repeat(3) {
            controller.onResume()
            controller.onLaunchGatesChanged(ready = false)
            assertTrue(controller.promptVisible)
            assertFalse(controller.launchResolved)
            controller.onLaunchGatesChanged(ready = true)
            assertTrue(controller.promptVisible)
            assertFalse(controller.launchResolved)
        }

        controller.dismissPrompt()
        controller.onLaunchGatesChanged(ready = false)
        controller.onLaunchGatesChanged(ready = true)
        assertFalse(controller.promptVisible)
        assertTrue(controller.launchResolved)
    }

    @Test fun alreadyGrantedSkipsLaunchPromptWithoutAwardingTask() {
        allowed = true
        val controller = controller()
        controller.onLaunchGatesChanged(ready = true)
        assertFalse(controller.promptVisible)
        assertTrue(controller.launchResolved)
        assertFalse(controller.showTask)
        assertFalse(controller.canCompleteTask)
    }

    @Test fun settingsTripBlocksRewardsAndDoesNotTreatInitialResumeAsReturn() {
        val controller = controller()
        controller.onLaunchGatesChanged(ready = true)
        controller.openSettings()
        controller.openSettings()
        assertEquals(1, settingsLaunches)
        controller.onResume()
        assertTrue(controller.awaitingSettingsReturn)
        assertFalse(controller.launchResolved)
        controller.onPause()
        controller.onResume()
        assertFalse(controller.awaitingSettingsReturn)
        assertTrue(controller.launchResolved)
        assertTrue(controller.showTask)
        assertFalse(controller.canCompleteTask)
    }

    @Test fun taskOpensSettingsDirectlyAndAwardsOnlyAfterActualGrant() {
        val controller = controller()
        controller.openSettings(fromTask = true)
        assertFalse(controller.promptVisible)
        assertFalse(controller.canCompleteTask)
        controller.onPause()
        controller.onResume()
        assertTrue(controller.showTask)
        assertFalse(controller.canCompleteTask)
        controller.openSettings(fromTask = true)
        controller.onPause()
        allowed = true
        controller.onResume()
        assertTrue(controller.canCompleteTask)
        controller.markTaskCompleted()
        assertFalse(controller.canCompleteTask)
        assertFalse(controller.showTask)
        allowed = false
        val next = controller()
        assertFalse(next.showTask)
        assertFalse(next.canCompleteTask)
    }

    @Test fun processDeathInSettingsRestoresPendingTaskWithoutRepeatingPrompt() {
        val first = controller()
        first.onLaunchGatesChanged(ready = true)
        first.dismissPrompt()
        first.openSettings(fromTask = true)
        first.onPause()
        allowed = true
        val restored = controller()
        assertFalse(restored.launchResolved)
        restored.onResume()
        restored.onLaunchGatesChanged(ready = true)
        assertTrue(restored.launchResolved)
        assertFalse(restored.promptVisible)
        assertTrue(restored.canCompleteTask)
    }

    @Test fun missingSettingsActivityDoesNotLeaveLaunchBlocked() {
        settingsAvailable = false
        val controller = controller()
        controller.onLaunchGatesChanged(ready = true)
        controller.openSettings()
        assertFalse(controller.awaitingSettingsReturn)
        assertTrue(controller.launchResolved)
        assertFalse(controller.canCompleteTask)
    }
    @Test fun promptExposureAndDirectDismissEachReportOnce() {
        val controller = controller()
        controller.onLaunchGatesChanged(true)
        assertTrue(events.isEmpty())
        repeat(3) { controller.onPromptShown() }
        repeat(3) { controller.dismissPrompt(); controller.onResume() }
        assertEquals(listOf(
            "floating_permission_guide_show" to mapOf("source" to "first_launch"),
            "floating_permission_guide_result" to mapOf("source" to "first_launch", "result" to "deny", "permission" to false),
        ), events)
    }

    @Test fun dismissedPromptReportsDenySeparatelyFromRealPermission() {
        val controller = controller()
        controller.onLaunchGatesChanged(true)
        controller.onPromptShown()
        allowed = true
        controller.dismissPrompt()
        assertEquals("deny", events.last().second["result"])
        assertEquals(true, events.last().second["permission"])
    }

    @Test fun launchSettingsReturnDoesNotDuplicateExposureAndReportsActualGrant() {
        val controller = controller()
        controller.onLaunchGatesChanged(true)
        controller.onPromptShown()
        controller.openSettings()
        controller.onResume()
        assertEquals(1, events.size)
        controller.onPause()
        allowed = true
        repeat(3) { controller.onResume() }
        assertEquals(2, events.size)
        assertEquals(mapOf("source" to "first_launch", "result" to "allow", "permission" to true), events.last().second)
    }

    @Test fun taskSourceSurvivesControllerRecreationInSettings() {
        val first = controller()
        first.openSettings(fromTask = true)
        first.onPause()
        val restored = controller()
        repeat(3) { restored.onResume() }
        assertEquals(listOf(
            "floating_permission_guide_show" to mapOf("source" to "task_tab"),
            "floating_permission_guide_result" to mapOf("source" to "task_tab", "result" to "deny", "permission" to false),
        ), events)
        assertNull(store.trackingSource)
    }

    @Test fun repeatedTaskAttemptsEachHaveTheirOwnShowAndResult() {
        val controller = controller()
        repeat(2) {
            controller.openSettings(fromTask = true)
            controller.openSettings(fromTask = true)
            controller.onPause()
            controller.onResume()
        }
        assertEquals(4, events.size)
        assertTrue(events.all { it.second["source"] == "task_tab" })
    }

    @Test fun unavailableTaskSettingsDoesNotReportAnExposureThatNeverHappened() {
        settingsAvailable = false
        controller().openSettings(fromTask = true)
        assertTrue(events.isEmpty())
        assertFalse(store.taskPending)
    }

    @Test fun returningWithoutPermissionDoesNotCreditASeparateLaterGrant() {
        val controller = controller()
        controller.openSettings(fromTask = true)
        controller.onPause()
        controller.onResume()
        assertFalse(store.taskPending)
        allowed = true
        controller.onResume()
        assertFalse(controller.canCompleteTask)
    }

    @Test fun interruptedPromptRestoresOnlyAfterGatesAndKeepsOneShowResultPair() {
        val first = controller()
        first.onLaunchGatesChanged(true)
        first.onPromptShown()
        first.onPause()
        val restored = controller()
        restored.applyFeatureEnabled(true)
        restored.onResume()
        restored.onLaunchGatesChanged(false)
        assertFalse(restored.promptVisible)
        assertFalse(restored.launchResolved)
        assertEquals(1, events.size)

        restored.onLaunchGatesChanged(true)
        assertTrue(restored.promptVisible)
        repeat(3) { restored.onPromptShown() }
        assertEquals(1, events.size)
        restored.dismissPrompt()
        assertTrue(store.promptFinished)
        assertEquals(mapOf("source" to "first_launch", "result" to "deny", "permission" to false), events.last().second)
        assertEquals(2, events.size)
        val next = controller()
        next.onLaunchGatesChanged(true)
        assertFalse(next.promptVisible)
        assertTrue(next.launchResolved)
    }

    @Test fun taskCannotOverwriteUnfinishedFirstLaunchEvenBeforeRestoredDialogMounts() {
        val first = controller()
        first.onLaunchGatesChanged(true)
        first.onPromptShown()
        first.openSettings(fromTask = true)
        val restored = controller()
        restored.openSettings(fromTask = true)
        assertEquals(0, settingsLaunches)
        assertFalse(store.taskPending)
        assertEquals("first_launch", store.trackingSource)
        restored.onLaunchGatesChanged(true)
        restored.dismissPrompt()
        restored.openSettings(fromTask = true)
        restored.onPause()
        restored.onResume()
        assertEquals(listOf("first_launch", "first_launch", "task_tab", "task_tab"), events.map { it.second["source"] })
        assertNull(store.trackingSource)
    }

    @Test fun recreationBeforeDialogExposureStillShowsAndReportsOnce() {
        controller().onLaunchGatesChanged(true)
        assertTrue(store.promptHandled)
        assertFalse(store.promptFinished)
        val restored = controller()
        restored.onLaunchGatesChanged(true)
        restored.onPromptShown()
        restored.dismissPrompt()
        assertEquals(2, events.size)
    }

    @Test fun firstLaunchSettingsRecoveryCompletesWithActualPermissionWithoutReward() {
        listOf(false, true).forEach { permission ->
            store.promptHandled = false
            store.promptFinished = false
            events.clear()
            allowed = false
            val first = controller()
            first.onLaunchGatesChanged(true)
            first.onPromptShown()
            first.openSettings()
            // Even if destruction happened before the old observer recorded ON_PAUSE.
            allowed = permission
            val restored = controller()
            repeat(3) { restored.onResume(); restored.onLaunchGatesChanged(true) }
            assertTrue(restored.launchResolved)
            assertTrue(store.promptFinished)
            assertFalse(restored.promptVisible)
            assertFalse(restored.canCompleteTask)
            assertEquals(2, events.size)
            assertEquals(if (permission) "allow" else "deny", events.last().second["result"])
            assertEquals(permission, events.last().second["permission"])
        }
    }

    @Test fun disabledSessionPreservesUnfinishedExposureUntilEnabledAgain() {
        val first = controller()
        first.onLaunchGatesChanged(true)
        first.onPromptShown()
        val disabled = controller()
        disabled.applyFeatureEnabled(false)
        disabled.onLaunchGatesChanged(true)
        assertTrue(disabled.launchResolved)
        assertFalse(disabled.promptVisible)
        assertEquals(1, events.size)
        val enabled = controller()
        enabled.applyFeatureEnabled(true)
        enabled.onLaunchGatesChanged(true)
        enabled.onPromptShown()
        assertTrue(enabled.promptVisible)
        assertEquals(1, events.size)
        enabled.dismissPrompt()
        assertEquals(2, events.size)
    }

    @Test fun permissionGrantedWhileAwayResolvesExistingExposureWithoutAnotherDialog() {
        val first = controller()
        first.onLaunchGatesChanged(true)
        first.onPromptShown()
        allowed = true
        val restored = controller()
        restored.onLaunchGatesChanged(true)
        assertFalse(restored.promptVisible)
        assertTrue(restored.launchResolved)
        assertEquals(2, events.size)
        assertEquals("allow", events.last().second["result"])
    }

    @Test fun legacyExposuresAreRecoveredButCompletedOldInstallsAreNotPromptedAgain() {
        assertFalse(restoredFloatingPromptFinished(null, true, "first_launch"))
        assertTrue(restoredFloatingPromptFinished(null, true, null))
        assertTrue(restoredFloatingPromptFinished(null, true, "task_tab"))
        assertFalse(restoredFloatingPromptFinished(null, false, null))
        assertFalse(restoredFloatingPromptFinished(false, true, null))
        assertTrue(restoredFloatingPromptFinished(true, true, null))
        store.promptHandled = true
        store.trackingSource = "first_launch"
        store.promptFinished = restoredFloatingPromptFinished(null, store.promptHandled, store.trackingSource)
        val restored = controller()
        restored.onLaunchGatesChanged(true)
        restored.onPromptShown()
        assertTrue(restored.promptVisible)
        assertTrue(events.isEmpty()) // The legacy installation already emitted show.
        restored.dismissPrompt()
        assertEquals(1, events.size)
    }

}

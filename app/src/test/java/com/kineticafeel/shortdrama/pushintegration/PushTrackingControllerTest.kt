package com.kineticafeel.shortdrama.pushintegration

import com.kineticafeel.push.NotificationTracking
import com.kineticafeel.push.NotificationTrackingValues
import com.kineticafeel.push.PushReportEvents
import com.kineticafeel.push.PushTriggerSource
import com.kineticafeel.push.PushTypeIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PushTrackingControllerTest {
    @Test fun `token report events preserve only documented fields`() {
        assertEquals(mapOf("token" to "test-token"), normalizePushTrackingValues(
            PushReportEvents.FCM_TOKEN_REPORT_SUCCESS,
            mapOf("token" to "test-token", "secret" to "never-report"),
        ))
        assertTrue(normalizePushTrackingValues(
            PushReportEvents.FCM_TOKEN_REPORT_FAILURE, mapOf("token" to "never-report"),
        ).isEmpty())
    }

    @Test fun `service timer and worker have distinct analytics sources`() {
        for ((source, expected) in listOf(PushTriggerSource.SERVICE_TIMER to "foreground_service_timer",
            PushTriggerSource.PERIODIC_WORK to "work_manager_timer")) {
            val values = normalizePushTrackingValues(PushReportEvents.SEND, mapOf("trigger" to source))
            assertEquals(expected, values["trigger"])
        }
    }

    @Test
    fun `marketing copy ID survives send click and intercept normalization`() {
        for (event in listOf(PushReportEvents.SEND, PushReportEvents.CLICK, PushReportEvents.INTERCEPT)) {
            val values = normalizePushTrackingValues(event, mapOf(
                "push_type" to PushTypeIds.CASH_OUT_MARKETING,
                "copy_variant" to "withdrawal_processing",
            ))
            assertEquals("cash_out_marketing", values["push_type"])
            assertEquals("withdrawal_processing", values["copy_variant"])
        }
    }

    @Test
    fun `send event maps module values to analytics contract`() {
        val values = normalizePushTrackingValues(
            PushReportEvents.SEND,
            linkedMapOf(
                "push_id" to "push-1",
                "push_type" to PushTypeIds.CHECK_IN,
                "trigger" to PushTriggerSource.PERIODIC_WORK,
                "copy_variant" to "br_high_balance",
                "recall_stage" to "inactive_24h",
                "target_page" to "tasks",
                "flow" to "main",
            ),
        )

        assertEquals(
            linkedMapOf(
                "push_id" to "push-1",
                "push_type" to "checkin_remind",
                "trigger" to "work_manager_timer",
                "copy_variant" to "brazil_special",
                "recall_stage" to "24h",
                "target_page" to "tasks",
            ),
            values,
        )
    }

    @Test
    fun `intercept event keeps only registered dimensions`() {
        val values = normalizePushTrackingValues(
            PushReportEvents.INTERCEPT,
            mapOf(
                "trigger" to PushTriggerSource.FCM,
                "intercept_reason" to "cooldown",
                "flow" to "retention",
                "target_page" to "home",
            ),
        )

        assertEquals(
            linkedMapOf(
                "trigger" to "fcm_receive",
                "intercept_reason" to "frequency_5m",
            ),
            values,
        )
    }

    @Test
    fun `click event maps retention metadata and drops trigger`() {
        val values = normalizePushTrackingValues(
            PushReportEvents.CLICK,
            mapOf(
                "push_id" to "push-2",
                "push_type" to PushTypeIds.RETENTION,
                "trigger" to PushTriggerSource.FCM.name,
                "copy_variant" to "inactive_48h",
                "recall_stage" to "48h",
                "target_page" to "home",
                "app_state" to "killed",
            ),
        )

        assertEquals("churn_recall", values["push_type"])
        assertEquals("default", values["copy_variant"])
        assertEquals("48h", values["recall_stage"])
        assertEquals("killed", values["app_state"])
        assertTrue("trigger" !in values)
    }

    @Test
    fun `unknown module event is not forwarded`() {
        assertTrue(normalizePushTrackingValues("unknown", mapOf("value" to 1)).isEmpty())
    }
    @Test fun `new notification schema retains numeric types and boolean background state`() {
        val fields = NotificationTrackingValues.resident("Title", "Text").properties() + ("from_background" to true)
        assertEquals(fields, normalizePushTrackingValues(NotificationTracking.CLICK, fields))
        assertEquals(fields - "from_background", normalizePushTrackingValues(NotificationTracking.SHOW, fields))
        assertEquals(fields - "from_background", normalizePushTrackingValues(NotificationTracking.ENTER, fields))
        assertEquals(mapOf("topic" to "ALL"), normalizePushTrackingValues(NotificationTracking.PULL,
            mapOf("topic" to "ALL", "time" to "obsolete")))
    }

    @Test fun `new metadata never leaks into existing push event payloads`() {
        val old = mapOf<String, Any>("push_type" to PushTypeIds.CHECK_IN, "push_id" to "one")
        val metadata = NotificationTrackingValues.resident("Title", "Text").properties()
        for (event in listOf(PushReportEvents.SEND, PushReportEvents.CLICK, PushReportEvents.INTERCEPT)) {
            assertEquals(normalizePushTrackingValues(event, old), normalizePushTrackingValues(event, old + metadata))
        }
    }

    @Test fun `permission enum spelling and source mappings follow notification contract`() {
        assertEquals("allow", notificationPermissionResult(true, false))
        assertEquals("denied", notificationPermissionResult(false, false))
        assertEquals("denied_forever", notificationPermissionResult(false, true))
        assertEquals(mapOf("Notific_Allow_Position" to "Appstart"), permissionPositionValues("launch"))
        assertEquals(mapOf("Notific_Allow_Position" to "TaskTab"), permissionPositionValues("task_tab"))
        val result = mapOf<String, Any>("Notific_Allow_Position" to "Appstart", "Result" to "allow1")
        assertEquals(result, normalizePushTrackingValues(NotificationTracking.ALLOW_RESULT, result))
        val failure = mapOf<String, Any>("reason" to "permission_denied", "Notific_Type" to 1)
        assertEquals(failure, normalizePushTrackingValues(NotificationTracking.SHOW_FAIL, failure))
    }

    @Test fun `repeated dismissals do not become permanent denials`() {
        val requests = NotificationPermissionRequestTracking()
        repeat(3) {
            requests.started("launch", shouldShowRationale = false)
            assertEquals("denied", requests.result("launch", false, shouldShowRationale = false))
        }
    }

    @Test fun `ordinary denial and later permanent denial use the request transition`() {
        val requests = NotificationPermissionRequestTracking()
        requests.started("launch", shouldShowRationale = false)
        assertEquals("denied", requests.result("launch", false, shouldShowRationale = true))

        requests.started("task_tab", shouldShowRationale = true)
        // Dismissing after a previous denial leaves rationale unchanged too.
        assertEquals("denied", requests.result("task_tab", false, shouldShowRationale = true))

        requests.started("task_tab", shouldShowRationale = true)
        assertEquals("denied_forever", requests.result("task_tab", false, shouldShowRationale = false))
        // A later callback cannot reuse evidence from a completed request.
        assertEquals("denied", requests.result("task_tab", false, shouldShowRationale = false))
    }

    @Test fun `allowing permission takes precedence over rationale becoming false`() {
        val requests = NotificationPermissionRequestTracking()
        requests.started("task_tab", shouldShowRationale = true)
        assertEquals("allow", requests.result("task_tab", true, shouldShowRationale = false))
    }

    @Test fun `missing or failed rationale reads cannot establish permanent denial`() {
        val requests = NotificationPermissionRequestTracking()
        assertEquals("denied", requests.result("launch", false, shouldShowRationale = false))
        requests.started("launch", shouldShowRationale = null)
        assertEquals("denied", requests.result("launch", false, shouldShowRationale = false))
        requests.started("launch", shouldShowRationale = true)
        assertEquals("denied", requests.result("launch", false, shouldShowRationale = null))
    }

    @Test fun `request sources are independent and settings return clears its snapshot`() {
        val requests = NotificationPermissionRequestTracking()
        requests.started("launch", shouldShowRationale = true)
        requests.started("task_tab", shouldShowRationale = false)
        assertEquals("denied", requests.result("task_tab", false, shouldShowRationale = false))
        assertEquals("denied_forever", requests.result("launch", false, shouldShowRationale = false))

        requests.started("task_tab", shouldShowRationale = true)
        assertEquals("denied", requests.result("task_tab", false, shouldShowRationale = null))
        assertEquals("denied", requests.result("task_tab", false, shouldShowRationale = false))
    }

}

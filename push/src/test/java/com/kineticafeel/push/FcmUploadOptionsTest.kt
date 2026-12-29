package com.kineticafeel.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class FcmUploadOptionsTest {
    private val options = FcmUploadOptions(
        baseUrl = "https://example.com",
        path = "/daily/rewards",
        secret = "test-secret",
        tokenParam = "dly",
        userIdParam = "cre",
        packageParam = "tnt",
        signatureParam = "sgi",
    )

    @Test fun signsSortedConfiguredParameterNames() {
        assertEquals(
            "347c451fc03cd32416712e54bc165682",
            options.uploadSignature("test-token", "test-user", "com.example.test"),
        )
    }

    @Test fun onlyConcurrentDuplicatesAreBlockedAndCompletedTokenCanUploadAgain() {
        val gate = FcmUploadGate()
        assertTrue(gate.begin("same-user-token"))
        assertFalse(gate.begin("same-user-token"))
        assertTrue(gate.begin("same-user-refreshed-token"))
        gate.finish("same-user-token")
        assertTrue(gate.begin("same-user-token"))
        assertTrue(FcmUploadGate().begin("same-user-token"))
    }

    @Test fun successRequiresHttpSuccessAndExplicitZeroBusinessCode() {
        assertTrue(isFcmUploadSuccessful(true, "{\"code\":0}"))
        assertTrue(isFcmUploadSuccessful(true, "{\"code\":\"0\"}"))
        for (body in listOf("", "not json", "{}", "{\"code\":420}", "{\"code\":0.5}")) {
            assertFalse(isFcmUploadSuccessful(true, body))
        }
        assertFalse(isFcmUploadSuccessful(false, "{\"code\":0}"))
    }

    @Test fun resultEventsFollowContractAndDoNotExposeTokenOnFailure() {
        val events = mutableListOf<Pair<String, Map<String, Any>>>()
        val reporter = PushReporter { name, values -> events += name to values }
        reportFcmTokenResult(reporter, true, "test-token")
        reportFcmTokenResult(reporter, false, "must-not-be-sent")
        assertEquals(listOf(
            PushReportEvents.FCM_TOKEN_REPORT_SUCCESS to mapOf("token" to "test-token"),
            PushReportEvents.FCM_TOKEN_REPORT_FAILURE to emptyMap<String, Any>(),
        ), events)
    }

    @Test fun trackingFailureDoesNotThrowOrEmitAnotherResult() {
        var calls = 0
        reportFcmTokenResult(PushReporter { _, _ -> calls++; error("tracking unavailable") }, true, "test-token")
        assertEquals(1, calls)
    }
}

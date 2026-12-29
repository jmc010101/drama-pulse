package com.kineticafeel.shortdrama.config

import org.junit.Assert.assertEquals
import org.junit.Test

class ResidentNotificationConfigTest {
    @Test fun defaultAndMalformedValuesUseA() {
        listOf("", " ", "A", "a", "B", "b", "0", "1", "null", "{mode:B}", "C").forEach {
            assertEquals(it, ResidentNotificationMode.A, ResidentNotificationConfig.parse(it))
        }
    }
    @Test fun semanticValuesAreCaseInsensitiveAndTrimmed() {
        listOf("playback", "PLAYBACK", " playback ").forEach {
            assertEquals(ResidentNotificationMode.A, ResidentNotificationConfig.parse(it))
        }
        listOf("withdraw_progress", "WITHDRAW_PROGRESS", " withdraw_progress ").forEach {
            assertEquals(ResidentNotificationMode.B, ResidentNotificationConfig.parse(it))
        }
    }
}

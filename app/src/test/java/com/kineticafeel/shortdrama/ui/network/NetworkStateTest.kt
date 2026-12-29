package com.kineticafeel.shortdrama.ui.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NetworkStateTest {

    @Test
    fun validatedNetworkDoesNotDependOnExternalProbeHosts() {
        assertEquals(true, networkConnectivityDecision(true, true, false))
    }

    @Test
    fun disconnectedAndCaptiveNetworksRemainOffline() {
        assertEquals(false, networkConnectivityDecision(false, false, false))
        assertEquals(false, networkConnectivityDecision(true, false, true))
    }

    @Test
    fun unvalidatedInternetNetworkRequiresHttpsProbe() {
        assertNull(networkConnectivityDecision(true, false, false))
    }

    @Test
    fun businessHostResponsesProveReachabilityWithoutRequiringApiSuccess() {
        for (code in listOf(200, 204, 301, 401, 404, 503)) {
            assertTrue(isReachableProbeResponse(code))
        }
        assertFalse(isReachableProbeResponse(-1))
        assertFalse(isReachableProbeResponse(0))
        assertTrue(isReachableProbeResponse(204, 204))
        assertFalse(isReachableProbeResponse(302, 204))
    }

    @Test
    fun localTimeWithinAllowedSkewIsAccurate() {
        val remoteMillis = 1_700_000_000_000L

        assertTrue(
            isLocalTimeAccurate(
                remoteMillis = remoteMillis,
                localMillis = remoteMillis + RemoteTimeMaxSkewMillis,
            )
        )
    }

    @Test
    fun localTimeBeyondAllowedSkewIsInaccurate() {
        val remoteMillis = 1_700_000_000_000L

        assertFalse(
            isLocalTimeAccurate(
                remoteMillis = remoteMillis,
                localMillis = remoteMillis + RemoteTimeMaxSkewMillis + 1,
            )
        )
    }
}

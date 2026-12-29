package com.kineticafeel.shortdrama.ui.screens.tasks

import org.junit.Assert.assertEquals
import org.junit.Test

class OkSpinWebLogTest {
    @Test
    fun urlLoggingKeepsOnlySchemeHostAndPort() {
        assertEquals(
            "https://cdn.example.com:8443",
            "https://user:pass@cdn.example.com:8443/secret?gaid=secret#token".okSpinOriginForLog(),
        )
        assertEquals("https://[::1]:443", "https://[::1]/list".okSpinOriginForLog())
    }

    @Test
    fun urlLoggingDoesNotExposeUnsupportedAddresses() {
        assertEquals("unavailable", "native://browser?url=secret".okSpinOriginForLog())
        assertEquals("unavailable", (null as String?).okSpinOriginForLog())
    }
}

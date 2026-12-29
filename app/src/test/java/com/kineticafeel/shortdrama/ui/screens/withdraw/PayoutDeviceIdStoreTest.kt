package com.kineticafeel.shortdrama.ui.screens.withdraw

import com.kineticafeel.shortdrama.i18n.AppLanguage
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PayoutDeviceIdStoreTest {
    @Test
    fun languageIdentitiesSurviveRestartAndSwitchingBack() {
        val persisted = mutableMapOf<String, String>()
        fun store() = PayoutDeviceIdStore(read = persisted::get, write = { k, v -> persisted[k] = v })
        val first = store()
        val english = first.get("android-id", AppLanguage.ENGLISH)
        val portuguese = first.get("android-id", AppLanguage.PORTUGUESE_BR)
        assertEquals("android-id_en", english)
        assertNotEquals(english, portuguese)
        assertEquals(english, first.get("android-id", AppLanguage.ENGLISH))
        val restarted = store()
        assertEquals(english, restarted.get("changed-android-id", AppLanguage.ENGLISH))
        assertEquals(portuguese, restarted.get("changed-android-id", AppLanguage.PORTUGUESE_BR))
        assertEquals(2, persisted.size)
    }

    @Test
    fun failedPersistenceDoesNotCacheAnUnsavedIdentity() {
        var attempts = 0
        val store = PayoutDeviceIdStore(write = { _, _ ->
            attempts++
            if (attempts == 1) throw IOException("Disk full")
        })
        assertThrows(IOException::class.java) { store.get("android-id", AppLanguage.ENGLISH) }
        assertEquals("android-id_en", store.get("android-id", AppLanguage.ENGLISH))
        assertEquals(2, attempts)
    }
}

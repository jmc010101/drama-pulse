package com.kineticafeel.shortdrama.data

import net.corekit.core.controller.ChannelUserController
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DramaContentChannelControllerTest {
    @Test
    fun naturalChannelOnlyAllowsOwnedContent() {
        val channel = ChannelUserController.UserChannelType.NATURAL

        assertTrue(isDramaVisibleForChannel(DramaCopyright.OWNED, channel))
        assertFalse(isDramaVisibleForChannel(DramaCopyright.UNLICENSED, channel))
        assertFalse(isDramaVisibleForChannel(null, channel))
    }

    @Test
    fun paidChannelAllowsAllContent() {
        val channel = ChannelUserController.UserChannelType.PAID

        assertTrue(isDramaVisibleForChannel(DramaCopyright.OWNED, channel))
        assertTrue(isDramaVisibleForChannel(DramaCopyright.UNLICENSED, channel))
        assertTrue(isDramaVisibleForChannel(null, channel))
    }
}

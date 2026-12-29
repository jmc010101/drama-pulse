package com.kineticafeel.shortdrama.pushintegration

import androidx.media3.common.Player
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test

class ResidentPlaybackControlTest {
    @Test fun failedPlaybackOffersRetryEvenWhenPlayIntentRemainsTrue() {
        assertEquals(ResidentPlaybackControl.RETRY, residentPlaybackControl(Player.STATE_IDLE, true, true))
        assertEquals(ResidentPlaybackControl.RETRY, residentPlaybackControl(Player.STATE_READY, true, true))
        assertEquals(ResidentPlaybackControl.RETRY, residentPlaybackControl(Player.STATE_IDLE, false, false))
        assertEquals(ResidentPlaybackControl.PAUSE, residentPlaybackControl(Player.STATE_BUFFERING, true, false))
        assertEquals(ResidentPlaybackControl.PLAY, residentPlaybackControl(Player.STATE_READY, false, false))
        assertEquals(ResidentPlaybackControl.RETURN_TO_APP, residentPlaybackControl(Player.STATE_ENDED, true, false))
    }

    @Test fun retryPreparesBeforePlayingAndNeverSeeksOrChangesEpisode() {
        val calls = mutableListOf<String>()
        val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
            calls += method.name
            null
        } as Player
        applyResidentPlaybackControl(player, ResidentPlaybackControl.RETRY)
        assertEquals(listOf("prepare", "play"), calls)
        calls.clear()
        applyResidentPlaybackControl(player, ResidentPlaybackControl.PLAY)
        assertEquals(listOf("play"), calls)
        calls.clear()
        applyResidentPlaybackControl(player, ResidentPlaybackControl.PAUSE)
        assertEquals(listOf("pause"), calls)
        calls.clear()
        applyResidentPlaybackControl(player, ResidentPlaybackControl.RETURN_TO_APP)
        assertTrue(calls.isEmpty())
    }
}

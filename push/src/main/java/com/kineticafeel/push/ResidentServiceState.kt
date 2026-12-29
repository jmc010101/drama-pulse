package com.kineticafeel.push

internal enum class ResidentServiceMode(val notificationId: Int) {
    PLAYBACK(ResidentNotifications.PLAYBACK_ID), PROGRESS(ResidentNotifications.PROGRESS_ID),
}

internal data class ResidentServiceContent<T>(val mode: ResidentServiceMode, val notification: T)

/** The shared service has one owner; late cleanup from the other mode cannot remove it. */
internal class ResidentServiceState<T> {
    var content: ResidentServiceContent<T>? = null
        private set

    fun set(mode: ResidentServiceMode, notification: T) {
        content = ResidentServiceContent(mode, notification)
    }

    fun clear(mode: ResidentServiceMode): Boolean {
        if (content?.mode != mode) return false
        content = null
        return true
    }

    fun needsPlaybackTimeout(isPlaying: Boolean): Boolean =
        content?.mode == ResidentServiceMode.PLAYBACK && !isPlaying

    fun keepAfterTaskRemoved(): Boolean = content?.mode == ResidentServiceMode.PROGRESS
}

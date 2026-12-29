package com.kineticafeel.shortdrama.ui.pip

/** Keep the PiP session until fullscreen resumes: exit may be reported before or after ON_STOP. */
internal class PipPlaybackLifecycle(initiallyInPip: Boolean) {
    private var pipSession = initiallyInPip

    fun onModeChanged(inPip: Boolean, resumed: Boolean) {
        if (inPip) pipSession = true
        else if (resumed) pipSession = false
    }

    fun onResume(inPip: Boolean) { pipSession = inPip }

    fun shouldPauseOnStop(inPip: Boolean): Boolean = pipSession || inPip
}

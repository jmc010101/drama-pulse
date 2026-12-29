package com.kineticafeel.shortdrama.data

import net.corekit.core.controller.ChannelUserController

/** Dev-only channel override. forceSetChannel persists the value and notifies existing listeners. */
object UserChannelDebugController {
    fun setPaid(paid: Boolean) {
        ChannelUserController.forceSetChannel(
            if (paid) {
                ChannelUserController.UserChannelType.PAID
            } else {
                ChannelUserController.UserChannelType.NATURAL
            }
        )
    }
}

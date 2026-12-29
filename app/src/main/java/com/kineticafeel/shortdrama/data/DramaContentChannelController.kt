package com.kineticafeel.shortdrama.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.corekit.core.controller.ChannelUserController

/**
 * 把 SDK 的用户渠道转换为短剧内容可见范围，并向页面暴露可观察状态。
 *
 * 在 Application.onCreate 阶段调用 [initialize]：同步当前渠道并监听后续归因变化，
 * 渠道切换后页面会立即收到状态并重新拉取对应版权范围的内容。
 */
object DramaContentChannelController {
    private val _channel = MutableStateFlow(ChannelUserController.UserChannelType.NATURAL)
    val channel: StateFlow<ChannelUserController.UserChannelType> = _channel.asStateFlow()

    @Volatile
    private var initialized = false

    private val listener = object : ChannelUserController.ChannelChangeListener {
        override fun onChannelChanged(
            oldChannel: ChannelUserController.UserChannelType,
            newChannel: ChannelUserController.UserChannelType,
        ) {
            _channel.value = newChannel
        }
    }

    fun initialize() {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            ChannelUserController.addChannelChangeListener(listener)
            _channel.value = ChannelUserController.getCurrentChannel()
            initialized = true
        }
    }

    /** Application.onCreate 初始化完成前安全地按 NATURAL 收紧内容。 */
    fun currentChannel(): ChannelUserController.UserChannelType = _channel.value
}

/** 自然量严格只展示 owned；买量渠道不限制版权状态。未知状态在自然量下按不可见处理。 */
internal fun isDramaVisibleForChannel(
    copyright: DramaCopyright?,
    channel: ChannelUserController.UserChannelType,
): Boolean = channel == ChannelUserController.UserChannelType.PAID || copyright == DramaCopyright.OWNED

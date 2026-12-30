package com.kineticafeel.shortdrama.ad

import com.remax.ads.AdFailure

/** 签到、领取沿用原口径，只有展示后正常关闭才算看过广告。 */
sealed class AdResult<out T> {
    data class Success<T>(val data: T) : AdResult<T>()
    data class Failure(val error: AdFailure) : AdResult<Nothing>()
}

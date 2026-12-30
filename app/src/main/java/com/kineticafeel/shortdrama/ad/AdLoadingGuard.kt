package com.kineticafeel.shortdrama.ad

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** 每次竞价只持有自己的加载窗口。取消、异常和正常返回都在提交展示之前关闭它。 */
internal suspend inline fun <T> withAdLoading(
    dismiss: () -> Unit,
    request: () -> T,
): T {
    try {
        currentCoroutineContext().ensureActive()
        return request().also { currentCoroutineContext().ensureActive() }
    } finally {
        dismiss()
    }
}

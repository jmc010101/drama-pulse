package com.kineticafeel.shortdrama.ui.screens.tasks

import java.net.URI
import java.net.URLDecoder
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal fun HttpUrl.isOkSpinListUrl(): Boolean = isHttps && username.isEmpty() && password.isEmpty()

/** 仅首次请求列表和手动重试开启一次加载，刷新和历史回退不会重新开启。 */
internal class OkSpinListLoad(private val onLoaded: () -> Unit) {
    private var pending = false

    fun start() { pending = true }

    fun cancel() { pending = false }

    /** 列表首次可见就上报，避免用户进入游戏后收不到列表的完成回调。 */
    fun onListVisible() {
        if (!pending) return
        pending = false
        onLoaded()
    }

    /** 完成回调可能先到，只接受当前列表文档，忽略重定向前的旧回调。 */
    fun onPageFinished(url: String, currentUrl: String?) {
        if (url == currentUrl && url.toHttpUrlOrNull()?.isOkSpinListUrl() == true) onListVisible()
    }
}

internal fun String?.okSpinOriginForLog(): String {
    val url = this?.toHttpUrlOrNull() ?: return "unavailable"
    val host = if (':' in url.host) "[${url.host}]" else url.host
    return "${url.scheme}://$host:${url.port}"
}

internal data class OkSpinListHistoryEntry(val index: Int, val url: String) {
    fun backOffset(currentIndex: Int, savedIndexUrl: String?): Int? =
        (index - currentIndex).takeIf { it < 0 && savedIndexUrl == url }
}

internal sealed interface OkSpinWebAction {
    data class OpenLanding(val url: HttpUrl) : OkSpinWebAction
    data object Close : OkSpinWebAction
    data object InvalidLink : OkSpinWebAction
}

internal fun parseOkSpinWebAction(raw: String): OkSpinWebAction? {
    val command = raw.substringBefore('?').substringBefore('#')
    if (command.equals("native://close", ignoreCase = true)) return OkSpinWebAction.Close
    if (!command.equals("native://browser", ignoreCase = true)) return null

    val url = runCatching {
        val encoded = URI(raw).rawQuery?.split('&')
            ?.singleOrNull { it.substringBefore('=') == "url" }?.substringAfter('=', "")
        encoded?.let { URLDecoder.decode(it, Charsets.UTF_8.name()) }
            ?.takeIf { link -> URI(link).let { it.rawAuthority != null && it.rawUserInfo == null } }
            ?.toHttpUrlOrNull()
            ?.takeIf { it.username.isEmpty() && it.password.isEmpty() }
    }.getOrNull()
    return url?.let(OkSpinWebAction::OpenLanding) ?: OkSpinWebAction.InvalidLink
}

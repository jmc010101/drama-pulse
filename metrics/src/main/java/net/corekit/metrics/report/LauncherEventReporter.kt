package net.corekit.metrics.report

import net.corekit.core.report.ReportDataManager

/**
 * Launcher 相关埋点统一出口。
 */
object LauncherEventReporter {

    private const val SELF_APP_ACTION_PREFIX = "app.lawnchair.action."

    private fun report(event: String, values: Map<String, Any?>? = null) {
        val filteredValues = linkedMapOf<String, Any>()
        values?.forEach { (key, value) ->
            if (value != null) {
                filteredValues[key] = value
            }
        }
        ReportDataManager.reportData(event, filteredValues)
    }

    private fun normalizeSelfAppAction(action: String?): String? {
        val rawAction = action?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val normalizedAction = when {
            rawAction.startsWith(SELF_APP_ACTION_PREFIX) -> rawAction.removePrefix(SELF_APP_ACTION_PREFIX)
            rawAction.contains('.') -> rawAction.substringAfterLast('.')
            else -> rawAction
        }
        return normalizedAction.takeIf { it.isNotEmpty() }
    }

    // ---------------------------------------------------------------------
    // Launcher 通用埋点
    // ---------------------------------------------------------------------

    @JvmStatic
    fun reportClickIcon(app: String?) {
        report("Click_ICON", mapOf("App" to app?.trim().orEmpty()))
    }

    @JvmStatic
    fun reportClickSelfApp(action: String?) {
        val normalizedAction = normalizeSelfAppAction(action) ?: return
        report("Click_Self_App", mapOf("action" to normalizedAction))
    }

    // ---------------------------------------------------------------------
    // 默认桌面引导埋点
    // ---------------------------------------------------------------------

    @JvmStatic
    fun reportIntroducePageShow() = report("Introduce_Page_Show")

    @JvmStatic
    fun reportIntroduceClickDeny() = report("Introduce_Click_Deny")

    @JvmStatic
    fun reportIntroduceClickAllow() = report("Introduce_Click_Allow")

    @JvmStatic
    fun reportIntroduce2PageShow() = report("Introduce2_Page_Show")

    @JvmStatic
    fun reportIntroduce2ClickNotNow() = report("Introduce2_Click_NotNow")

    @JvmStatic
    fun reportIntroduce2ClickContinue() = report("Introduce2_Click_Continue")

    @JvmStatic
    fun reportSetAsDefault(position: String?) {
        report("Set_As_Default", mapOf("position" to position?.trim().orEmpty()))
    }

    @JvmStatic
    fun reportCancelAsDefault() = report("Cancel_As_Default")

    // ---------------------------------------------------------------------
    // 新闻模块埋点
    // ---------------------------------------------------------------------

    @JvmStatic
    fun reportMainNewsView() = report("Main_News_View")

    @JvmStatic
    fun reportNewsDetailClick() = report("News_Detail_Click")

    @JvmStatic
    fun reportNewsRefreshClick() = report("News_Refresh_Click")

    // ---------------------------------------------------------------------
    // Web Search 埋点
    // ---------------------------------------------------------------------

    @JvmStatic
    fun reportWebSearchView() = report("WebSearch_View")

    @JvmStatic
    fun reportWebSearcherSearchClick() = report("WebSearcher_Search_Click")

    @JvmStatic
    fun reportWebSearcherSearchSubmit() = report("WebSearcher_Search_Submit")

    @JvmStatic
    fun reportWebSearcherNewsClick() = report("WebSearcher_News_Click")

    @JvmStatic
    fun reportWebSearcherHotClick() = report("WebSearcher_Hot_Click")

    @JvmStatic
    fun reportWebSearcherHotShow() = report("WebSearcher_Hot_Show")

    @JvmStatic
    fun reportWebSearcherNewsShow() = report("WebSearcher_News_Show")

    // ---------------------------------------------------------------------
    // 天气模块埋点
    // ---------------------------------------------------------------------

    @JvmStatic
    fun reportWeatherView() = report("Weather_View")

    // ---------------------------------------------------------------------
    // App Search 埋点
    // ---------------------------------------------------------------------

    @JvmStatic
    fun reportAppSearchView() = report("AppSearch_View")

    @JvmStatic
    fun reportAppSearchInputClick() = report("AppSearch_Input_Click")

    @JvmStatic
    fun reportAppSearchSubmit() = report("AppSearch_Submit")

    @JvmStatic
    fun reportAppSearchRecentAppShow() = report("AppSearch_RecentApp_Show")

    @JvmStatic
    fun reportAppSearchRecentAppClick() = report("AppSearch_RecentApp_Click")

    @JvmStatic
    fun reportAppSearchHotWordShow() = report("AppSearch_HotWord_Show")

    @JvmStatic
    fun reportAppSearchHotWordClick() = report("AppSearch_HotWord_Click")

    @JvmStatic
    fun reportAppSearchNewsClick() = report("AppSearch_News_Click")

    @JvmStatic
    fun reportAppSearchNewsShow() = report("AppSearch_News_Show")

    // ---------------------------------------------------------------------
    // 短视频模块埋点
    // ---------------------------------------------------------------------

    @JvmStatic
    fun reportShortVideoView() = report("ShortVideo_View")

    @JvmStatic
    fun reportShortVideoLike() = report("ShortVideo_Like")

    @JvmStatic
    fun reportShortVideoSwipe() = report("ShortVideo_Swipe")

    // ---------------------------------------------------------------------
    // 负一屏 / 扫描埋点
    // ---------------------------------------------------------------------

    @JvmStatic
    fun reportMainRightSwap() = report("Main_Right_Swap")

    @JvmStatic
    fun reportNewsListLoad() = report("Main_Right_Swipe_News_List_Load")

    @JvmStatic
    fun reportNewsItemClick() = report("Main_Right_Swipe_News_Item_Click")

    @JvmStatic
    fun reportPdfScanClick() = report("Main_Right_Swipe_PDF_Scan_Click")

    @JvmStatic
    fun reportQrScanClick() = report("Main_Right_Swipe_QR_Scan_Click")

    @JvmStatic
    fun reportBarcodeScanClick() = report("Main_Right_Swipe_Barcode_Scan_Click")

    @JvmStatic
    fun reportNewsDetailView() = report("News_Detail_View")

    @JvmStatic
    fun reportPdfScanComplete() = report("PDF_Scan_Complete")

    @JvmStatic
    fun reportQrScanComplete() = report("QR_Scan_Complete")

    @JvmStatic
    fun reportBarcodeScanComplete() = report("Barcode_Scan_Complete")

    @JvmStatic
    fun reportSettingsLockScreenSwitch(enabled: Boolean) {
        report("Settings_LockScreen_Switch", mapOf("enabled" to enabled.toString()))
    }

    @JvmStatic
    fun reportScanHistoryView() = report("Scan_History_View")
}

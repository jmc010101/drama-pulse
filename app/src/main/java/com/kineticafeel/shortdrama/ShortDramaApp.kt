package com.kineticafeel.shortdrama

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import com.android.common.bill.ads.log.AdLogger
import com.kineticafeel.push.PushDebugSettings
import com.kineticafeel.push.PushLogger
import com.kineticafeel.shortdrama.analytics.RemoteGroupingReporter
import com.kineticafeel.shortdrama.analytics.ReelPerksAnalytics
import com.kineticafeel.shortdrama.data.DramaContentChannelController
import com.kineticafeel.shortdrama.data.EngagementRepository
import com.kineticafeel.shortdrama.data.economy.OkSpinRepository
import com.kineticafeel.shortdrama.data.economy.PlaybackProgressRecorder
import com.kineticafeel.shortdrama.data.net.DramaIdentity
import com.kineticafeel.shortdrama.floating.FloatingPermissionController
import com.kineticafeel.shortdrama.launcher.LauncherShortcuts
import com.kineticafeel.shortdrama.mmup.MmupIntegration
import com.kineticafeel.shortdrama.config.RemoteConfigCenter
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import net.corekit.core.controller.ChannelUserController
import net.corekit.core.log.CoreLogger
import net.corekit.metrics.log.MetricsLogger

class ShortDramaApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initializer by lazy { AppInitializer(this) }
    private var isMainProcess: Boolean? = null

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        com.kineticafeel.shortdrama.config.AppMarket.initialize(base)
        initializeCoreConfig()
    }

    override fun onCreate() {
        super.onCreate()
        MmupIntegration.initialize(this)
        if (!isMainProcess(this)) {
            return
        }

        ReelPerksAnalytics.initialize(this)
        DramaContentChannelController.initialize()
        DramaIdentity.initialize(this)
        LauncherShortcuts.publish(this)
        appScope.launch {
            DramaContentChannelController.channel
                .collect { LauncherShortcuts.publish(this@ShortDramaApp) }
        }
        // 在线参数（Firebase Remote Config）启动预拉一次；各业务配置在就绪后读取并缓存。
        initializer.initializeRemoteConfig()
        appScope.launch {
            RemoteConfigCenter.awaitReady()
            withContext(Dispatchers.Main.immediate) {
                MmupIntegration.refreshConfig()
            }
        }
        initializer.initializePush()
        FloatingPermissionController.installReminders(this)
        EngagementRepository.get(this)
        // 恢复已提交的收益上报，活动入口关闭时也继续投递。
        OkSpinRepository.get(this).recoverPayoutReports()
        PlaybackProgressRecorder.get(this)
        appScope.launch {
            RemoteGroupingReporter.report()
        }
        appScope.launch {
            initializer.initializeAds()
        }
    }

    fun preloadAllAds() {
        if (!isMainProcess(this)) {
            return
        }
        appScope.launch {
            initializer.preloadAllAds()
        }
    }

    suspend fun awaitAdsInitialized(): Boolean {
        if (!isMainProcess(this)) {
            return false
        }
        return initializer.awaitAdsInitialized()
    }

    private fun initializeCoreConfig() {
        CoreLogger.setLogEnabled(BuildConfig.SHOW_LOG)
        AdLogger.setLogEnabled(BuildConfig.SHOW_LOG)
        MetricsLogger.enableLog(BuildConfig.SHOW_LOG)
        PushLogger.setLogEnabled(BuildConfig.SHOW_LOG)
        PushDebugSettings.setEnabled(BuildConfig.SHOW_LOG)
        ChannelUserController.setDefaultChannel(BuildConfig.DEFAULT_USER_CHANNEL)
    }

    private fun isMainProcess(context: Context): Boolean {
        isMainProcess?.let { return it }
        val currentProcessName = currentProcessName(context)
        val result = currentProcessName == null || currentProcessName == context.packageName
        isMainProcess = result
        return result
    }

    private fun currentProcessName(context: Context): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return getProcessName()
        }
        val pid = android.os.Process.myPid()
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        return activityManager
            ?.runningAppProcesses
            ?.firstOrNull { it.pid == pid }
            ?.processName
    }
}

package com.kineticafeel.shortdrama.mmup

import android.app.Application
import android.os.Handler
import android.os.Looper
import com.earn.reelperks.drama.credit.dailyrewards.cuujk.zbf
import com.google.firebase.FirebaseApp
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.kineticafeel.shortdrama.config.RemoteConfigCenter
import net.corekit.core.controller.ChannelUserController
import net.corekit.core.log.CoreLogger
import org.json.JSONObject

/** MMUp 1.1.0 的随机接口映射，以本项目 mapping.json 为准。 */
internal object MmupIntegration {
    private const val TARGET_PACKAGE = "com.earn.reelperks.drama.credit.dailyrewards"
    private val mainHandler = Handler(Looper.getMainLooper())
    private var application: Application? = null
    @Volatile private var initializedConfig: MmupConfig? = null
    private var paidActivated = false

    private val gateway = object : MmupAdGateway {
        override fun onImpression(payload: JSONObject) = zbf.tmoo(payload)
        override fun onClick(payload: JSONObject) = zbf.sgjj(payload)
    }

    private val channelListener = object : ChannelUserController.ChannelChangeListener {
        override fun onChannelChanged(
            oldChannel: ChannelUserController.UserChannelType,
            newChannel: ChannelUserController.UserChannelType,
        ) {
            mainHandler.post { activatePaidUser() }
        }
    }

    /** super.onCreate 后在所有进程调用；先使用缓存，缓存加载完成后再次核对。 */
    fun initialize(app: Application) {
        if (application != null) return
        application = app
        if (app.packageName != TARGET_PACKAGE) {
            CoreLogger.w("MMUp: application package does not match SDK")
            return
        }
        ChannelUserController.addChannelChangeListener(channelListener)
        refreshConfig()
        runCatching {
            // Firebase 的自动 Provider 只保证默认进程；MMUp 要求所有进程初始化。
            FirebaseApp.initializeApp(app)
            FirebaseRemoteConfig.getInstance().ensureInitialized().addOnCompleteListener {
                refreshConfig()
            }
        }.onFailure { CoreLogger.w("MMUp: cached config unavailable; SDK disabled", it) }
    }

    /** 默认关闭；在线参数激活后由主进程调用。SDK 不支持热切换 app_id/服务地址。 */
    fun refreshConfig() {
        val app = application ?: return
        if (app.packageName != TARGET_PACKAGE) return
        val config = MmupConfig.parse(RemoteConfigCenter.getString(MmupConfig.REMOTE_KEY))
        MmupAdReporter.clearGateway()
        if (config == null) return
        runCatching {
            if (initializedConfig == null) {
                zbf.nhqks(app, app, config.edgeUrl, config.eventUrl, config.appId)
                initializedConfig = config
                CoreLogger.d("MMUp: SDK 1.1.0 initialized")
            }
            if (initializedConfig != config) {
                CoreLogger.w("MMUp: config changed; restart required before reporting")
                return
            }
            MmupAdReporter.installInitializedGateway(gateway)
            activatePaidUser()
        }.onFailure { CoreLogger.w("MMUp: SDK initialization failed", it) }
    }

    fun isReportingEnabled(): Boolean {
        val active = initializedConfig ?: return false
        return MmupConfig.parse(RemoteConfigCenter.getString(MmupConfig.REMOTE_KEY)) == active
    }

    private fun activatePaidUser() {
        val app = application ?: return
        if (paidActivated || initializedConfig == null) return
        if (MmupConfig.parse(RemoteConfigCenter.getString(MmupConfig.REMOTE_KEY)) != initializedConfig) return
        if (ChannelUserController.getCurrentChannel() != ChannelUserController.UserChannelType.PAID) return
        runCatching {
            // 文档的 unInit 为买量用户入口，不能按方法名称理解成销毁。
            zbf.drhy(app, app)
            paidActivated = true
            CoreLogger.d("MMUp: paid attribution activated")
        }.onFailure { CoreLogger.w("MMUp: paid attribution activation failed", it) }
    }
}

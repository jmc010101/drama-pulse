package com.kineticafeel.shortdrama.config

import com.google.firebase.remoteconfig.CustomSignals
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings
import com.kineticafeel.shortdrama.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import net.corekit.core.log.CoreLogger
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 全 App 在线参数（Firebase Remote Config）的统一入口。
 *
 * 设计：App 启动时 [initialize] 预拉一次，激活后各功能从这里同步读取自己的 key，
 * 不再各自发起 fetch。新增一个在线参数的标准做法：
 *   1) 在 assets 放一份内置兜底配置（离线 / 首帧可用）；
 *   2) 在对应的 *ConfigKeys 里定义 Remote Config 的 key；
 *   3) 功能侧用 [awaitReady] + [getString] 读取并解析，解析失败回退内置配置。
 * 无需改动本类。
 *
 * 失败兜底：fetch 失败（含设备网络屏蔽 googleapis）不抛出、不阻塞——[ready] 仍会在任务
 * 完成时置 true，读取接口返回上次激活值 / 空，由各功能回退自己的内置配置。
 */
object RemoteConfigCenter {

    /** 日志前缀（CoreLogger 统一 TAG=CoreModule，开关随 BuildConfig.SHOW_LOG）。 */
    private const val LOG = "RemoteConfig"

    /** dev 包用 0 拉取间隔便于联调（每次都打网络）；prod 用 12h，避免频繁请求。 */
    private val minFetchIntervalSeconds: Long = if (BuildConfig.SHOW_LOG) 0L else 12 * 3600L

    /** 保证只启动一次拉取。 */
    private val started = AtomicBoolean(false)

    private val _ready = MutableStateFlow(false)

    /** 让广告模块共享启动拉取，区分失败与激活后配置未变化。 */
    @Volatile
    internal var fetchSucceeded = false
        private set

    /** 首次 fetchAndActivate 是否已完成（无论成功 / 失败）。功能侧据此等待最新值就绪。 */
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    private val remoteConfig: FirebaseRemoteConfig by lazy {
        FirebaseRemoteConfig.getInstance().also { rc ->
            runCatching {
                rc.setConfigSettingsAsync(
                    FirebaseRemoteConfigSettings.Builder()
                        .setMinimumFetchIntervalInSeconds(minFetchIntervalSeconds)
                        .build()
                )
            }
        }
    }

    /**
     * App 启动时调用一次（幂等）：拉取并激活全部在线参数，完成后置 [ready]=true。
     * 仅触发异步任务、立即返回，不阻塞启动。
     */
    fun initialize() {
        if (!started.compareAndSet(false, true)) return
        CoreLogger.d("$LOG: fetch start (minInterval=${minFetchIntervalSeconds}s)")
        runCatching {
            remoteConfig.fetchAndActivate()
                .addOnCompleteListener { task ->
                    fetchSucceeded = task.isSuccessful
                    if (task.isSuccessful) {
                        // result=true 表示拉到并激活了新配置；false 表示沿用上次激活值（命中缓存 / 无更新）。
                        CoreLogger.d("$LOG: fetch success, activatedNew=${task.result}")
                    } else {
                        CoreLogger.w("$LOG: fetch failed", task.exception)
                    }
                    _ready.value = true
                }
        }.onFailure { e ->
            // getInstance / 设置异常也不阻塞读取：直接标记就绪，走内置兜底。
            CoreLogger.e("$LOG: fetch dispatch error, fall back to bundled config", e)
            _ready.value = true
        }
    }

    /**
     * 挂起直到首次拉取完成（成功或失败都会返回）。
     * 若尚未 [initialize]（理论上不会，启动已调用）则先触发一次，避免永久挂起。
     */
    suspend fun awaitReady() {
        if (!started.get()) initialize()
        _ready.first { it }
    }

    /** 读取字符串型在线参数；缺失 / 异常返回空串。 */
    fun getString(key: String): String =
        runCatching { remoteConfig.getString(key) }.getOrDefault("")

    /** 只读 Firebase 已激活的远端值。未下发返回 null，显式下发的空串原样返回。 */
    internal fun getRemoteString(key: String): String? = runCatching {
        val value = remoteConfig.getValue(key)
        if (value.source == FirebaseRemoteConfig.VALUE_SOURCE_REMOTE) value.asString() else null
    }.getOrNull()

    /** 读取布尔型在线参数；缺失 / 异常返回 false。 */
    fun getBoolean(key: String): Boolean =
        runCatching { remoteConfig.getBoolean(key) }.getOrDefault(false)

    /** 读取整型在线参数；缺失 / 异常返回 0。 */
    fun getLong(key: String): Long =
        runCatching { remoteConfig.getLong(key) }.getOrDefault(0L)

    /** 读取浮点型在线参数；缺失 / 异常返回 0.0。 */
    fun getDouble(key: String): Double =
        runCatching { remoteConfig.getDouble(key) }.getOrDefault(0.0)

    /** 设置 Firebase Remote Config 自定义信号；失败只记日志，不影响启动链路。 */
    fun setCustomSignal(key: String, value: String) {
        runCatching {
            remoteConfig.setCustomSignals(
                CustomSignals.Builder()
                    .put(key, value)
                    .build()
            ).addOnFailureListener { e ->
                CoreLogger.w("$LOG: set custom signal task failed, key=$key", e)
            }
        }.onFailure { e ->
            CoreLogger.w("$LOG: set custom signal failed, key=$key", e)
        }
    }
}

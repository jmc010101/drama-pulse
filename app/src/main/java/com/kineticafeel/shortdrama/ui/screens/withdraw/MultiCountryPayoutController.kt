package com.kineticafeel.shortdrama.ui.screens.withdraw

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.telephony.TelephonyManager
import android.webkit.WebSettings
import com.kineticafeel.shortdrama.BuildConfig
import com.kineticafeel.shortdrama.i18n.AppLanguage
import com.kineticafeel.shortdrama.i18n.resolveAppLanguage
import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.RealPayoutRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import net.corekit.core.log.CoreLogger
import net.corekit.metrics.adjust.AdjustTracker
import net.corekit.metrics.data.ThinkingReporter
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.math.BigDecimal
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** 新支付服务运行环境。非 prod flavor 默认按 dev 处理。 */
enum class PayoutEnvironment {
    DEV,
    PROD;

    companion object {
        fun current(): PayoutEnvironment =
            if (BuildConfig.FLAVOR == "prod") PROD else DEV
    }
}

/** 配置文件中的三个独立档位区域。 */
enum class PayoutRegion {
    BRAZIL,
    INDONESIA,
    UNITED_STATES,
}

/** 一个可配置档位；[price] 为该区域当地货币价格，未知时为空。 */
data class PayoutTierDefinition(
    val tierId: Int,
    val price: Double?,
)

/** 有沙盒能力的区域在 dev 环境实际发送的测试账户。巴西不使用账户覆盖。 */
sealed interface PayoutDevAccount {
    /** 印尼钱包测试账号，走 Indonesia 账户体。 */
    data class Indonesia(val account: IndonesiaPayoutAccount) : PayoutDevAccount
}

/** 区域下一个环境的配置；dev 可通过 [accountOverride] 覆盖实际发送账户。 */
data class PayoutEnvironmentConfig(
    val tiers: List<PayoutTierDefinition>,
    val accountOverride: PayoutDevAccount?,
)

/** 单个区域按环境拆分的配置。 */
data class PayoutRegionConfig(
    val dev: PayoutEnvironmentConfig,
    val prod: PayoutEnvironmentConfig,
) {
    internal fun config(environment: PayoutEnvironment): PayoutEnvironmentConfig =
        if (environment == PayoutEnvironment.PROD) prod else dev
}

/** 从 assets/payout/payout_service_config.json 读取的新支付服务配置。 */
data class PayoutServiceConfig(
    val baseUrl: String,
    val bundleId: String,
    val brazil: PayoutRegionConfig,
    val indonesia: PayoutRegionConfig,
    val unitedStates: PayoutRegionConfig,
    val unitedStatesEmailVerificationEnabled: Boolean,
) {
    fun tiers(
        region: PayoutRegion,
        environment: PayoutEnvironment,
    ): List<PayoutTierDefinition> = regionConfig(region).config(environment).tiers

    fun accountOverride(
        region: PayoutRegion,
        environment: PayoutEnvironment,
    ): PayoutDevAccount? =
        regionConfig(region).config(environment).accountOverride

    fun tierIds(
        region: PayoutRegion,
        environment: PayoutEnvironment,
    ): List<Int> = tiers(region, environment).map(PayoutTierDefinition::tierId)

    fun tierId(
        region: PayoutRegion,
        environment: PayoutEnvironment,
        index: Int,
    ): Int {
        val definitions = tiers(region, environment)
        require(index in definitions.indices) {
            "No ${environment.name.lowercase()} tier configured for ${region.name.lowercase()} at index $index"
        }
        return definitions[index].tierId
    }

    private fun regionConfig(region: PayoutRegion): PayoutRegionConfig = when (region) {
        PayoutRegion.BRAZIL -> brazil
        PayoutRegion.INDONESIA -> indonesia
        PayoutRegion.UNITED_STATES -> unitedStates
    }
}

/** PIX Key 类型；传给支付服务的值固定为大写 wire。 */
enum class BrazilPixAccountType(val wire: String) {
    CPF("CPF"),
    PHONE("PHONE"),
    EMAIL("EMAIL"),
    EVP("EVP"),
}

/** 巴西正式环境 PIX 账户。DocumentType 按服务协议固定为 CPF。 */
data class BrazilPayoutAccount(
    val name: String,
    val accountType: BrazilPixAccountType,
    val account: String,
    val documentNumber: String,
)

/**
 * 巴西配置数组下标，分别对应 R$0.5 和 R$1.5。
 *
 * 巴西没有沙盒环境，dev 与 prod 共用同一组真实档位，调用即为真实付款。
 */
object BrazilPayoutTierIndex {
    const val BRL_0_50 = 0
    const val BRL_1_50 = 1
}

/**
 * 印尼提现的 `TargetORG`：目标收款钱包机构代码。
 *
 * 该数值由支付服务协议固定，不是客户端自行生成的档位或账户 ID。
 */
enum class IndonesiaTargetOrg(val wire: Int) {
    /** DANA 钱包，协议值 `TargetORG=1`。 */
    DANA(1),

    /** OVO 钱包，协议值 `TargetORG=2`。 */
    OVO(2),

    /** ShopeePay 钱包，协议值 `TargetORG=3`。 */
    SHOPEEPAY(3),
}

/** 印尼正式环境收款账户。dev 环境会自动替换成配置中的测试账户。 */
data class IndonesiaPayoutAccount(
    val targetOrg: IndonesiaTargetOrg,
    val fullName: String,
    val account: String,
)

/** 印尼配置数组首档下标。 */
object IndonesiaPayoutTierIndex {
    const val TEST = 0
}

/** 美国及其他 Tremendous 正式环境收款账户。 */
data class UnitedStatesPayoutAccount(
    val email: String,
)

/** 美国配置数组首档下标。 */
object UnitedStatesPayoutTierIndex {
    const val TEST = 0
}

/** `/payoutv2/payout` 成功响应。 */
data class PayoutCreateResponse(
    val result: Int,
    val message: String?,
    val id: Long,
    val status: Int,
    val reason: String?,
)

/** `/payoutv2/check` 成功响应。 */
data class PayoutCheckResponse(
    val result: Int,
    val message: String?,
    val id: Long,
    val status: Int,
    val reason: String?,
)

/**
 * `/payoutv2/records` 中的一条提现历史。
 *
 * [platform] 见文档 PayoutPlatform（0 Tremendous / 1 V5Pay / 2 Pagsmile / 3 Payermax），
 * [status] 见 PayoutStatus（0 已创建 / 1 提现中 / 2 成功 / 3 失败 / 4 拒绝 / 5 退票 / 10 审核）。
 * [createdAt] 与 [confirmAt] 均为 Unix 秒。
 */
data class PayoutAccountRecord(
    val id: Long,
    val tier: Int,
    val denomination: String?,
    val platform: Int,
    val status: Int,
    val reason: String?,
    val createdAt: Long,
    val confirmAt: Long,
)

/** `/payoutv2/records` 成功响应。 */
data class PayoutRecordsResponse(
    val result: Int,
    val message: String?,
    val records: List<PayoutAccountRecord>,
)

/** `/emailv2/send` 成功响应。时间字段均为 Unix 秒。 */
data class EmailCodeSendResponse(
    val result: Int,
    val message: String?,
    val expireAt: Long,
    val resendCooldownEndsAt: Long,
)

/** `/emailv2/verify` 成功响应。 */
data class EmailCodeVerifyResponse(
    val result: Int,
    val message: String?,
    val email: String,
)

/** 可注入的公共设备参数，生产环境由控制器自动采集。 */
internal data class PayoutDeviceParams(
    val idfv: String? = null,
    val idfa: String? = null,
    val gpsAdid: String? = null,
    val adid: String? = null,
    val androidId: String? = null,
    val userAgent: String? = null,
    val ssAccountId: String? = null,
    val ssDistinctId: String? = null,
    val version: String = BuildConfig.VERSION_NAME,
)

/** 测试可注入的设备上下文；生产环境不需要调用方提供。 */
internal data class PayoutDeviceContext(
    val deviceId: String,
    val params: PayoutDeviceParams,
    val country: String = "BRA",
    val deviceType: String = "Android",
    val deviceVersion: String = "Android",
    val isp: String? = null,
    val network: String? = null,
)

/** `/user/report` 支持的支付服务事件。 */
enum class PayoutEventType(val wire: Int) {
    NOTHING(0),
    CONTENT_COMPLETE(1),
    AD_COMPLETE(2),
}

/**
 * 新版多国家提现控制器。
 *
 * 封装支付服务网络协议；现有巴西提现业务通过 [WithdrawPayoutController] 适配接入：
 * - 覆盖 login / report / prepayout / payout / check / records / email V2 接口；
 * - Base URL、固定 Bundle ID 和各区域 dev/prod Tier 数组统一从 assets 配置读取；
 * - login 使用应用 Secret；会话接口使用登录 Token；正式 payout 使用 prepayout 一次性 Token；
 * - 非登录请求统一携带 UserId / Nonce，并对原始 JSON body 做 HMAC-SHA256；
 * - prod 分别发送 Brasil / Indonesia / Tremendous 账户以及配置数组中对应下标的 prod Tier；
 * - 巴西 dev/prod 都使用调用方传入的 PIX 账户，并按环境读取对应 Tier；
 * - 印尼 dev 使用配置中的测试账户；美国所有环境使用调用方邮箱及对应环境的 Tier；
 * - 注意：巴西渠道（V5Pay / Pagsmile）没有沙盒，其 dev Tier 与 prod 完全相同，dev 下调用会产生真实付款；
 *   只有 Tremendous 与 Payermax（印尼）提供沙盒档位；
 * - Secret 默认取 [BuildConfig.PAYOUT_HMAC_SECRET]（来源 config/app.properties，可用环境变量覆盖），
 *   构造参数仍可注入以便测试。签名使用的 JSON 字符串与实际发送的 body 完全一致。
 */
class MultiCountryPayoutController internal constructor(
    context: Context?,
    private val hmacSecret: String,
    private val environment: PayoutEnvironment = PayoutEnvironment.current(),
    serviceConfigOverride: PayoutServiceConfig? = null,
    private val client: OkHttpClient = defaultClient(),
    private val nowEpochSeconds: () -> Long = { System.currentTimeMillis() / 1_000L },
    private val deviceContextOverride: PayoutDeviceContext? = null,
    private val nonceSource: () -> String = { UUID.randomUUID().toString() },
    private val publicIpResolver: suspend () -> String? = { resolvePublicIp(client) },
    private val deviceContextProvider: (suspend () -> PayoutDeviceContext)? = null,
    private val languageProvider: () -> AppLanguage = { context?.resolveAppLanguage() ?: AppLanguage.ENGLISH },
) {
    private val appContext = context?.applicationContext ?: context
    val serviceConfig: PayoutServiceConfig = serviceConfigOverride
        ?: loadPayoutServiceConfig(requireNotNull(context) { "Context is required without service config override" })
    private val sessionMutex = Mutex()
    private val deviceContextMutex = Mutex()
    private val publicIpMutex = Mutex()

    private val sessions = ConcurrentHashMap<AppLanguage, PayoutSession>()
    private val deviceIdStore by lazy { appContext?.let(PayoutDeviceIdStore::create) ?: PayoutDeviceIdStore() }

    @Volatile
    private var cachedDeviceContext: PayoutDeviceContext? = null

    @Volatile
    private var cachedPublicIp: String? = null

    init {
        require(hmacSecret.isNotBlank()) { "HMAC secret must not be blank" }
    }

    /** 首页渲染后提前建立会话，与事件上报和提现请求共用缓存及登录互斥锁。 */
    internal suspend fun ensureLoggedIn(market: AppMarket) {
        val route = market.payoutRoute
        if (route == null) {
            CoreLogger.d("$LOG: skip home login market=${market.key} reason=local_only")
            return
        }
        val country = route.countryIso3
        val language = sessionLanguage(country)
        CoreLogger.d("$LOG: home login market=${market.key} cached=${sessions.containsKey(language)}")
        ensureSession(country, language)
    }

    suspend fun createBrazilPayout(
        account: BrazilPayoutAccount,
        tierIndex: Int,
    ): PayoutCreateResponse = createPayout(
        account = brazilAccountJson(account),
        tierId = serviceConfig.tierId(PayoutRegion.BRAZIL, environment, tierIndex),
        market = MARKET_BRAZIL,
        country = COUNTRY_BRAZIL,
    )

    suspend fun createIndonesiaPayout(
        account: IndonesiaPayoutAccount,
        tierIndex: Int,
    ): PayoutCreateResponse = createPayout(
        account = indonesiaAccountJson(resolveIndonesiaAccount(account)),
        tierId = serviceConfig.tierId(PayoutRegion.INDONESIA, environment, tierIndex),
        market = MARKET_INDONESIA,
        country = COUNTRY_INDONESIA,
    )

    suspend fun createUnitedStatesPayout(
        account: UnitedStatesPayoutAccount,
        tierIndex: Int,
    ): PayoutCreateResponse = createPayout(
        account = tremendousAccountJson(account),
        tierId = serviceConfig.tierId(PayoutRegion.UNITED_STATES, environment, tierIndex),
        market = MARKET_UNITED_STATES,
        country = COUNTRY_UNITED_STATES,
    )

    /**
     * 上报支付服务风控事件。该接口与提现接口共用服务端每用户每分钟限额，由服务端统一判定。
     */
    suspend fun reportEvent(
        eventType: PayoutEventType,
        value: Double = 0.0,
        adType: String? = null,
        languageTag: String? = null,
        marketKey: String? = null,
    ) {
        val language = languageTag?.let(AppLanguage::fromTag) ?: languageProvider()
        require(value.isFinite() && value >= 0.0) { "Payout event value must be finite and non-negative" }
        // 互动广告在打开会话时确定归属市场，期间切换语言或设备地区不改变出款风控上报路由。
        val market = marketKey?.let(AppMarket::fromCountry)
            ?: if (appContext != null) AppMarket.current(language) else AppMarket.fromLanguage(language)
        val route = market.payoutRoute ?: return
        val country = route.countryIso3
        val operation = buildString {
            append("report event=${eventType.name.lowercase(Locale.US)}")
            adType?.normalizedLogValue()?.let { append(" ad_type=$it") }
        }
        authenticatedPost(
            path = PATH_USER_REPORT,
            payload = JSONObject().apply {
                put("EventType", eventType.wire)
                put("Value", value)
            },
            operation = operation,
            country = country,
        )
    }

    /**
     * 申请美国 Tremendous 收款邮箱验证码。
     *
     * 本能力是否用于产品流程由 [PayoutServiceConfig.unitedStatesEmailVerificationEnabled] 决定；方法本身始终
     * 可调用，便于联调和服务端开通前后平滑切换。
     */
    suspend fun sendUnitedStatesEmailCode(email: String): EmailCodeSendResponse {
        val normalizedEmail = email.normalizedEmail()
        val response = authenticatedPost(
            path = PATH_EMAIL_SEND,
            payload = JSONObject().put("Email", normalizedEmail),
            operation = "send united_states email code",
            country = COUNTRY_UNITED_STATES,
        ).response
        return EmailCodeSendResponse(
            result = response.result,
            message = response.message,
            expireAt = response.body.optLong("ExpireAt", 0L),
            resendCooldownEndsAt = response.body.optLong("ResendCooldownEndsAt", 0L),
        )
    }

    /** 校验美国 Tremendous 收款邮箱验证码；成功后由业务层保存返回的已验证邮箱。 */
    suspend fun verifyUnitedStatesEmailCode(
        email: String,
        code: String,
    ): EmailCodeVerifyResponse {
        val normalizedEmail = email.normalizedEmail()
        val normalizedCode = code.trim()
        require(normalizedCode.isNotEmpty()) { "Email verification code must not be blank" }
        val response = authenticatedPost(
            path = PATH_EMAIL_VERIFY,
            payload = JSONObject().apply {
                put("Email", normalizedEmail)
                put("Code", normalizedCode)
            },
            operation = "verify united_states email code",
            country = COUNTRY_UNITED_STATES,
        ).response
        val verifiedEmail = response.body.optionalString("Email")
            ?: throw IOException("Email verify response missing Email")
        return EmailCodeVerifyResponse(
            result = response.result,
            message = response.message,
            email = verifiedEmail,
        )
    }

    /** 查询当前巴西登录用户最近的提现历史；V2 每页固定返回最多 10 条。 */
    suspend fun fetchBrazilPayoutRecords(
        offset: Int = 0,
    ): PayoutRecordsResponse = fetchRecords(
        offset = offset,
        market = MARKET_BRAZIL,
        country = COUNTRY_BRAZIL,
    )

    /** 查询当前印尼登录用户最近的提现历史；V2 每页固定返回最多 10 条。 */
    suspend fun fetchIndonesiaPayoutRecords(
        offset: Int = 0,
    ): PayoutRecordsResponse = fetchRecords(
        offset = offset,
        market = MARKET_INDONESIA,
        country = COUNTRY_INDONESIA,
    )

    /** 查询当前美国登录用户最近的提现历史；V2 每页固定返回最多 10 条。 */
    suspend fun fetchUnitedStatesPayoutRecords(
        offset: Int = 0,
    ): PayoutRecordsResponse = fetchRecords(
        offset = offset,
        market = MARKET_UNITED_STATES,
        country = COUNTRY_UNITED_STATES,
    )

    /** 调用方提供当前业务地区，查询与提现复用同一地区会话，不按设备 Locale 选择。 */
    suspend fun checkPayout(id: Long, route: RealPayoutRoute): PayoutCheckResponse {
        require(id > 0) { "Payout id must be positive" }
        val response = authenticatedPost(
            path = PATH_CHECK,
            payload = JSONObject().put("Id", id),
            operation = "check",
            country = route.countryIso3,
        ).response
        return PayoutCheckResponse(
            result = response.result,
            message = response.message,
            id = response.body.optLong("Id", 0L),
            status = response.body.optInt("Status", PAYOUT_STATUS_REVIEW),
            reason = response.body.optionalString("Reason"),
        )
    }

    private suspend fun fetchRecords(
        offset: Int,
        market: String,
        country: String,
    ): PayoutRecordsResponse {
        require(offset >= 0) { "Payout records offset must not be negative" }
        val response = authenticatedPost(
            path = PATH_RECORDS,
            payload = JSONObject().put("Offset", offset),
            operation = "records market=$market offset=$offset",
            country = country,
        ).response
        val array = response.body.optJSONArray("Records")
        val records = buildList(array?.length() ?: 0) {
            for (index in 0 until (array?.length() ?: 0)) {
                val item = array?.optJSONObject(index) ?: continue
                add(
                    PayoutAccountRecord(
                        id = item.optLong("Id", 0L),
                        tier = item.optInt("Tier", UNKNOWN_TIER),
                        denomination = item.optionalString("Denomination"),
                        platform = item.optInt("Platform", UNKNOWN_PLATFORM),
                        status = item.optInt("Status", PAYOUT_STATUS_REVIEW),
                        reason = item.optionalString("Reason"),
                        createdAt = item.optLong("CreatedAt", 0L),
                        confirmAt = item.optLong("ConfirmAt", 0L),
                    )
                )
            }
        }
        return PayoutRecordsResponse(
            result = response.result,
            message = response.message,
            records = records,
        )
    }

    private suspend fun createPayout(
        account: JSONObject,
        tierId: Int,
        market: String,
        country: String,
    ): PayoutCreateResponse {
        val prepared = authenticatedPost(
            path = PATH_PREPAYOUT,
            payload = JSONObject().put("Tier", tierId),
            operation = "prepayout market=$market tier=$tierId",
            country = country,
        )
        val payoutToken = prepared.response.body.optionalString("PayoutToken")
            ?: throw IOException("Prepayout response missing PayoutToken")
        val device = deviceContext()
        val payload = JSONObject().apply {
            put("Account", account)
            put(
                "DeviceParams",
                device.params.toJson(),
            )
        }
        val response = post(
            path = PATH_PAYOUT,
            payload = payload,
            operation = "payout market=$market tier=$tierId",
            auth = RequestAuth.Payout(
                userId = prepared.session.userId,
                payoutToken = payoutToken,
            ),
        )
        val payoutId = response.body.optLong("Id", 0L)
        if (payoutId <= 0) throw IOException("Payout create response missing valid Id")
        return PayoutCreateResponse(
            result = response.result,
            message = response.message,
            id = payoutId,
            status = response.body.optInt("Status", PAYOUT_STATUS_REVIEW),
            reason = response.body.optionalString("Reason"),
        )
    }

    private suspend fun authenticatedPost(
        path: String,
        payload: JSONObject,
        operation: String,
        country: String,
    ): AuthenticatedResponse {
        // Preserve the established identities for each real market, independently of UI translation.
        val language = sessionLanguage(country)
        val firstSession = ensureSession(country, language)
        return try {
            AuthenticatedResponse(
                session = firstSession,
                response = post(
                    path = path,
                    payload = payload,
                    operation = operation,
                    auth = RequestAuth.Session(firstSession),
                ),
            )
        } catch (error: PayoutServiceException) {
            if (!error.isExpiredSession()) throw error
            invalidateSession(language, firstSession)
            val refreshed = ensureSession(country, language)
            AuthenticatedResponse(
                session = refreshed,
                response = post(
                    path = path,
                    payload = payload,
                    operation = "$operation after relogin",
                    auth = RequestAuth.Session(refreshed),
                ),
            )
        }
    }

    private fun sessionLanguage(country: String): AppLanguage = when (country) {
        COUNTRY_BRAZIL -> AppLanguage.PORTUGUESE_BR
        COUNTRY_INDONESIA -> AppLanguage.INDONESIAN
        COUNTRY_UNITED_STATES -> AppLanguage.ENGLISH
        else -> error("Unsupported payout country: $country")
    }

    private suspend fun ensureSession(country: String, language: AppLanguage): PayoutSession {
        sessions[language]?.let { return it }
        return sessionMutex.withLock {
            sessions[language] ?: login(country, language).also { sessions[language] = it }
        }
    }

    private suspend fun invalidateSession(language: AppLanguage, expected: PayoutSession) {
        sessionMutex.withLock {
            sessions.remove(language, expected)
        }
    }

    private suspend fun login(country: String, language: AppLanguage): PayoutSession {
        val device = deviceContext()
        val loginDeviceId = when (environment) {
            // 与旧生产版本一致：各地区都用原始 Android ID，不读取已有的带后缀缓存。
            PayoutEnvironment.PROD -> device.deviceId
            // dev 保留各地区固定测试身份；未配置时使用持久化的语言后缀身份。
            PayoutEnvironment.DEV -> payoutLoginDeviceIdForBuild(language)
                ?: withContext(Dispatchers.IO) { deviceIdStore.get(device.deviceId, language) }
        }
        val response = post(
            path = PATH_USER_LOGIN,
            payload = JSONObject().apply {
                put("DeviceId", loginDeviceId)
                put("Country", country.ifBlank { device.country })
                put("DeviceType", device.deviceType)
                put("DeviceVersion", device.deviceVersion)
                putIfNotBlank("Isp", device.isp)
                putIfNotBlank("Gaid", device.params.gpsAdid)
                putIfNotBlank("Adid", device.params.adid)
                putIfNotBlank("Network", device.network)
                putIfNotBlank("UserAgent", payoutRequestUserAgentForBuild(device.params.userAgent))
                put("Version", device.params.version)
            },
            operation = "login",
            auth = RequestAuth.Login,
        )
        val userId = response.body.optLong("UserId", 0L)
        val token = response.body.optionalString("Token")
        if (userId <= 0L || token == null) throw IOException("Login response missing UserId or Token")
        return PayoutSession(userId = userId, token = token)
    }

    private suspend fun post(
        path: String,
        payload: JSONObject,
        operation: String,
        auth: RequestAuth,
    ): ParsedResponse = withContext(Dispatchers.IO) {
        val body = payload.toString()
        val timestamp = nowEpochSeconds().toString()
        val nonce = when (auth) {
            RequestAuth.Login -> null
            is RequestAuth.Payout,
            is RequestAuth.Session,
            -> nonceSource().also { require(it.isNotBlank()) { "Payout nonce must not be blank" } }
        }
        val sign = when (auth) {
            RequestAuth.Login -> sign(
                content = "${serviceConfig.bundleId}-$timestamp-$body",
                key = hmacSecret,
            )
            is RequestAuth.Payout -> sign(
                content = "${serviceConfig.bundleId}-$timestamp-$nonce-$body",
                key = auth.payoutToken,
            )
            is RequestAuth.Session -> sign(
                content = "${serviceConfig.bundleId}-$timestamp-$nonce-$body",
                key = auth.session.token,
            )
        }
        val url = "${serviceConfig.baseUrl}/$path"
        val startMillis = System.currentTimeMillis()
        val requestBuilder = Request.Builder()
            .url(url)
            .post(body.toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "application/json")
            .header("Content-Type", "application/json")
            .header("BundleId", serviceConfig.bundleId)
            .header("Timestamp", timestamp)
            .header("Sign", sign)
        when (auth) {
            RequestAuth.Login -> Unit
            is RequestAuth.Payout -> requestBuilder
                .header("UserId", auth.userId.toString())
                .header("Nonce", requireNotNull(nonce))
            is RequestAuth.Session -> requestBuilder
                .header("UserId", auth.session.userId.toString())
                .header("Nonce", requireNotNull(nonce))
        }
        val request = requestBuilder.build()

        CoreLogger.d("$LOG: request $operation path=/$path")
        CoreLogger.d(
            "$LOG: request headers $operation path=/$path\n" +
                request.formattedProtocolHeadersForLog()
        )
        CoreLogger.d(
            "$LOG: request body $operation path=/$path\n" +
                body.formattedJsonForLog()
        )
        runCatching {
            client.newCall(request).execute().use { response ->
                val responseBody = response.body?.string().orEmpty()
                val costMillis = System.currentTimeMillis() - startMillis
                CoreLogger.d(
                    "$LOG: response $operation path=/$path http=${response.code} cost=${costMillis}ms " +
                        "body=${responseBody.redactedForLog().take(MAX_LOG_BODY)}"
                )
                val json = responseBody.toJsonOrNull()
                if (!response.isSuccessful) {
                    if (path == PATH_PAYOUT && response.code == HTTP_TOO_MANY_REQUESTS) {
                        logRateLimitedPublicIp()
                    }
                    throw PayoutServiceException(
                        httpCode = response.code,
                        result = json?.optInt("Result")?.takeIf { json.has("Result") },
                        serverMessage = json?.optionalString("Message")
                            ?: responseBody.trim().takeIf { it.isNotEmpty() },
                        message = "Payout HTTP ${response.code}",
                        retryAfterMillis = payoutRetryAfterMillis(
                            response.header("Retry-After"),
                            nowEpochSeconds() * 1_000L,
                        ),
                    )
                }
                val parsed = json ?: throw IOException("Payout response is not valid JSON")
                // 服务端使用默认值省略：成功 Result=0 时 JSON 中不包含 Result 字段。
                val result = parsed.optInt("Result", RESULT_SUCCESS)
                val message = parsed.optionalString("Message")
                if (result != RESULT_SUCCESS) {
                    throw PayoutServiceException(
                        httpCode = response.code,
                        result = result,
                        serverMessage = message,
                        message = "Payout business error result=$result",
                    )
                }
                ParsedResponse(result = result, message = message, body = parsed)
            }
        }.onFailure {
            val costMillis = System.currentTimeMillis() - startMillis
            CoreLogger.w(
                "$LOG: failed $operation path=/$path cost=${costMillis}ms error=${it.message}"
            )
        }.getOrThrow()
    }

    /**
     * payout 的 IP 限流发生在业务逻辑之前，服务响应中没有返回限流所使用的客户端 IP。
     * 仅在 payout 返回 429 时查询一次公网出口 IP 并缓存，方便服务端定位并清理限制。
     */
    private suspend fun logRateLimitedPublicIp() {
        val publicIp = runCatching {
            cachedPublicIp ?: publicIpMutex.withLock {
                cachedPublicIp ?: publicIpResolver()
                    ?.trim()
                    ?.takeIf { it.matches(PUBLIC_IP_PATTERN) }
                    ?.also { cachedPublicIp = it }
            }
        }.getOrNull()
        CoreLogger.w(
            "$LOG: payout rate limited path=/$PATH_PAYOUT publicIp=${publicIp ?: "unavailable"}"
        )
    }

    private fun sign(content: String, key: String): String {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(key.toByteArray(StandardCharsets.UTF_8), HMAC_ALGORITHM))
        return mac.doFinal(content.toByteArray(StandardCharsets.UTF_8))
            .joinToString(separator = "") { byte ->
                "%02x".format(Locale.US, byte.toInt() and 0xff)
            }
    }

    private suspend fun deviceContext(): PayoutDeviceContext {
        deviceContextOverride?.let { return it }
        cachedDeviceContext?.let { return it }
        return deviceContextMutex.withLock {
            // 首次采集可能挂起；锁内复查，避免并发请求采集出不同的 UA 和设备参数。
            cachedDeviceContext ?: (deviceContextProvider?.invoke() ?: collectDeviceContext())
                .also { cachedDeviceContext = it }
        }
    }

    private suspend fun collectDeviceContext(): PayoutDeviceContext {
        val context = requireNotNull(appContext) { "Context is required to collect payout device params" }
        val androidId = deviceId()
        val gpsAdid = AdjustTracker.retrieveGoogleAdvertisingId(context).orEmpty()
        val adjustAdid = AdjustTracker.retrieveAdidOrNull().orEmpty()
        return PayoutDeviceContext(
            deviceId = androidId,
            params = PayoutDeviceParams(
                gpsAdid = gpsAdid,
                adid = adjustAdid,
                androidId = androidId,
                userAgent = userAgent(),
                ssAccountId = ThinkingReporter.retrieveAccountId()
                    ?: gpsAdid.ifBlank { androidId },
                ssDistinctId = ThinkingReporter.retrieveDistinctId()
                    ?: androidId,
            ),
            country = localeCountryIso3(),
            deviceType = listOf(Build.MANUFACTURER, Build.MODEL)
                .filter { it.isNotBlank() }
                .joinToString(" ")
                .ifBlank { "Android" },
            deviceVersion = "Android OS ${Build.VERSION.RELEASE} / API-${Build.VERSION.SDK_INT} " +
                "(${Build.DISPLAY})",
            isp = runCatching {
                (context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager)
                    ?.networkOperatorName
            }.getOrNull(),
            network = AdjustTracker.retrieveAttribution()?.network?.takeIf { it.isNotBlank() }
                ?: DEFAULT_ATTRIBUTION_NETWORK,
        )
    }

    private fun localeCountryIso3(): String {
        val country = Locale.getDefault().country
        return runCatching { Locale("", country).isO3Country }
            .getOrDefault(COUNTRY_UNITED_STATES)
    }

    private fun userAgent(): String =
        runCatching { WebSettings.getDefaultUserAgent(requireNotNull(appContext)) }.getOrNull()
            ?: System.getProperty("http.agent")
            ?: "Mozilla/5.0 (Android)"

    private fun deviceId(): String {
        deviceContextOverride?.deviceId?.takeIf { it.isNotBlank() }?.let { return it }
        val context = requireNotNull(appContext) { "Context is required to read payout device id" }
        return Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ANDROID_ID,
        )?.takeIf { it.isNotBlank() } ?: UNKNOWN_DEVICE_ID
    }

    private fun brazilAccountJson(account: BrazilPayoutAccount): JSONObject {
        val name = account.name.trim()
        val documentNumber = account.documentNumber.filter(Char::isDigit)
        val payoutAccount = when (account.accountType) {
            BrazilPixAccountType.CPF -> account.account.filter(Char::isDigit)
            else -> account.account.trim()
        }
        require(name.isNotEmpty()) { "Brazil payout name must not be blank" }
        require(payoutAccount.isNotEmpty()) { "Brazil payout account must not be blank" }
        require(documentNumber.length == CPF_LENGTH) { "Brazil CPF must contain 11 digits" }
        if (account.accountType == BrazilPixAccountType.CPF) {
            require(payoutAccount == documentNumber) {
                "Brazil CPF account must equal document number"
            }
        }
        return JSONObject().put(
            "Brasil",
            JSONObject().apply {
                put("Name", name)
                put("AccountType", account.accountType.wire)
                put("Account", payoutAccount)
                put("DocumentType", DOCUMENT_TYPE_CPF)
                put("DocumentNumber", documentNumber)
            },
        )
    }

    private fun indonesiaAccountJson(account: IndonesiaPayoutAccount): JSONObject {
        val fullName = account.fullName.trim()
        val accountValue = account.account.trim()
        require(fullName.isNotEmpty()) { "Indonesia payout name must not be blank" }
        require(accountValue.isNotEmpty()) { "Indonesia payout account must not be blank" }
        return JSONObject().put(
            "Indonesia",
            JSONObject().apply {
                put("TargetORG", account.targetOrg.wire)
                put("FullName", fullName)
                put("Account", accountValue)
            },
        )
    }

    private fun tremendousAccountJson(account: UnitedStatesPayoutAccount): JSONObject {
        val email = account.email.normalizedEmail()
        return JSONObject().put(
            "Tremendous",
            JSONObject().put("Email", email),
        )
    }

    /** 印尼 Dev 只覆盖测试钱包和号码；姓名沿用调用方传入的收款人姓名。 */
    private fun resolveIndonesiaAccount(account: IndonesiaPayoutAccount): IndonesiaPayoutAccount {
        if (environment == PayoutEnvironment.PROD) return account
        val override = serviceConfig.accountOverride(PayoutRegion.INDONESIA, environment)
            as? PayoutDevAccount.Indonesia
            ?: error("Missing dev account override for indonesia payout")
        return override.account.copy(fullName = account.fullName)
    }

    private fun String.normalizedEmail(): String = trim().also {
        require(it.isNotEmpty()) { "Tremendous email must not be blank" }
    }

    private fun PayoutDeviceParams.toJson(): JSONObject = JSONObject().apply {
        putIfNotBlank("Idfv", idfv)
        putIfNotBlank("Idfa", idfa)
        putIfNotBlank("GpsAdid", gpsAdid)
        putIfNotBlank("Adid", adid)
        putIfNotBlank("AndroidId", androidId)
        putIfNotBlank("UserAgent", payoutRequestUserAgentForBuild(userAgent))
        putIfNotBlank("SSAccountId", ssAccountId)
        putIfNotBlank("SSDistinctId", ssDistinctId)
        put("Version", version)
    }

    private fun JSONObject.putIfNotBlank(key: String, value: String?) {
        value?.takeIf { it.isNotBlank() }?.let { put(key, it) }
    }

    private fun String.toJsonOrNull(): JSONObject? =
        runCatching { JSONObject(this) }.getOrNull()

    private fun String.redactedForLog(): String {
        val json = toJsonOrNull() ?: return this
        if (json.has("Token")) json.put("Token", "***")
        if (json.has("PayoutToken")) json.put("PayoutToken", "***")
        return json.toString()
    }

    /** Debug 联调日志使用；Value 展开为普通小数，签名与发送仍使用原始 [String]。 */
    private fun String.formattedJsonForLog(): String {
        val json = toJsonOrNull() ?: return this
        json.optJSONObject("Account")?.optJSONObject("Indonesia")?.let { account ->
            if (account.has("FullName")) account.put("FullName", "***")
        }
        val formatted = json.toString(JSON_LOG_INDENT_SPACES)
        return SCIENTIFIC_VALUE_LOG_PATTERN.replace(formatted) { match ->
            match.groupValues[1] + BigDecimal(match.groupValues[2]).toPlainString() + match.groupValues[3]
        }
    }

    /** 只打印协议 Header；Sign 保留字段但隐藏值，Secret/Token 从未作为 Header 发送。 */
    private fun Request.formattedProtocolHeadersForLog(): String =
        JSONObject().apply {
            REQUEST_LOG_HEADER_NAMES.forEach { name ->
                header(name)?.let { value ->
                    put(name, if (name == HEADER_SIGN) "***" else value)
                }
            }
        }.toString(JSON_LOG_INDENT_SPACES)

    private fun String.normalizedLogValue(): String? =
        trim()
            .lowercase(Locale.US)
            .replace(NON_LOG_VALUE_CHARACTER, "_")
            .take(MAX_LOG_VALUE_LENGTH)
            .takeIf { it.isNotEmpty() }

    private fun JSONObject.optionalString(key: String): String? =
        optString(key).trim().takeIf { it.isNotEmpty() }

    private data class ParsedResponse(
        val result: Int,
        val message: String?,
        val body: JSONObject,
    )

    private data class PayoutSession(
        val userId: Long,
        val token: String,
    )

    private data class AuthenticatedResponse(
        val session: PayoutSession,
        val response: ParsedResponse,
    )

    private sealed interface RequestAuth {
        data object Login : RequestAuth
        data class Session(val session: PayoutSession) : RequestAuth
        data class Payout(val userId: Long, val payoutToken: String) : RequestAuth
    }

    private fun PayoutServiceException.isExpiredSession(): Boolean =
        result == RESULT_TOKEN_EXPIRED || result == RESULT_TOKEN_EXPIRED_ALTERNATE ||
            httpCode == HTTP_UNAUTHORIZED || httpCode == HTTP_SIGNATURE_FAILED

    companion object {
        private const val LOG = "MultiCountryPayout"
        private const val CONFIG_ASSET_PATH = "payout/payout_service_config.json"
        private const val PATH_USER_LOGIN = "user/login"
        private const val PATH_USER_REPORT = "user/report"
        private const val PATH_PREPAYOUT = "payoutv2/prepayout"
        private const val PATH_PAYOUT = "payoutv2/payout"
        private const val PATH_CHECK = "payoutv2/check"
        private const val PATH_RECORDS = "payoutv2/records"
        private const val PATH_EMAIL_SEND = "emailv2/send"
        private const val PATH_EMAIL_VERIFY = "emailv2/verify"
        private const val HMAC_ALGORITHM = "HmacSHA256"
        private const val RESULT_SUCCESS = 0
        private const val RESULT_TOKEN_EXPIRED = 201
        private const val RESULT_TOKEN_EXPIRED_ALTERNATE = 406
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_SIGNATURE_FAILED = 406
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private const val PAYOUT_STATUS_REVIEW = 10

        /** V2 服务端固定每次最多返回 10 条历史记录。 */
        const val MAX_RECORDS_LIMIT = 10

        /** 响应缺字段时的兜底值；协议里 0 是合法的 Tremendous / 待审核，不能当未知用。 */
        private const val UNKNOWN_PLATFORM = -1
        private const val UNKNOWN_TIER = -1
        private const val DOCUMENT_TYPE_CPF = "CPF"
        private const val CPF_LENGTH = 11
        private const val UNKNOWN_DEVICE_ID = "unknown"
        private const val MARKET_BRAZIL = "brazil"
        private const val MARKET_INDONESIA = "indonesia"
        private const val MARKET_UNITED_STATES = "united_states"
        private const val COUNTRY_BRAZIL = "BRA"
        private const val COUNTRY_INDONESIA = "IDN"
        private const val COUNTRY_UNITED_STATES = "USA"
        private const val DEFAULT_ATTRIBUTION_NETWORK = "Organic"
        private const val MAX_LOG_BODY = 1_000
        private const val MAX_LOG_VALUE_LENGTH = 64
        private const val JSON_LOG_INDENT_SPACES = 2
        // 只匹配独占一行的 Value 数字，不修改字符串字段中的相似内容。
        private val SCIENTIFIC_VALUE_LOG_PATTERN =
            Regex("""(?m)^(\s*"Value": )(-?\d+(?:\.\d+)?[eE][+-]?\d+)(,?)$""")
        private const val HEADER_SIGN = "Sign"
        private const val PUBLIC_IP_LOOKUP_URL = "https://api.ipify.org"
        private val PUBLIC_IP_PATTERN = Regex("^[0-9A-Fa-f:.]{2,45}$")
        private val NON_LOG_VALUE_CHARACTER = Regex("[^a-z0-9_-]")
        private val REQUEST_LOG_HEADER_NAMES = listOf(
            "Accept",
            "Content-Type",
            "BundleId",
            "Timestamp",
            "UserId",
            "Nonce",
            HEADER_SIGN,
        )
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

        private fun resolvePublicIp(client: OkHttpClient): String? {
            val lookupClient = client.newBuilder()
                .callTimeout(5, TimeUnit.SECONDS)
                .build()
            val request = Request.Builder()
                .url(PUBLIC_IP_LOOKUP_URL)
                .get()
                .build()
            return lookupClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.string() else null
            }
        }

        /**
         * 业务侧入口。默认使用编译期注入的密钥，调用方无需持有 secret。
         *
         * 注意：密钥绑定 [PayoutServiceConfig.bundleId]（固定为 prod 包名），dev 与 prod 共用同一个值。
         */
        fun create(
            context: Context,
            hmacSecret: String = BuildConfig.PAYOUT_HMAC_SECRET,
            environment: PayoutEnvironment = PayoutEnvironment.current(),
        ): MultiCountryPayoutController = MultiCountryPayoutController(
            context = context,
            hmacSecret = hmacSecret,
            environment = environment,
        )

        private fun loadPayoutServiceConfig(context: Context): PayoutServiceConfig {
            val appContext = context.applicationContext ?: context
            val raw = appContext.assets.open(CONFIG_ASSET_PATH)
                .bufferedReader()
                .use { it.readText() }
            val root = JSONObject(raw)
            val baseUrl = root.optString("baseUrl").trim().trimEnd('/')
            val bundleId = root.optString("bundleId").trim()
            require(baseUrl.isNotEmpty()) { "Payout baseUrl must not be blank" }
            require(bundleId.isNotEmpty()) { "Payout bundleId must not be blank" }
            val tiers = root.optJSONObject("tiers")
                ?: error("Payout config missing tiers")
            val unitedStates = tiers.optJSONObject("unitedStates")
                ?: error("Payout config missing region unitedStates")
            return PayoutServiceConfig(
                baseUrl = baseUrl,
                bundleId = bundleId,
                brazil = tiers.requireRegionConfig("brazil"),
                indonesia = tiers.requireRegionConfig("indonesia"),
                unitedStates = tiers.requireRegionConfig("unitedStates"),
                unitedStatesEmailVerificationEnabled =
                    unitedStates.optBoolean("emailVerificationEnabled", false),
            )
        }

        private fun JSONObject.toDevAccountOverride(): PayoutDevAccount =
            when (val region = optString("region").trim().lowercase(Locale.US)) {
                "indonesia" -> PayoutDevAccount.Indonesia(toIndonesiaAccountOverride())
                else -> error("Unsupported development payout account region '$region'")
            }

        private fun JSONObject.toIndonesiaAccountOverride(): IndonesiaPayoutAccount {
            val targetOrgValue = optInt("targetOrg", -1)
            val targetOrg = IndonesiaTargetOrg.entries.firstOrNull { it.wire == targetOrgValue }
                ?: error("Invalid development Indonesia targetOrg=$targetOrgValue")
            val fullName = optString("fullName").trim()
            val account = optString("account").trim()
            require(fullName.isNotEmpty()) { "Development payout fullName must not be blank" }
            require(account.isNotEmpty()) { "Development payout account must not be blank" }
            return IndonesiaPayoutAccount(
                targetOrg = targetOrg,
                fullName = fullName,
                account = account,
            )
        }

        private fun JSONObject.requireRegionConfig(key: String): PayoutRegionConfig {
            val region = optJSONObject(key) ?: error("Payout config missing region $key")
            return PayoutRegionConfig(
                dev = region.requireEnvironmentConfig("dev", key),
                prod = region.requireEnvironmentConfig("prod", key),
            )
        }

        private fun JSONObject.requireEnvironmentConfig(
            environment: String,
            region: String,
        ): PayoutEnvironmentConfig {
            val config = optJSONObject(environment)
                ?: error("Payout config missing $region.$environment object")
            val override = config.optJSONObject("accountOverride")
                ?.toDevAccountOverride()
            if (environment == "dev" && region == "indonesia") {
                require(override != null) {
                    "Payout config missing $region.dev accountOverride"
                }
            }
            return PayoutEnvironmentConfig(
                tiers = config.requireTierDefinitions(environment, region),
                accountOverride = override,
            )
        }

        private fun JSONObject.requireTierDefinitions(
            environment: String,
            region: String,
        ): List<PayoutTierDefinition> {
            val array = optJSONArray("tiers")
                ?: error("Payout config missing $region.$environment.tiers array")
            return buildList(array.length()) {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index)
                        ?: error("Invalid payout tier object at $region.$environment[$index]")
                    val tierId = item.optInt("tierId", -1)
                    require(tierId >= 0) {
                        "Invalid payout tier id at $region.$environment[$index]"
                    }
                    val price = if (item.has("price")) {
                        item.optDouble("price", Double.NaN).also {
                            require(it.isFinite() && it > 0.0) {
                                "Invalid payout price at $region.$environment[$index]"
                            }
                        }
                    } else {
                        null
                    }
                    add(PayoutTierDefinition(tierId = tierId, price = price))
                }
            }
        }
    }
}

package com.kineticafeel.shortdrama.ui.screens.withdraw

import android.content.Context
import com.kineticafeel.shortdrama.config.RealPayoutRoute
import com.kineticafeel.shortdrama.config.AppMarket

/** 提现接口成功创建的服务端记录。 */
data class WithdrawPayoutRecord(
    val id: String,
    val recordNo: String,
    val error: Int,
)

/** 提现记录查询结果。status 取自新支付服务的 PayoutStatus。 */
data class WithdrawPayoutCheck(
    val status: Int,
    val error: Int,
    val reason: String? = null,
)

/** `/payoutv2/records` 返回的一条服务端提现记录。 */
data class WithdrawPayoutRemoteRecord(
    val recordNo: String,
    val status: Int,
    val reason: String? = null,
)

interface WithdrawPayoutGateway {
    suspend fun submit(
        tierIndex: Int,
        account: PaymentAccount,
    ): WithdrawPayoutRecord?

    suspend fun check(recordNo: String): WithdrawPayoutCheck?

    /** 按服务端分页偏移查询当前用户的提现记录；V2 每页固定最多 10 条。 */
    suspend fun records(offset: Int = 0): List<WithdrawPayoutRemoteRecord>
}

/**
 * 现有提现业务与 [MultiCountryPayoutController] 之间的地区收款适配层。
 *
 * 上层仍以本地记录和 [WithdrawPayoutGateway] 驱动流程；实际提交、签名、设备参数、档位配置和记录同步
 * 全部交给新支付服务。新服务的 Long 订单 Id 转成字符串保存到既有 serverRecordNo 字段，避免数据库迁移。
 */
class WithdrawPayoutController internal constructor(
    private val payoutService: MultiCountryPayoutController,
    private val marketProvider: () -> AppMarket,
) : WithdrawPayoutGateway {

    /** 冷启动登录与 report、提现及查询统一按 payoutRoute 判断，仅真实提现地区调用服务端。 */
    internal suspend fun ensureLoggedIn() {
        payoutService.ensureLoggedIn(marketProvider())
    }

    override suspend fun submit(
        tierIndex: Int,
        account: PaymentAccount,
    ): WithdrawPayoutRecord {
        val market = marketProvider()
        val route = requireNotNull(market.payoutRoute) { "Local-only market cannot submit API payouts" }
        require(account.method == market.paymentMethod) { "Payment account does not match payout market" }
        val response = when (route) {
            RealPayoutRoute.INDONESIA -> payoutService.createIndonesiaPayout(
                account = account.toIndonesiaPayoutAccount(),
                tierIndex = tierIndex,
            )
            RealPayoutRoute.BRAZIL -> payoutService.createBrazilPayout(
                account = account.toBrazilPayoutAccount(),
                tierIndex = tierIndex,
            )
            RealPayoutRoute.UNITED_STATES -> {
                require(account.emailVerified) { "Email must be verified before payout" }
                payoutService.createUnitedStatesPayout(UnitedStatesPayoutAccount(account.keyValue), tierIndex)
            }
        }
        val id = response.id.toString()
        return WithdrawPayoutRecord(
            id = id,
            recordNo = id,
            error = 0,
        )
    }

    internal suspend fun sendEmailCode(email: String): EmailCodeSendResponse {
        require(marketProvider().payoutRoute == RealPayoutRoute.UNITED_STATES)
        return payoutService.sendUnitedStatesEmailCode(email)
    }

    internal suspend fun verifyEmailCode(email: String, code: String): EmailCodeVerifyResponse {
        require(marketProvider().payoutRoute == RealPayoutRoute.UNITED_STATES)
        return payoutService.verifyUnitedStatesEmailCode(email, code)
    }

    override suspend fun check(recordNo: String): WithdrawPayoutCheck? {
        val route = marketProvider().payoutRoute ?: return null
        val id = recordNo.toLongOrNull()?.takeIf { it > 0 } ?: return null
        val response = payoutService.checkPayout(id, route)
        return WithdrawPayoutCheck(status = response.status, error = 0, reason = response.reason)
    }

    override suspend fun records(offset: Int): List<WithdrawPayoutRemoteRecord> {
        val route = marketProvider().payoutRoute ?: return emptyList()
        return (when (route) {
            RealPayoutRoute.BRAZIL -> payoutService.fetchBrazilPayoutRecords(offset)
            RealPayoutRoute.INDONESIA -> payoutService.fetchIndonesiaPayoutRecords(offset)
            RealPayoutRoute.UNITED_STATES -> payoutService.fetchUnitedStatesPayoutRecords(offset)
        }).records.mapNotNull { record ->
            record.id.takeIf { it > 0L }?.let { id ->
                WithdrawPayoutRemoteRecord(
                    recordNo = id.toString(),
                    status = record.status,
                    reason = record.reason,
                )
            }
        }
    }

    /** 与提现共用同一个 [MultiCountryPayoutController]，从而复用登录 Token。 */
    internal suspend fun reportEvent(
        eventType: PayoutEventType,
        value: Double,
        adType: String?,
        languageTag: String? = null,
        marketKey: String? = null,
    ) {
        payoutService.reportEvent(eventType, value, adType, languageTag, marketKey)
    }

    private fun PaymentAccount.toIndonesiaPayoutAccount(): IndonesiaPayoutAccount {
        require(hasRequiredPayoutDetails) { "Indonesia payout requires a valid payee name and wallet number" }
        return IndonesiaPayoutAccount(targetOrg, fullName.trim(), normalizeIndonesiaWalletNumber(keyValue))
    }

    private fun PaymentAccount.toBrazilPayoutAccount(): BrazilPayoutAccount {
        require(hasRequiredPayoutDetails) { "Brazil payout requires a valid payee name and CPF" }
        val cpf = cpf.filter(Char::isDigit)
        val payoutAccount = when (keyType) {
            PixKeyType.CPF -> keyValue.ifBlank { this.cpf }.filter(Char::isDigit)
            else -> keyValue.trim()
        }
        return BrazilPayoutAccount(
            name = fullName.trim(),
            accountType = keyType.toBrazilAccountType(),
            account = payoutAccount,
            documentNumber = cpf,
        )
    }

    private fun PixKeyType.toBrazilAccountType(): BrazilPixAccountType = when (this) {
        PixKeyType.CPF -> BrazilPixAccountType.CPF
        PixKeyType.PHONE -> BrazilPixAccountType.PHONE
        PixKeyType.EMAIL -> BrazilPixAccountType.EMAIL
        PixKeyType.RANDOM_KEY -> BrazilPixAccountType.EVP
    }

    companion object {
        @Volatile
        private var instance: WithdrawPayoutController? = null

        fun get(context: Context): WithdrawPayoutController =
            instance ?: synchronized(this) {
                val appContext = context.applicationContext
                instance ?: WithdrawPayoutController(
                    payoutService = MultiCountryPayoutController.create(appContext),
                    marketProvider = { AppMarket.current() },
                ).also { instance = it }
            }
    }
}

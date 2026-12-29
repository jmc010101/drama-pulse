package com.kineticafeel.shortdrama.ui.screens.withdraw

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * PIX 收款 Key 的类型。[wire] 为持久化 / 上报用的稳定标识，不随 UI 语言变化。
 * 当前绑定入口固定 CPF，保留历史枚举仅用于读取旧本地数据。
 */
enum class PixKeyType(val wire: String) {
    CPF("cpf"),
    EMAIL("email"),
    PHONE("phone"),
    RANDOM_KEY("random_key");

    companion object {
        /** 未知 / 空回退 CPF（设计稿默认选中 CPF）。 */
        fun fromWire(value: String?): PixKeyType =
            entries.firstOrNull { it.wire == value } ?: CPF
    }
}

/** 提现页当前支持的收款方式。 */
enum class WithdrawPaymentMethod(val wire: String) {
    PIX("pix"),
    PAYPAL("paypal"),
    LOCAL("local"),
    TREMENDOUS("tremendous"),
    INDONESIA_WALLET("indonesia_wallet");

    companion object {
        /** 旧版本本地账户没有 method 字段，按 PIX 兼容读取。 */
        fun fromWire(value: String?): WithdrawPaymentMethod =
            entries.firstOrNull { it.wire == value } ?: PIX
    }
}

/**
 * 已绑定的收款账户。纯本地持久化的展示 / 回填数据。
 *
 * @param cpf       PIX 时为付款人 CPF；邮箱收款时复用为账号文本，便于兼容旧存储结构。
 * @param keyType   PIX Key 类型；邮箱收款固定为 [PixKeyType.EMAIL]，不会进入 PIX 接口。
 * @param keyValue  当前收款账号展示值。
 * @param fullName  巴西和印尼收款人姓名。
 * @param method    收款方式，旧数据默认按 [WithdrawPaymentMethod.PIX] 读取。
 */
data class PaymentAccount(
    val cpf: String,
    val keyType: PixKeyType,
    val keyValue: String,
    val fullName: String,
    val method: WithdrawPaymentMethod = WithdrawPaymentMethod.PIX,
    val targetOrg: IndonesiaTargetOrg = IndonesiaTargetOrg.DANA,
    val emailVerified: Boolean = false,
    val marketKey: String? = null,
    val bankName: String = "",
)

internal val PaymentAccount.isReadyForPayout: Boolean
    get() = method != WithdrawPaymentMethod.TREMENDOUS || emailVerified

internal val IndonesiaTargetOrg.displayName: String
    get() = when (this) {
        IndonesiaTargetOrg.DANA -> "DANA"
        IndonesiaTargetOrg.OVO -> "OVO"
        IndonesiaTargetOrg.SHOPEEPAY -> "ShopeePay"
    }

/**
 * 提现「收款方式」绑定账户的唯一读写入口（SharedPreferences 持久化）。
 *
 * 设计：收款账户是单条用户记录、字段少、需跨会话保留，故用 SharedPreferences（与 App 内其它
 * 轻量本地态一致），不进 Room。绑定 / 解绑通过 [account] StateFlow 实时驱动提现页收款方式选中态。
 *
 * 美国邮箱验证通过后持久化；旧 PayPal 仅供默认地区使用，不转为 Tremendous。各地区真实打款由对应地区提现链路处理。
 */
class PaymentAccountStore internal constructor(private val prefs: SharedPreferences) {

    private val _account = MutableStateFlow(read())

    /** 当前已绑定账户；null = 未绑定（提现页当前收款方式按钮不选中）。 */
    val account: StateFlow<PaymentAccount?> = _account.asStateFlow()

    /** 是否已绑定收款账户。 */
    val isBound: Boolean get() = _account.value != null

    /** 绑定 / 更新收款账户并持久化，随后推送给观察者。 */
    fun bind(account: PaymentAccount) {
        require(account.isReadyForPayout) { "Email must be verified before binding" }
        val normalized = account.normalizedAccount()
        prefs.edit()
            .putString("market_key", normalized.marketKey)
            .putString("bank_name", normalized.bankName.trim())
            .putString(KEY_METHOD, normalized.method.wire)
            .putString(KEY_CPF, normalized.cpf)
            .putString(KEY_TYPE, normalized.keyType.wire)
            .putString(KEY_VALUE, normalized.keyValue)
            .putString(KEY_NAME, normalized.fullName)
            .putInt(KEY_TARGET_ORG, normalized.targetOrg.wire)
            .putBoolean(KEY_EMAIL_VERIFIED, normalized.emailVerified)
            .apply()
        _account.value = normalized
    }

    private fun read(): PaymentAccount? {
        val cpf = prefs.getString(KEY_CPF, null) ?: return null
        val keyValue = prefs.getString(KEY_VALUE, null).orEmpty()
        val fullName = prefs.getString(KEY_NAME, null).orEmpty()
        return PaymentAccount(
            marketKey = prefs.getString("market_key", null),
            bankName = prefs.getString("bank_name", "").orEmpty(),
            cpf = cpf,
            keyType = PixKeyType.fromWire(prefs.getString(KEY_TYPE, null)),
            keyValue = keyValue,
            fullName = fullName,
            method = WithdrawPaymentMethod.fromWire(prefs.getString(KEY_METHOD, null)),
            emailVerified = prefs.getBoolean(KEY_EMAIL_VERIFIED, false),
            targetOrg = IndonesiaTargetOrg.entries.firstOrNull { it.wire == prefs.getInt(KEY_TARGET_ORG, 1) } ?: IndonesiaTargetOrg.DANA,
        ).normalizedAccount().takeIf { it.isReadyForPayout }
    }

    private fun PaymentAccount.normalizedAccount(): PaymentAccount =
        when (method) {
            WithdrawPaymentMethod.INDONESIA_WALLET -> {
                val walletNumber = normalizeIndonesiaWalletNumber(keyValue)
                copy(cpf = walletNumber, keyType = PixKeyType.PHONE, keyValue = walletNumber, fullName = fullName.trim())
            }
            WithdrawPaymentMethod.PIX -> copy(
                method = WithdrawPaymentMethod.PIX,
                keyType = PixKeyType.CPF,
                keyValue = cpf.trim(),
                fullName = fullName.trim(),
            )
            WithdrawPaymentMethod.LOCAL -> copy(cpf = keyValue.trim(), keyValue = keyValue.trim(), bankName = bankName.trim())
            WithdrawPaymentMethod.PAYPAL, WithdrawPaymentMethod.TREMENDOUS -> {
                val accountValue = keyValue.ifBlank { cpf }.trim()
                copy(
                    method = method,
                    cpf = accountValue,
                    keyType = PixKeyType.EMAIL,
                    keyValue = accountValue,
                    fullName = fullName.trim(),
                )
            }
        }

    companion object {
        private const val PREFS_NAME = "withdraw_payment_account"
        private const val KEY_METHOD = "method"
        private const val KEY_CPF = "cpf"
        private const val KEY_TYPE = "key_type"
        private const val KEY_VALUE = "key_value"
        private const val KEY_NAME = "full_name"
        private const val KEY_EMAIL_VERIFIED = "email_verified"
        private const val KEY_TARGET_ORG = "target_org"

        @Volatile
        private var instance: PaymentAccountStore? = null

        fun get(context: Context): PaymentAccountStore =
            instance ?: synchronized(this) {
                instance ?: PaymentAccountStore(
                    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                ).also { instance = it }
            }
    }
}

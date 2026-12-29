package com.kineticafeel.shortdrama.ui.screens.withdraw

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import com.kineticafeel.shortdrama.analytics.EmailVerificationEvent
import java.io.IOException

/** 邮箱与验证码绑定；只有服务端校验成功才生成可持久化的收款账号。 */
internal class EmailVerificationController(
    private val sendCode: suspend (String) -> EmailCodeSendResponse,
    private val verifyCode: suspend (String, String) -> EmailCodeVerifyResponse,
    private val nowSeconds: () -> Long = { System.currentTimeMillis() / 1000L },
    private val onEvent: (EmailVerificationEvent) -> Unit = {},
) {
    var email by mutableStateOf("")
        private set
    var code by mutableStateOf("")
        private set
    var sentEmail by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<Throwable?>(null)
        private set
    var errorDuringVerification by mutableStateOf(false)
        private set
    var expireAt by mutableStateOf(0L)
        private set
    var cooldownEndsAt by mutableStateOf(0L)
        private set

    private var shown = false
    private var finished = false
    private var hasSentCode = false

    fun show() {
        if (shown) return
        shown = true
        track("show", "shown")
    }

    fun dismiss() {
        if (!shown || finished) return
        finished = true
        track("cancel", "cancelled")
    }

    private fun track(action: String, result: String, failure: Exception? = null) {
        val errorCode = when (failure) {
            null -> null
            is PayoutServiceException -> failure.result?.let { "payout_result_$it" }
                ?: failure.httpCode?.let { "http_$it" } ?: "service_error"
            is IOException -> "network_error"
            is IllegalStateException -> "invalid_response"
            else -> "unexpected_error"
        }
        // 埋点失败不能中断验证业务；不得使用 Throwable.message 或服务端 Message。
        runCatching { onEvent(EmailVerificationEvent(action, result, if (sentEmail == null) "email" else "code", errorCode)) }
    }

    fun editEmail(value: String) {
        if (busy) return
        if (email.trim() != value.trim()) {
            sentEmail = null
            code = ""
            expireAt = 0L
        }
        email = value
        error = null
        errorDuringVerification = false
    }

    fun editCode(value: String) {
        if (!busy) { code = value.trim(); error = null; errorDuringVerification = false }
    }

    fun canSend(now: Long = nowSeconds()): Boolean =
        !busy && isValidEmail(email.trim()) && now >= cooldownEndsAt

    fun canVerify(now: Long = nowSeconds()): Boolean =
        !busy && sentEmail == email.trim() && code.isNotBlank() && (expireAt <= 0L || now < expireAt)

    suspend fun send() {
        if (!canSend()) return
        val action = if (hasSentCode) "resend" else "send"
        busy = true
        track(action, "start")
        error = null
        errorDuringVerification = false
        try {
            val address = email.trim()
            val response = sendCode(address)
            if (response.result != 0) throw PayoutServiceException(null, response.result, null, "Email code send failed")
            sentEmail = address
            code = ""
            expireAt = response.expireAt
            cooldownEndsAt = response.resendCooldownEndsAt
            hasSentCode = true
            track(action, "success")
        } catch (e: CancellationException) {
            track(action, "cancelled")
            throw e
        } catch (e: Exception) {
            error = e
            track(action, "fail", e)
            (e as? PayoutServiceException)?.retryAfterMillis?.let {
                cooldownEndsAt = nowSeconds() + (it + 999L) / 1000L
            }
        } finally {
            busy = false
        }
    }

    suspend fun verify(): PaymentAccount? {
        if (!canVerify()) return null
        busy = true
        track("verify", "start")
        error = null
        errorDuringVerification = false
        return try {
            val response = verifyCode(requireNotNull(sentEmail), code)
            if (response.result != 0) throw PayoutServiceException(null, response.result, null, "Email verification failed")
            val verified = response.email.trim()
            check(isValidEmail(verified) && verified.equals(sentEmail, ignoreCase = true)) {
                "Verification returned a different email"
            }
            finished = true
            track("verify", "success")
            PaymentAccount(
                cpf = verified, keyType = PixKeyType.EMAIL, keyValue = verified, fullName = "",
                method = WithdrawPaymentMethod.TREMENDOUS, emailVerified = true,
            )
        } catch (e: CancellationException) {
            track("verify", "cancelled")
            throw e
        } catch (e: Exception) {
            error = e
            track("verify", "fail", e)
            errorDuringVerification = true
            null
        } finally {
            busy = false
        }
    }

    companion object {
        internal fun isValidEmail(value: String): Boolean =
            value.length <= 254 && Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$").matches(value)
    }
}

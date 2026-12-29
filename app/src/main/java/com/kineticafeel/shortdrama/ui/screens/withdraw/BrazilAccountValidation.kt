package com.kineticafeel.shortdrama.ui.screens.withdraw

import java.text.Normalizer

/** Format checks only. The payment provider verifies the name against the CPF holder. */
internal fun isValidBrazilPayeeName(value: String): Boolean {
    val name = Normalizer.normalize(value.trim(), Normalizer.Form.NFC)
    return name.matches(Regex("\\p{L}[\\p{L}\\p{M}'’ \\-]*"))
}

internal fun isValidBrazilCpf(value: String): Boolean =
    value.all { it in '0'..'9' || it == '.' || it == '-' || it.isWhitespace() } &&
        value.count { it in '0'..'9' } == 11

internal val PaymentAccount.hasRequiredPayoutDetails: Boolean
    get() = when (method) {
        WithdrawPaymentMethod.PIX -> isValidBrazilPayeeName(fullName) && isValidBrazilCpf(cpf)
        WithdrawPaymentMethod.INDONESIA_WALLET ->
            isValidIndonesiaPayeeName(fullName) && isValidIndonesiaWalletNumber(keyValue)
        else -> true
    }

internal fun isPayeeNameMismatch(status: Int, reason: String?): Boolean =
    status == 3 && (reason?.contains("PAYEE_NAME_DOES_NOT_MATCH", ignoreCase = true) == true ||
        reason?.contains("invalid name", ignoreCase = true) == true)

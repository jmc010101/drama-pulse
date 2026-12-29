package com.kineticafeel.shortdrama.ui.screens.withdraw

import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.R

enum class LocalAccountField(val key: String, val labelRes: Int) {
    EMAIL("email", R.string.local_account_email),
    PHONE("phone", R.string.local_account_phone),
    UPI("upi", R.string.local_account_upi),
    ACCOUNT_ID("account_id", R.string.local_account_id),
    BANK_ACCOUNT("bank_account", R.string.local_account_bank_account),
    BANK_NAME("bank_name", R.string.local_account_bank_name),
}

data class LocalWithdrawalProfile(val channel: String, val fields: List<LocalAccountField>)

/** v1.0.6 section 3.2. Names/account holders are supplied from the app label, never entered. */
internal fun AppMarket.localWithdrawalProfile(): LocalWithdrawalProfile {
    require(!supportsSpecialWithdraw) { "Real payout markets use their own account forms" }
    return LocalWithdrawalProfile(paymentChannel, accountFields.map { key ->
        LocalAccountField.entries.first { it.key == key }
    })
}

internal fun PaymentAccount.matchesMarket(market: AppMarket): Boolean =
    method == market.paymentMethod && isReadyForPayout &&
        (market.supportsSpecialWithdraw || marketKey == market.key ||
            (market == AppMarket.DEFAULT && marketKey == null && method == WithdrawPaymentMethod.PAYPAL))

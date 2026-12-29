package com.kineticafeel.shortdrama.ui.screens.withdraw

import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.config.RealPayoutRoute
import com.kineticafeel.shortdrama.data.economy.WithdrawalRecord

internal val AppMarket.supportsPayeeNameCorrection: Boolean
    get() = payoutRoute == RealPayoutRoute.BRAZIL || payoutRoute == RealPayoutRoute.INDONESIA

internal val WithdrawalRecord.indonesiaWallet: IndonesiaTargetOrg?
    get() = IndonesiaTargetOrg.entries.firstOrNull { it.displayName == method }

/** Old records may have no currency; their explicit payment method still identifies the route. */
internal fun WithdrawalRecord.matchesNameCheckedMarket(market: AppMarket): Boolean =
    (originalCurrencyCode == null || originalCurrencyCode == market.currencyCode) && when (market.payoutRoute) {
        RealPayoutRoute.BRAZIL -> method == WithdrawController.PIX_METHOD
        RealPayoutRoute.INDONESIA -> indonesiaWallet != null
        else -> false
    }

/** Correct the selected order's wallet/number, never an unrelated currently bound account. */
internal fun WithdrawalRecord.accountForNameCorrection(saved: PaymentAccount?): PaymentAccount {
    val wallet = indonesiaWallet
    return if (wallet != null) {
        saved?.takeIf {
            it.method == WithdrawPaymentMethod.INDONESIA_WALLET && it.targetOrg == wallet &&
                normalizeIndonesiaWalletNumber(it.keyValue) == normalizeIndonesiaWalletNumber(account)
        } ?: PaymentAccount(account, PixKeyType.PHONE, account, "",
            method = WithdrawPaymentMethod.INDONESIA_WALLET, targetOrg = wallet)
    } else {
        require(method == WithdrawController.PIX_METHOD)
        saved?.takeIf {
            it.method == WithdrawPaymentMethod.PIX &&
                it.cpf.filter(Char::isDigit) == account.filter(Char::isDigit)
        } ?: PaymentAccount(account, PixKeyType.CPF, account, "")
    }
}

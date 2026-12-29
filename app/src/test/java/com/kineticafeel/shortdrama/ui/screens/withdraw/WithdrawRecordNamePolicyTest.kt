package com.kineticafeel.shortdrama.ui.screens.withdraw

import com.kineticafeel.shortdrama.config.AppMarket
import com.kineticafeel.shortdrama.data.economy.WithdrawalRecord
import com.kineticafeel.shortdrama.data.economy.WithdrawalStatus
import org.junit.Assert.*
import org.junit.Test

class WithdrawRecordNamePolicyTest {
    private fun record(method: String, currency: String? = "IDR") = WithdrawalRecord(
        id = 1, amount = 0.1, method = method, account = "081313131313",
        serverRecordNo = "1", status = WithdrawalStatus.FAILED, createdAtMillis = 1,
        originalCurrencyCode = currency, failureReason = "invalid name",
    )

    @Test fun nameChecksAreLimitedToTheCurrentBrazilOrIndonesiaMarket() {
        for (wallet in IndonesiaTargetOrg.entries) {
            for (currency in listOf("IDR", null)) {
                val row = record(wallet.displayName, currency)
                assertTrue(row.matchesNameCheckedMarket(AppMarket.INDONESIA))
                assertFalse(row.matchesNameCheckedMarket(AppMarket.BRAZIL))
                assertFalse(row.matchesNameCheckedMarket(AppMarket.UNITED_STATES))
            }
            assertFalse(record(wallet.displayName, "BRL").matchesNameCheckedMarket(AppMarket.INDONESIA))
        }
        assertTrue(record("PIX", "BRL").matchesNameCheckedMarket(AppMarket.BRAZIL))
        assertTrue(record("PIX", null).matchesNameCheckedMarket(AppMarket.BRAZIL))
        assertFalse(record("PIX", "BRL").matchesNameCheckedMarket(AppMarket.INDONESIA))
        assertFalse(record("Email", "USD").matchesNameCheckedMarket(AppMarket.UNITED_STATES))
        assertFalse(AppMarket.UNITED_STATES.supportsPayeeNameCorrection)
    }

    @Test fun correctionPreservesEachWalletAndPrefillsOnlyItsMatchingSavedAccount() {
        for (wallet in IndonesiaTargetOrg.entries) {
            val row = record(wallet.displayName)
            val saved = PaymentAccount(row.account, PixKeyType.PHONE, row.account, "Siti Nurhaliza",
                method = WithdrawPaymentMethod.INDONESIA_WALLET, targetOrg = wallet)
            assertEquals(saved, row.accountForNameCorrection(saved))
            val wrongWallet = IndonesiaTargetOrg.entries.first { it != wallet }
            for (unrelated in listOf(null, saved.copy(targetOrg = wrongWallet),
                saved.copy(keyValue = "089999999999"), saved.copy(method = WithdrawPaymentMethod.PIX))) {
                val corrected = row.accountForNameCorrection(unrelated)
                assertEquals(wallet, corrected.targetOrg)
                assertEquals(row.account, corrected.keyValue)
                assertEquals(WithdrawPaymentMethod.INDONESIA_WALLET, corrected.method)
                assertEquals("", corrected.fullName)
            }
        }
    }

    @Test fun brazilCorrectionRetainsFormattedCpfMatching() {
        val row = record("PIX", "BRL").copy(account = "11032341882")
        val saved = PaymentAccount("110.323.418-82", PixKeyType.CPF, "110.323.418-82", "João Silva")
        assertEquals(saved, row.accountForNameCorrection(saved))
        assertEquals(WithdrawPaymentMethod.PIX, row.accountForNameCorrection(null).method)
    }
}

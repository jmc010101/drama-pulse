package com.kineticafeel.shortdrama.ui.screens.withdraw

import org.junit.Assert.*
import org.junit.Test

class BrazilAccountValidationTest {
    @Test fun supportsAccentsCaseAndAllowedSeparators() {
        listOf("João", "  josé da silva  ", "João D’Ávila", "Ana-Maria", "D'Ávila", "J", "Joa\u0303o").forEach {
            assertTrue(it, isValidBrazilPayeeName(it))
        }
    }

    @Test fun rejectsMissingNameInvalidStartsAndInvalidCharacters() {
        listOf("", "   ", "123", "1 Maria", "-Maria", "'Maria", "Maria123", "Maria 🙂", "Maria@example.com", "J. Silva", "João\nSilva").forEach {
            assertFalse(it, isValidBrazilPayeeName(it))
        }
    }

    @Test fun cpfAcceptsFormattingButNotMissingDigitsOrLetters() {
        assertTrue(isValidBrazilCpf("110.323.418-82"))
        assertTrue(isValidBrazilCpf(" 11032341882 "))
        listOf("", "1103234188", "110323418822", "a11032341882").forEach { assertFalse(isValidBrazilCpf(it)) }
    }

    @Test fun legacyPixAccountRemainsStoredForPrefillButNeedsName() {
        val prefs = FakeSharedPreferences()
        val store = PaymentAccountStore(prefs)
        store.bind(PaymentAccount("11032341882", PixKeyType.CPF, "11032341882", ""))
        val restored = PaymentAccountStore(prefs).account.value!!
        assertEquals("11032341882", restored.cpf)
        assertFalse(restored.hasRequiredPayoutDetails)
        store.bind(restored.copy(fullName = " João D’Ávila "))
        val updated = PaymentAccountStore(prefs).account.value!!
        assertEquals("João D’Ávila", updated.fullName)
        assertTrue(updated.hasRequiredPayoutDetails)
    }

    @Test fun onlyFailureStatusWithMatchingReasonTriggersNameCorrection() {
        assertTrue(isPayeeNameMismatch(3, "provider: PAYEE_NAME_DOES_NOT_MATCH; retry"))
        listOf("invalid name", "provider: Invalid Name; retry", "INVALID NAME").forEach {
            assertTrue(isPayeeNameMismatch(3, it))
            listOf(0, 1, 2, 4, 5, 10).forEach { status -> assertFalse(isPayeeNameMismatch(status, it)) }
        }
        assertFalse(isPayeeNameMismatch(3, "INSUFFICIENT_FUNDS"))
        assertFalse(isPayeeNameMismatch(3, "invalid account"))
        assertFalse(isPayeeNameMismatch(3, ""))
        assertFalse(isPayeeNameMismatch(3, null))
        listOf(0, 1, 2, 4, 5, 10).forEach { assertFalse(isPayeeNameMismatch(it, "PAYEE_NAME_DOES_NOT_MATCH")) }
    }
}

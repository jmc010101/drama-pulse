package com.kineticafeel.shortdrama.ui.screens.withdraw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IndonesiaAccountValidationTest {
    @Test fun walletNumberAcceptsNineToFourteenAsciiDigitsAndRemovesSpaces() {
        listOf("081234567", "08123456789012", " 08 123 4567 ").forEach {
            assertTrue(it, isValidIndonesiaWalletNumber(it))
        }
        assertEquals("081234567", normalizeIndonesiaWalletNumber(" 08 123 4567 "))
        listOf("", "08123456", "081234567890123", "+6281234567", "071234567",
            "08\t1234567", "08-1234567", "08１２３４５６７", "08١٢٣٤٥٦٧").forEach {
            assertFalse(it, isValidIndonesiaWalletNumber(it))
        }
    }

    @Test fun payeeNameAcceptsUnicodeLettersAndSupportedPunctuationWithinLengthLimits() {
        listOf("Ayu", "  I. Putu  ", "Sri-Devi D’Ávila", "João D'Ávila", "Se\u0301t",
            "अंजलि देवी", "A".repeat(100)).forEach {
            assertTrue(it, isValidIndonesiaPayeeName(it))
        }
        listOf("", "AB", "A".repeat(101), "Ayu1", "Ayu@", "Ayu\tSari", "Ayu🙂", "...", "\u0301Ayu").forEach {
            assertFalse(it, isValidIndonesiaPayeeName(it))
        }
    }

    @Test fun correctionTreatsFormattingChangesAsTheSameWalletAccount() {
        val number = "081234567"
        val fullName = "José da Silva"

        assertTrue(matchesIndonesiaWalletDetails(number, fullName, number, fullName))
        assertTrue(matchesIndonesiaWalletDetails(" 08 123 4567 ", "  JOSE\u0301   DA SILVA  ", number, fullName))
    }

    @Test fun correctionRecognizesChangedNameOrWalletNumber() {
        val number = "081234567"
        val fullName = "José da Silva"

        assertFalse(matchesIndonesiaWalletDetails(number, "Jose da Silva", number, fullName))
        assertFalse(matchesIndonesiaWalletDetails("081234568", fullName, number, fullName))
        assertFalse(matchesIndonesiaWalletDetails(number, fullName, number, ""))
    }
}

package com.kineticafeel.shortdrama.ui.screens.withdraw

import com.kineticafeel.shortdrama.i18n.AppLanguage
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PayoutErrorCatalogTest {

    private fun catalog(): PayoutErrorCatalog {
        val asset = listOf(
            File("src/main/assets/payout/payout_error_messages.json"),
            File("app/src/main/assets/payout/payout_error_messages.json"),
        ).firstOrNull(File::isFile) ?: error("payout_error_messages.json not found")
        return PayoutErrorCatalog.parse(asset.readText())
    }

    @Test
    fun assetContainsEveryKnownV2ResultCodeAndEveryAppLanguage() {
        val catalog = catalog()
        assertEquals(KNOWN_RESULT_CODES, catalog.supportedResultCodes())

        KNOWN_RESULT_CODES.forEach { code ->
            assertTrue(catalog.hasResultCode(code))
            AppLanguage.entries.forEach { language ->
                assertTrue(catalog.message(language, resultCode = code).isNotBlank())
            }
        }
    }

    @Test
    fun resolvesSpecificMessageAndFallsBackWithoutUsingServerMessage() {
        val catalog = catalog()

        assertEquals(
            "Esta conta de saque já está vinculada a outro usuário e não pode ser usada novamente.",
            catalog.message(AppLanguage.PORTUGUESE_BR, resultCode = 146, httpCode = 200),
        )
        assertEquals(
            "O valor dos anúncios não é suficiente para este saque.",
            catalog.message(AppLanguage.PORTUGUESE_BR, resultCode = 141),
        )
        assertEquals(
            "Too many withdrawal requests. Please try again later.",
            catalog.message(AppLanguage.ENGLISH, httpCode = 429),
        )
        assertEquals(
            "Withdrawal failed. Please try again.",
            catalog.message(AppLanguage.ENGLISH, resultCode = 999),
        )
    }

    @Test
    fun resolvesPayoutDetailsAndUnavailableMethodErrorsWithDedicatedCopy() {
        val catalog = catalog()
        assertEquals(
            "Your payout details are incorrect. Please check and update them, then try again.",
            catalog.message(AppLanguage.ENGLISH, resultCode = 114),
        )
        assertEquals(
            "Metode penerimaan dana ini sementara tidak tersedia. Silakan pilih metode lain atau coba lagi nanti.",
            catalog.message(AppLanguage.INDONESIAN, resultCode = 152),
        )
    }

    private companion object {
        val KNOWN_RESULT_CODES = setOf(
            1, 2, 3, 4, 5, 6,
            100, 101,
            110, 111, 112, 113, 114, 115, 116, 117, 118, 119,
            120, 121, 122, 123, 124, 125, 126, 127, 128, 129,
            130, 131, 132, 133, 134, 135, 136, 137, 138, 139,
            140, 141, 142, 143, 146,
            152,
            160, 161, 162, 163, 164,
            200, 201,
        )
    }
}

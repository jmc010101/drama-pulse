package com.kineticafeel.shortdrama.analytics

import com.kineticafeel.push.PushReportEvents
import com.kineticafeel.shortdrama.i18n.AppLanguage
import com.kineticafeel.shortdrama.pushintegration.normalizePushTrackingValues
import com.kineticafeel.shortdrama.ui.screens.withdraw.IndonesiaTargetOrg
import com.kineticafeel.shortdrama.ui.screens.withdraw.PaymentAccount
import com.kineticafeel.shortdrama.ui.screens.withdraw.PixKeyType
import com.kineticafeel.shortdrama.ui.screens.withdraw.WithdrawPaymentMethod
import org.junit.Assert.*
import org.junit.Test

class RegionalAnalyticsTest {
    @Test
    fun checkInReportsCoinUnitsAndKeepsLegacyUnlockCurrency() {
        val coins = regionalAnalyticsValues("check_in", mapOf("check_in_type" to "coin", "amount" to 750.0), AppLanguage.INDONESIAN)
        val unlock = regionalAnalyticsValues("check_in", mapOf("check_in_type" to "unlock", "amount" to 0.0), AppLanguage.INDONESIAN)
        assertEquals("COIN", coins["amount_currency"])
        assertEquals("USD", unlock["amount_currency"])
    }

    @Test
    fun welcomeGrantReportsCoinsWithTheExistingAmountField() {
        val event = regionalAnalyticsValues("new_user_reward_grant",
            mapOf("amount" to 1710L, "currency" to "COIN"), AppLanguage.ENGLISH)
        assertEquals(1710L, event["amount"])
        assertEquals("COIN", event["amount_currency"])
    }

    @Test
    fun verificationEventUsesOnlyApprovedFieldsAndCurrentMarket() {
        val values = EmailVerificationEvent("verify", "fail", "code", "payout_result_117").values()
        assertEquals(setOf("payment_method", "action", "result", "stage", "error_code"), values.keys)
        assertEquals("tremendous", values["payment_method"])
        val us = regionalAnalyticsValues("payment_email_verification", values, AppLanguage.ENGLISH)
        val cn = regionalAnalyticsValues("payment_email_verification", values, AppLanguage.SIMPLIFIED_CHINESE)
        assertEquals("us", us["app_market"])
        assertEquals("default", cn["app_market"])
        assertFalse(us.containsKey("amount_currency"))
    }

    @Test
    fun withdrawalPaymentMethodsMatchAccountBindingAndHandleMissingWallet() {
        val account = PaymentAccount("private", PixKeyType.CPF, "private", "private")
        WithdrawPaymentMethod.entries.forEach { method ->
            val bound = account.copy(method = method)
            assertEquals(paymentAccountAnalyticsValues(bound, false)["payment_method"], paymentMethodAnalyticsValue(method, bound))
        }
        assertEquals("indonesia_wallet", paymentMethodAnalyticsValue(WithdrawPaymentMethod.INDONESIA_WALLET))
        assertEquals("tremendous", paymentMethodAnalyticsValue(WithdrawPaymentMethod.TREMENDOUS))
    }

    @Test
    fun currentLanguageControlsBusinessMarketWithoutChangingDollarAmounts() {
        val original = mapOf<String, Any>("tier_id" to "tier_01", "tier_amount" to 0.1)
        val cases = listOf(
            Triple(AppLanguage.PORTUGUESE_BR, "br", "BRL"),
            Triple(AppLanguage.INDONESIAN, "id", "IDR"),
            Triple(AppLanguage.ENGLISH, "us", "USD"),
        )
        cases.forEach { (language, market, currency) ->
            val event = regionalAnalyticsValues("withdraw_tier_select", original, language)
            assertEquals(language.tag, event["app_language"])
            assertEquals(market, event["app_market"])
            assertEquals(currency, event["display_currency"])
            assertEquals("USD", event["amount_currency"])
            assertEquals(0.1, event["tier_amount"])
        }
        assertEquals(2, original.size)
    }

    @Test
    fun nonMonetaryEventsHaveNoAmountCurrencyAndUseLatestLanguage() {
        val old = regionalAnalyticsValues("page_show", mapOf("page_name" to "tasks"), AppLanguage.PORTUGUESE_BR)
        val switched = regionalAnalyticsValues("page_show", old, AppLanguage.INDONESIAN)
        assertEquals("id", switched["app_language"])
        assertEquals("id", switched["app_market"])
        assertEquals("IDR", switched["display_currency"])
        assertFalse("amount_currency" in switched)
    }

    @Test
    fun everyExistingMoneyFieldKeepsUsdSemantics() {
        listOf("amount", "tier_amount", "prize_amount", "balance", "balance_after", "ad_revenue_balance").forEach { field ->
            val event = regionalAnalyticsValues("reward_claim", mapOf(field to 0.3), AppLanguage.INDONESIAN)
            assertEquals(0.3, event[field])
            assertEquals("USD", event["amount_currency"])
        }
    }

    @Test
    fun exitScenesPreserveBrazilValuesAndProvideSharedClassification() {
        val scenes = listOf("br_day1_100_unmet", "br_day1_01_unmet", "br_day1_01_met", "br_day2plus_threshold_unmet", "br_day2plus_threshold_met")
        scenes.forEach { scene ->
            val br = regionalAnalyticsValues("exit_intercept_show", mapOf("intercept_scene" to scene), AppLanguage.PORTUGUESE_BR)
            val id = regionalAnalyticsValues("exit_intercept_show", mapOf("intercept_scene" to scene), AppLanguage.INDONESIAN)
            assertEquals(scene, br["intercept_scene"])
            assertEquals(scene.replaceFirst("br_", "special_"), id["intercept_scene"])
            assertNotNull(br["intercept_scene_type"])
            assertEquals(br["intercept_scene_type"], id["intercept_scene_type"])
        }
        val normal = regionalAnalyticsValues("exit_intercept_show", mapOf("intercept_scene" to "non_br_checkin_unclaimed"), AppLanguage.ENGLISH)
        assertEquals("non_br_checkin_unclaimed", normal["intercept_scene"])
        assertEquals("checkin_unclaimed", normal["intercept_scene_type"])
    }

    @Test
    fun pushSendAndClickUseNotificationLanguageEvenAfterAppLanguageChanges() {
        listOf(PushReportEvents.SEND, PushReportEvents.CLICK, PushReportEvents.INTERCEPT).forEach { eventName ->
            val idCopy = normalizePushTrackingValues(eventName, mapOf("copy_variant" to "br_high_balance", "push_language" to "id-ID"))
            val idNotification = regionalAnalyticsValues(eventName, idCopy, AppLanguage.PORTUGUESE_BR)
            assertEquals("br", idNotification["app_market"])
            assertEquals("id-ID", idNotification["push_language"])
            assertEquals("id", idNotification["push_market"])
            assertEquals("special_withdraw", idNotification["copy_variant"])

            val brCopy = normalizePushTrackingValues(eventName, mapOf("copy_variant" to "br_high_balance", "push_language" to "pt-BR"))
            val brNotification = regionalAnalyticsValues(eventName, brCopy, AppLanguage.INDONESIAN)
            assertEquals("br", brNotification["push_market"])
            assertEquals("brazil_special", brNotification["copy_variant"])
        }
    }

    @Test
    fun olderPushWithoutLanguageUsesCurrentMarketAndDefaultCopyIsUnchanged() {
        val old = regionalAnalyticsValues(PushReportEvents.CLICK, mapOf("copy_variant" to "brazil_special"), AppLanguage.INDONESIAN)
        assertEquals("special_withdraw", old["copy_variant"])
        assertFalse("push_market" in old)
        val normal = regionalAnalyticsValues(PushReportEvents.SEND, mapOf("copy_variant" to "default"), AppLanguage.INDONESIAN)
        assertEquals("default", normal["copy_variant"])
    }

    @Test
    fun accountBindingPreservesLegacyKeysAndOnlyReportsPaymentType() {
        val account = PaymentAccount("secret-cpf", PixKeyType.CPF, "secret-number", "secret-name")
        assertEquals(mapOf("key_type" to "cpf", "payment_method" to "pix", "is_edit" to false), paymentAccountAnalyticsValues(account, false))
        val email = paymentAccountAnalyticsValues(account.copy(method = WithdrawPaymentMethod.TREMENDOUS), true)
        assertEquals("tremendous", email["payment_method"])
        assertEquals("tremendous", email["key_type"])
        listOf(IndonesiaTargetOrg.DANA to "dana", IndonesiaTargetOrg.OVO to "ovo", IndonesiaTargetOrg.SHOPEEPAY to "shopeepay").forEach { (wallet, name) ->
            assertEquals(mapOf("key_type" to name, "payment_method" to name, "is_edit" to true),
                paymentAccountAnalyticsValues(account.copy(method = WithdrawPaymentMethod.INDONESIA_WALLET, targetOrg = wallet), true))
        }
    }
}

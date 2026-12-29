package com.kineticafeel.push

import org.junit.Assert.*
import org.junit.Test

class CashOutMarketingPushControllerTest {
    private val defaultData = CashOutMarketingData(true, true, "zh-HK", "R$516", "R$1.548")
    private fun request(paidOnly: Boolean = true) = PushEvaluationRequest(
        PushTriggerSource.FCM, 1000L, PushRuleValues(mapOf("paidOnly" to paidOnly)), listOf("first", "second"),
    )

    @Test fun successfulDisplayAdvancesAcrossRecreationWhileEvaluationDoesNot() {
        var saved: String? = null
        fun controller() = CashOutMarketingPushController(
            { defaultData }, CashOutMarketingSequence({ saved }, { saved = it }),
        )
        val first = (controller().evaluate(request()) as PushCandidateResult.Eligible).candidate
        assertEquals("first", first.variant)
        assertNull(saved)
        assertEquals(first, (controller().evaluate(request()) as PushCandidateResult.Eligible).candidate)
        assertEquals("zh-HK", first.localeTag)
        assertEquals(mapOf("amount1" to "R$516", "amount2" to "R$1.548"), first.arguments)
        controller().onShown(first)
        val second = (controller().evaluate(request()) as PushCandidateResult.Eligible).candidate
        assertEquals("second", second.variant)
        controller().onShown(second)
        assertEquals("first", (controller().evaluate(request()) as PushCandidateResult.Eligible).candidate.variant)
    }

    @Test fun businessGatesRejectWithoutAdvancingAndNaturalRequiresExplicitOptIn() {
        var data = defaultData
        var saved: String? = null
        val controller = CashOutMarketingPushController({ data }, CashOutMarketingSequence({ saved }, { saved = it }))
        for ((value, reason) in listOf(
            defaultData.copy(moneyEnabled = false) to "money_feature_disabled",
            defaultData.copy(paid = false) to "cash_out_marketing_paid_only",
            defaultData.copy(firstAmount = null) to "cash_out_marketing_regular_tiers_missing",
            defaultData.copy(secondAmount = "") to "cash_out_marketing_regular_tiers_missing",
        )) {
            data = value
            assertEquals(PushCandidateResult.Ineligible(reason), controller.evaluate(request()))
            assertNull(saved)
        }
        data = defaultData.copy(paid = false)
        assertTrue(controller.evaluate(request(paidOnly = false)) is PushCandidateResult.Eligible)
    }

    @Test fun emptyPoolRejectsAndRemovedLastMessageRestartsAtFirst() {
        var saved: String? = "removed"
        val controller = CashOutMarketingPushController({ defaultData }, CashOutMarketingSequence({ saved }, { saved = it }))
        assertEquals(PushCandidateResult.Ineligible("content_missing"), controller.evaluate(request().copy(variantIds = emptyList())))
        assertEquals("removed", saved)
        assertEquals("first", (controller.evaluate(request()) as PushCandidateResult.Eligible).candidate.variant)
    }
}

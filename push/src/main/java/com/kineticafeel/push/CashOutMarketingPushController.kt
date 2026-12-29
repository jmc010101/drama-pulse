package com.kineticafeel.push

import android.content.Context

/** Host-owned data only; the push module owns eligibility, copy selection and delivery progress. */
data class CashOutMarketingData(
    val moneyEnabled: Boolean,
    val paid: Boolean,
    val localeTag: String,
    val firstAmount: String?,
    val secondAmount: String?,
)

fun interface CashOutMarketingDataProvider {
    fun snapshot(): CashOutMarketingData
}

/** Marketing copy intentionally does not match actual wallet/order/task/date state. */
internal class CashOutMarketingPushController(
    private val dataProvider: CashOutMarketingDataProvider,
    private val sequence: CashOutMarketingSequence,
) {
    constructor(context: Context, dataProvider: CashOutMarketingDataProvider) : this(
        dataProvider, persistentSequence(context),
    )

    fun evaluate(request: PushEvaluationRequest): PushCandidateResult {
        val data = dataProvider.snapshot()
        if (!data.moneyEnabled) return PushCandidateResult.Ineligible("money_feature_disabled")
        if (request.rules.boolean("paidOnly", true) && !data.paid) {
            return PushCandidateResult.Ineligible("cash_out_marketing_paid_only")
        }
        val variant = sequence.next(request.variantIds) ?: return PushCandidateResult.Ineligible("content_missing")
        if (data.firstAmount.isNullOrBlank() || data.secondAmount.isNullOrBlank()) {
            return PushCandidateResult.Ineligible("cash_out_marketing_regular_tiers_missing")
        }
        return PushCandidateResult.Eligible(PushCandidate(
            variant = variant,
            arguments = mapOf("amount1" to data.firstAmount, "amount2" to data.secondAmount),
            localeTag = data.localeTag,
        ))
    }

    fun onShown(candidate: PushCandidate) = sequence.onShown(candidate.variant)
}

private fun persistentSequence(context: Context): CashOutMarketingSequence {
    val prefs = context.getSharedPreferences("cash_out_marketing_sequence", Context.MODE_PRIVATE)
    return CashOutMarketingSequence(
        readLastShown = { prefs.getString("last_shown_id", null) },
        writeLastShown = { id ->
            // FCM can be the process's final callback. Persist before returning.
            check(prefs.edit().putString("last_shown_id", id).commit()) { "Cannot persist marketing push sequence" }
        },
    )
}

internal class CashOutMarketingSequence(
    private val readLastShown: () -> String?,
    private val writeLastShown: (String) -> Unit,
) {
    fun next(ids: List<String>): String? {
        if (ids.isEmpty()) return null
        return ids[(ids.indexOf(readLastShown()) + 1) % ids.size]
    }

    fun onShown(id: String) = writeLastShown(id)
}

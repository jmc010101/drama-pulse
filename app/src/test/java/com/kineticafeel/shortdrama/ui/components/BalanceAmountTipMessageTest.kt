package com.kineticafeel.shortdrama.ui.components

import java.util.Locale
import org.junit.Assert.*
import org.junit.Test

class BalanceAmountTipMessageTest {
    private fun message(balance: Double?, target: Double = 300.0) = balanceAmountTipMessage(
        balance, target, { String.format(Locale.US, "$%.2f", it) },
        goalMessage = { "提现目标：$it" },
        needMessage = { need, goal -> "还差 $need，目标 $goal" },
        readyMessage = { "可以提现" },
    )

    @Test fun zeroAndRoundedEqualAmountsUseASingleHighlightedGoal() {
        for (balance in listOf(0.0, 0.001)) {
            val result = message(balance)!!
            assertEquals("提现目标：$300.00", result.text)
            val highlight = result.spanStyles.single()
            assertEquals("$300.00", result.text.substring(highlight.start, highlight.end))
        }
    }

    @Test fun positiveBalanceUsesRemainingAmountAndCompletedBalanceUsesReadyCopy() {
        val result = message(280.0)!!
        assertEquals("还差 $20.00，目标 $300.00", result.text)
        assertEquals(listOf("$20.00", "$300.00"), result.spanStyles.map {
            result.text.substring(it.start, it.end)
        })
        assertEquals("可以提现", message(300.0)?.text)
        assertEquals("可以提现", message(320.0)?.text)
    }

    @Test fun unknownOrInvalidAmountsAreNotTreatedAsZero() {
        for (balance in listOf(null, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) assertNull(message(balance))
        for (target in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) assertNull(message(0.0, target))
    }
}

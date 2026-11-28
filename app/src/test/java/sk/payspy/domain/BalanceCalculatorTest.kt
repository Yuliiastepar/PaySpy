package sk.payspy.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class BalanceCalculatorTest {
    @Test fun `balance formula`() {
        val f = CardFlows(incomeMinor = 5000, expenseMinor = 1240, transferOutMinor = 2000, transferInMinor = 300,
            rowsWithoutRate = 0, convertedRows = 0)
        assertEquals(10_000L + 5000 - 1240 - 2000 + 300, BalanceCalculator.balance(10_000, f))
    }

    @Test fun `balance may be negative`() {
        assertEquals(-500L, BalanceCalculator.balance(0, CardFlows(0, 500, 0, 0, 0, 0)))
    }

    @Test fun `adjustment is added with its sign`() {
        val base = CardFlows(5000, 1240, 2000, 300, 0, 0)
        val plain = BalanceCalculator.balance(10_000, base)
        assertEquals(plain - 1000, BalanceCalculator.balance(10_000, base.copy(adjustmentMinor = -1000)))
        assertEquals(plain + 1235, BalanceCalculator.balance(10_000, base.copy(adjustmentMinor = 1235)))
        assertEquals(plain, BalanceCalculator.balance(10_000, base.copy(provisionalRows = 3)))
    }
}

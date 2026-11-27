package sk.payspy.ui

import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import sk.payspy.domain.BalanceSign
import sk.payspy.domain.Currency
import sk.payspy.domain.MoneyFormatter
import sk.payspy.domain.MonthReport
import sk.payspy.ui.components.pieSliceAt
import sk.payspy.ui.report.avgDailyLabel

class ReportScreenLogicTest {
    private fun report(approximate: Boolean, base: Currency = Currency.EUR) = MonthReport(
        month = YearMonth.of(2026, 9), base = base,
        incomeMinor = 45_050, expenseMinor = 18_600, balanceMinor = 26_450, sign = BalanceSign.POSITIVE,
        slices = emptyList(), largest = null, avgDailyExpenseMinor = 744,
        excludedWithoutRate = 0, approximate = approximate,
    )

    @Test fun `daily average carries the approximate marker when the report is approximate`() {
        assertEquals("~" + MoneyFormatter.format(744, Currency.EUR), avgDailyLabel(report(approximate = true)))
        assertEquals("~" + MoneyFormatter.format(744, Currency.UAH), avgDailyLabel(report(approximate = true, base = Currency.UAH)))
    }

    @Test fun `daily average has no marker when the report is exact`() {
        assertEquals(MoneyFormatter.format(744, Currency.EUR), avgDailyLabel(report(approximate = false)))
    }

    @Test fun `pie tap inside the circle picks the slice by angle`() {
        val amounts = listOf(300L, 100L) // slice 0: 0..270°, slice 1: 270..360°
        assertEquals(0, pieSliceAt(dx = 10f, dy = -50f, radius = 80f, amounts = amounts)) // just right of 12 o'clock
        assertEquals(0, pieSliceAt(dx = 0f, dy = 50f, radius = 80f, amounts = amounts))   // 6 o'clock, 180°
        assertEquals(1, pieSliceAt(dx = -50f, dy = -10f, radius = 80f, amounts = amounts)) // ~281°
    }

    @Test fun `pie tap outside the circle selects nothing`() {
        val amounts = listOf(300L, 100L)
        assertNull(pieSliceAt(dx = 70f, dy = -70f, radius = 80f, amounts = amounts)) // corner of the square, ~99 from centre
        assertNull(pieSliceAt(dx = 0f, dy = -81f, radius = 80f, amounts = amounts))
    }

    @Test fun `pie with no positive amounts selects nothing`() {
        assertNull(pieSliceAt(dx = 0f, dy = -10f, radius = 80f, amounts = listOf(0L, 0L)))
    }
}

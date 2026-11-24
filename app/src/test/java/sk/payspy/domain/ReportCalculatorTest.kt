package sk.payspy.domain

import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReportCalculatorTest {
    private val sep = YearMonth.of(2026, 9)

    private fun build(month: YearMonth, today: LocalDate, income: Long, expense: Long,
                      sums: List<Triple<Long, String, Long>> = emptyList()) =
        ReportCalculator.build(month, today, Currency.EUR, income, expense, sums, 0, false)

    @Test fun `F6-09 daysForAverage past month is its length`() {
        assertEquals(30, ReportCalculator.daysForAverage(sep, LocalDate.of(2026, 10, 25)))
        assertEquals(29, ReportCalculator.daysForAverage(YearMonth.of(2028, 2), LocalDate.of(2030, 1, 1)))
    }

    @Test fun `F6-09 daysForAverage current month is today's day`() {
        assertEquals(25, ReportCalculator.daysForAverage(YearMonth.of(2026, 10), LocalDate.of(2026, 10, 25)))
        assertEquals(1, ReportCalculator.daysForAverage(YearMonth.of(2026, 10), LocalDate.of(2026, 10, 1)))
    }

    @Test fun `F6-04 daysForAverage future month is zero and average is zero`() {
        val nov = YearMonth.of(2026, 11)
        assertEquals(0, ReportCalculator.daysForAverage(nov, LocalDate.of(2026, 10, 25)))
        val r = build(nov, LocalDate.of(2026, 10, 25), 0, 0)
        assertEquals(0L, r.avgDailyExpenseMinor)
        assertEquals(0L, r.balanceMinor)
        assertNull(r.largest)
    }

    @Test fun `F6-09 average past month 186,00 over 30 days is 6,20`() {
        assertEquals(620L, build(sep, LocalDate.of(2026, 10, 25), 45_050, 18_600).avgDailyExpenseMinor)
    }

    @Test fun `F6-09 average current month 175,00 over 25 days is 7,00`() {
        val r = build(YearMonth.of(2026, 10), LocalDate.of(2026, 10, 25), 0, 17_500)
        assertEquals(700L, r.avgDailyExpenseMinor)
    }

    @Test fun `F6-10 percent rounds half up and slices are sorted`() {
        val r = build(sep, LocalDate.of(2026, 10, 25), 0, 18_600, listOf(
            Triple(1L, "Potraviny", 2_100), Triple(2L, "Bývanie a účty", 12_000), Triple(3L, "Doprava", 4_500),
        ))
        assertEquals(listOf("Bývanie a účty", "Doprava", "Potraviny"), r.slices.map { it.name })
        assertEquals(65, r.largest!!.percent)          // 64,516 -> 65
        assertEquals(24, r.slices[1].percent)          // 24,19
        assertEquals(11, r.slices[2].percent)          // 11,29
    }

    @Test fun `F6-10 percent exactly half rounds up and ties sort by name`() {
        val r = build(sep, LocalDate.of(2026, 10, 25), 0, 200, listOf(Triple(1L, "B", 1), Triple(2L, "A", 199), Triple(3L, "C", 0)))
        assertEquals(listOf("A", "B"), r.slices.map { it.name })   // zero-sum slice dropped
        assertEquals(1, r.slices[1].percent)                        // 0,5 -> 1
    }

    @Test fun `F6-01 F6-02 F6-03 sign`() {
        val t = LocalDate.of(2026, 10, 25)
        assertEquals(BalanceSign.POSITIVE, build(sep, t, 45_050, 18_600).sign)
        assertEquals(26_450L, build(sep, t, 45_050, 18_600).balanceMinor)
        assertEquals(BalanceSign.NEGATIVE, build(sep, t, 45_050, 68_600).sign)
        assertEquals(-23_550L, build(sep, t, 45_050, 68_600).balanceMinor)
        assertEquals(BalanceSign.ZERO, build(sep, t, 10_000, 10_000).sign)
    }
}

package sk.payspy.domain

import java.time.LocalDate
import java.time.YearMonth

enum class BalanceSign { POSITIVE, NEGATIVE, ZERO }

data class CategorySlice(val categoryId: Long, val name: String, val amountMinor: Long, val percent: Int)

data class MonthReport(
    val month: YearMonth, val base: Currency,
    val incomeMinor: Long, val expenseMinor: Long, val balanceMinor: Long, val sign: BalanceSign,
    val slices: List<CategorySlice>,
    val largest: CategorySlice?,
    val avgDailyExpenseMinor: Long,
    val excludedWithoutRate: Int,
    val approximate: Boolean,
)

object ReportCalculator {
    /** Past month: its length; current month: today's day of month (inclusive); future month: 0. */
    fun daysForAverage(month: YearMonth, today: LocalDate): Int {
        val current = YearMonth.from(today)
        return when {
            month < current -> month.lengthOfMonth()
            month == current -> today.dayOfMonth
            else -> 0
        }
    }

    fun build(
        month: YearMonth, today: LocalDate, base: Currency, incomeMinor: Long, expenseMinor: Long,
        categorySums: List<Triple<Long, String, Long>>, excludedWithoutRate: Int, approximate: Boolean,
    ): MonthReport {
        val balance = incomeMinor - expenseMinor
        val sign = when {
            balance > 0 -> BalanceSign.POSITIVE
            balance < 0 -> BalanceSign.NEGATIVE
            else -> BalanceSign.ZERO
        }
        val slices = categorySums
            .filter { it.third > 0 }
            .sortedWith(compareByDescending<Triple<Long, String, Long>> { it.third }.thenBy { it.second })
            .map { (id, name, amount) ->
                val percent = if (expenseMinor > 0) MoneyMath.divHalfUp(Math.multiplyExact(amount, 100L), expenseMinor).toInt() else 0
                CategorySlice(id, name, amount, percent)
            }
        val days = daysForAverage(month, today)
        val avg = if (days == 0) 0L else MoneyMath.divHalfUp(expenseMinor, days.toLong())
        return MonthReport(
            month, base, incomeMinor, expenseMinor, balance, sign, slices, slices.firstOrNull(), avg,
            excludedWithoutRate, approximate,
        )
    }
}

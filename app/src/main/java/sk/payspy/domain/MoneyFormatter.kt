package sk.payspy.domain

import java.math.BigInteger

object MoneyFormatter {
    private const val NBSP = ' '
    private const val MINUS = '−'

    /** 1240,EUR -> "12,40 €"; 100000,UAH -> "1 000,00 UAH" (U+00A0 separators, decimal comma). */
    fun format(minor: Long, currency: Currency, signed: Boolean = false): String {
        val abs = BigInteger.valueOf(minor).abs()
        val (whole, frac) = abs.divideAndRemainder(BigInteger.valueOf(100))
        val sign = when {
            minor < 0 -> MINUS.toString()
            minor > 0 && signed -> "+"
            else -> ""
        }
        val symbol = if (currency == Currency.EUR) "€" else "UAH"
        return "$sign${group(whole.toString())},${frac.toString().padStart(2, '0')} $symbol"
    }

    /** 500000 -> "50,0000" */
    fun formatRate(rateX10000: Long): String {
        val abs = BigInteger.valueOf(rateX10000).abs()
        val (whole, frac) = abs.divideAndRemainder(BigInteger.valueOf(10_000))
        val sign = if (rateX10000 < 0) MINUS.toString() else ""
        return "$sign$whole,${frac.toString().padStart(4, '0')}"
    }

    private fun group(digits: String): String {
        val sb = StringBuilder()
        digits.forEachIndexed { i, c ->
            if (i > 0 && (digits.length - i) % 3 == 0) sb.append(NBSP)
            sb.append(c)
        }
        return sb.toString()
    }
}

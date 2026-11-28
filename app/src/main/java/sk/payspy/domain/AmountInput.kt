package sk.payspy.domain

import java.math.BigDecimal

object AmountInput {
    private val FORMAT = Regex("""\d+(?:[.,]\d{1,2})?""")

    /** "12,40" "12.40" "1 000,00" "1000" -> minor units. Null if empty, negative, >2 decimals or not a number. */
    fun parse(input: String): Long? {
        // Remove regular space, NBSP (U+00A0), NNBSP (U+202F) and other whitespace.
        val s = input.filterNot { it.isWhitespace() || it == ' ' || it == ' ' }
        if (!FORMAT.matches(s)) return null
        return try {
            BigDecimal(s.replace(',', '.')).movePointRight(2).longValueExact()
        } catch (e: ArithmeticException) {
            null
        }
    }

    /**
     * Design 1.4 (6.9): like [parse], but an optional leading "-" or "−" (U+2212) is allowed, so a real
     * balance may be negative. "-50,00" -> -5000; "-0,00" -> 0; "--5", "5-", "-" -> null.
     */
    fun parseSigned(input: String): Long? {
        val t = input.trim()
        val negative = t.startsWith("-") || t.startsWith("\u2212")
        val magnitude = parse(if (negative) t.substring(1) else t) ?: return null
        return if (negative) -magnitude else magnitude
    }
}

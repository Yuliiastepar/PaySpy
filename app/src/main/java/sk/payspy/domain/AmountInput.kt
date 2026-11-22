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
}

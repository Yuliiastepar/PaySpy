package sk.payspy.domain

import java.math.BigDecimal

sealed interface ParseResult {
    data class Parsed(val amountMinor: Long, val currency: Currency, val merchant: String) : ParseResult
    data object Unrecognized : ParseResult
}

/**
 * Provisional parser (design 6.3, D4). All regexes live in this object so that stage E1
 * (real samples) can adjust them without touching other code.
 */
object NotificationParser {
    // Space, NBSP (U+00A0), narrow NBSP (U+202F) as thousands separators.
    private const val SP = "[ \\u00A0\\u202F]"

    // Number: grouped by spaces ("1 234,56") or plain with optional ,ddd / .ddd groups ("1.234,56", "12.40").
    private const val NUM =
        "(?:\\d{1,3}(?:$SP\\d{3})+(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d{3})*(?:[.,]\\d{1,2})?)"

    // Currency token. Letter tokens must not be part of a longer word.
    private const val TOKEN = "(?:€|₴|(?<!\\p{L})(?:EUR|UAH|грн\\.?)(?!\\p{L}))"

    // One alternation, so the leftmost amount in the text wins, in either order.
    private val AMOUNT = Regex(
        "(?:(?<![\\d.,])(?<pre>$TOKEN)\\s?(?<n1>$NUM)(?![\\d])|(?<![\\d.,])(?<n2>$NUM)(?![\\d])[\\s\\u00A0\\u202F]?(?<suf>$TOKEN))",
        setOf(RegexOption.IGNORE_CASE),
    )

    fun parse(title: String?, text: String?): ParseResult = try {
        doParse(title, text)
    } catch (e: Exception) {
        ParseResult.Unrecognized
    }

    private fun doParse(title: String?, text: String?): ParseResult {
        if (text.isNullOrBlank()) return ParseResult.Unrecognized
        val m = AMOUNT.find(text) ?: return ParseResult.Unrecognized
        val token = m.groups["pre"]?.value ?: m.groups["suf"]?.value ?: return ParseResult.Unrecognized
        val number = m.groups["n1"]?.value ?: m.groups["n2"]?.value ?: return ParseResult.Unrecognized
        val currency = currencyOf(token) ?: return ParseResult.Unrecognized
        val minor = toMinor(number)
        val merchant = title?.trim()
        if (merchant.isNullOrEmpty()) return ParseResult.Unrecognized
        return ParseResult.Parsed(minor, currency, merchant)
    }

    private fun currencyOf(token: String): Currency? = when (token.lowercase()) {
        "€", "eur" -> Currency.EUR
        "₴", "uah", "грн", "грн." -> Currency.UAH
        else -> null
    }

    private fun toMinor(raw: String): Long {
        val s = raw.filter { it != ' ' && it != ' ' && it != ' ' }
        val lastDot = s.lastIndexOf('.')
        val lastComma = s.lastIndexOf(',')
        val decimalAt = when {
            lastDot >= 0 && lastComma >= 0 -> maxOf(lastDot, lastComma)
            else -> {
                val last = maxOf(lastDot, lastComma)
                if (last >= 0 && s.length - last - 1 in 1..2) last else -1
            }
        }
        val normalised = if (decimalAt < 0) {
            s.filter { it.isDigit() }
        } else {
            s.substring(0, decimalAt).filter { it.isDigit() } + "." + s.substring(decimalAt + 1)
        }
        // Throws ArithmeticException on more than 2 decimals -> caught in parse().
        return BigDecimal(normalised).setScale(2).movePointRight(2).longValueExact()
    }
}

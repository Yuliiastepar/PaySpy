package sk.payspy.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class NotificationParserTest {
    private fun p(title: String?, text: String?) = NotificationParser.parse(title, text)
    private fun parsed(a: Long, c: Currency, m: String) = ParseResult.Parsed(a, c, m)

    @Test fun `F1-06 a empty text`() {
        assertEquals(ParseResult.Unrecognized, p("Tesco", ""))
        assertEquals(ParseResult.Unrecognized, p("Tesco", "   "))
        assertEquals(ParseResult.Unrecognized, p("Tesco", null))
        assertEquals(ParseResult.Unrecognized, p(null, null))
    }

    @Test fun `F1-06 b no number`() = assertEquals(ParseResult.Unrecognized, p("Tesco", "Platba €"))
    @Test fun `F1-06 c number without currency`() = assertEquals(ParseResult.Unrecognized, p("Tesco", "12,40"))
    @Test fun `F1-06 d 12,40 XYZ`() {
        assertEquals(ParseResult.Unrecognized, p("Tesco", "12,40 XYZ"))
        assertEquals(ParseResult.Unrecognized, p("Tesco", "12,40 USD"))
        assertEquals(ParseResult.Unrecognized, p("Tesco", "12,40 EURO"))
    }

    @Test fun blankTitle() {
        assertEquals(ParseResult.Unrecognized, p(null, "12,40 €"))
        assertEquals(ParseResult.Unrecognized, p("  ", "12,40 €"))
    }

    @Test fun merchantTrimmed() = assertEquals(parsed(1240, Currency.EUR, "Tesco"), p("  Tesco ", "12,40 €"))

    @Test fun formatsAndTokens() {
        assertEquals(parsed(1240, Currency.EUR, "M"), p("M", "12,40 € · Visa •••• 0000"))
        assertEquals(parsed(1240, Currency.EUR, "M"), p("M", "€12.40"))
        assertEquals(parsed(123456, Currency.EUR, "M"), p("M", "1 234,56 €"))
        assertEquals(parsed(100000, Currency.UAH, "M"), p("M", "1 000,00 ₴"))
        assertEquals(parsed(100000, Currency.UAH, "M"), p("M", "1 000,00 ₴"))
        assertEquals(parsed(100000, Currency.UAH, "M"), p("M", "1 000,00 ₴"))
        assertEquals(parsed(25000, Currency.UAH, "M"), p("M", "250,00 грн"))
        assertEquals(parsed(25000, Currency.UAH, "M"), p("M", "250,00 грн."))
        assertEquals(parsed(9990, Currency.UAH, "M"), p("M", "UAH 99.90"))
        assertEquals(parsed(9990, Currency.UAH, "M"), p("M", "uah99.90"))
        assertEquals(parsed(1240, Currency.EUR, "M"), p("M", "12,40 eur"))
    }

    @Test fun `suffix currency after NBSP or narrow NBSP`() {
        assertEquals(parsed(1240, Currency.EUR, "M"), p("M", "12,40\u00A0€"))
        assertEquals(parsed(1240, Currency.EUR, "M"), p("M", "12,40\u202F€"))
        assertEquals(parsed(123456, Currency.EUR, "M"), p("M", "1\u00A0234,56\u00A0€"))
        assertEquals(parsed(25000, Currency.UAH, "M"), p("M", "250,00\u00A0грн"))
    }

    @Test fun separatorRules() {
        assertEquals(parsed(123456, Currency.EUR, "M"), p("M", "1.234,56 €"))
        assertEquals(parsed(123456, Currency.EUR, "M"), p("M", "1,234.56 €"))
        assertEquals(parsed(123400, Currency.EUR, "M"), p("M", "1.234 €"))
        assertEquals(parsed(123400, Currency.EUR, "M"), p("M", "1,234 €"))
        assertEquals(parsed(1250, Currency.EUR, "M"), p("M", "12,5 €"))
        assertEquals(parsed(1200, Currency.EUR, "M"), p("M", "12 €"))
        assertEquals(parsed(123456700, Currency.EUR, "M"), p("M", "1,234,567 €"))
    }

    @Test fun firstAmountWins() {
        assertEquals(parsed(1240, Currency.EUR, "M"), p("M", "Visa •••• 0000 · 12,40 € z 20,00 ₴"))
    }

    @Test fun neverThrowsOnGarbage() {
        val rnd = Random(42)
        val alphabet = "0123456789 ,.€₴грнEURUAHabc·•  -+\n"
        repeat(5000) {
            val s = String(CharArray(rnd.nextInt(0, 40)) { alphabet[rnd.nextInt(alphabet.length)] })
            p(s, s)
        }
        p("M", "9".repeat(5000) + " €")
        p("M", "99999999999999999999,99 €")
    }
}

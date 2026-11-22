package sk.payspy.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class MoneyFormatterTest {
    @Test fun eur() = assertEquals("12,40 €", MoneyFormatter.format(1240, Currency.EUR))
    @Test fun uahGrouped() = assertEquals("1 000,00 UAH", MoneyFormatter.format(100000, Currency.UAH))
    @Test fun signedPositive() = assertEquals("+264,50 €", MoneyFormatter.format(26450, Currency.EUR, signed = true))
    @Test fun signedNegative() = assertEquals("−235,50 €", MoneyFormatter.format(-23550, Currency.EUR, signed = true))
    @Test fun signedZero() = assertEquals("0,00 €", MoneyFormatter.format(0, Currency.EUR, signed = true))
    @Test fun unsignedZero() = assertEquals("0,00 €", MoneyFormatter.format(0, Currency.EUR))
    @Test fun unsignedNegativeStillHasMinus() = assertEquals("−5,00 €", MoneyFormatter.format(-500, Currency.EUR))
    @Test fun smallAmountPadded() = assertEquals("0,05 €", MoneyFormatter.format(5, Currency.EUR))
    @Test fun millions() = assertEquals("1 234 567,89 €", MoneyFormatter.format(123456789, Currency.EUR))
    @Test fun extremes() = assertEquals(
        "−92 233 720 368 547 758,08 €",
        MoneyFormatter.format(Long.MIN_VALUE, Currency.EUR),
    )
    @Test fun rate() = assertEquals("50,0000", MoneyFormatter.formatRate(500000))
    @Test fun rateFraction() = assertEquals("48,5000", MoneyFormatter.formatRate(485000))
    @Test fun rateSmallFraction() = assertEquals("48,0012", MoneyFormatter.formatRate(480012))
}

package sk.payspy.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AmountInputTest {
    @Test fun validComma() = assertEquals(1240L, AmountInput.parse("12,40"))
    @Test fun validDot() = assertEquals(1240L, AmountInput.parse("12.40"))
    @Test fun validGroupedSpace() = assertEquals(100000L, AmountInput.parse("1 000,00"))
    @Test fun validGroupedNbsp() = assertEquals(100000L, AmountInput.parse("1 000,00"))
    @Test fun validWhole() = assertEquals(100000L, AmountInput.parse("1000"))
    @Test fun validSmallest() = assertEquals(1L, AmountInput.parse("0,01"))
    @Test fun validOneDecimal() = assertEquals(1250L, AmountInput.parse("12,5"))

    @Test fun invalidEmpty() = assertNull(AmountInput.parse(""))
    @Test fun invalidBlank() = assertNull(AmountInput.parse("  "))
    @Test fun invalidNegative() = assertNull(AmountInput.parse("-5"))
    @Test fun invalidThreeDecimals() = assertNull(AmountInput.parse("1,234"))
    @Test fun invalidText() = assertNull(AmountInput.parse("abc"))
    @Test fun invalidTrailingSeparator() = assertNull(AmountInput.parse("12,"))
    @Test fun invalidTwoSeparators() = assertNull(AmountInput.parse("1,2,3"))
    @Test fun invalidOverflow() = assertNull(AmountInput.parse("99999999999999999999"))

    // design 1.4: parseSigned
    @Test fun signedMinus() = assertEquals(-5000L, AmountInput.parseSigned("-50,00"))
    @Test fun signedUnicodeMinus() = assertEquals(-5000L, AmountInput.parseSigned("\u221250,00"))
    @Test fun signedPlainPositive() = assertEquals(1240L, AmountInput.parseSigned("12,40"))
    @Test fun signedZero() = assertEquals(0L, AmountInput.parseSigned("0"))
    @Test fun signedMinusZero() = assertEquals(0L, AmountInput.parseSigned("-0,00"))
    @Test fun signedGrouped() = assertEquals(-100000L, AmountInput.parseSigned("-1 000,00"))
    @Test fun signedDoubleMinus() = assertNull(AmountInput.parseSigned("--5"))
    @Test fun signedTrailingMinus() = assertNull(AmountInput.parseSigned("5-"))
    @Test fun signedLoneMinus() = assertNull(AmountInput.parseSigned("-"))
    @Test fun signedEmpty() = assertNull(AmountInput.parseSigned(""))
    @Test fun signedThreeDecimals() = assertNull(AmountInput.parseSigned("-1,234"))
    @Test fun `F10-05 parse still rejects a minus`() = assertNull(AmountInput.parse("-50,00"))
}

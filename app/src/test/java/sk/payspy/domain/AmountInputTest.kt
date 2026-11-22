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
}

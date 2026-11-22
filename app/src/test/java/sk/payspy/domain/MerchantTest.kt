package sk.payspy.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class MerchantTest {
    @Test fun trimsAndLowercases() = assertEquals("tesco", merchantKey("  TESCO "))
    @Test fun keepsInnerWhitespace() = assertEquals("a  b", merchantKey("A  B"))
    @Test fun lowercasesDiacritics() = assertEquals("čaj", merchantKey("ČAJ"))
}

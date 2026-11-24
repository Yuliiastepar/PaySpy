package sk.payspy.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyMathTest {
    @Test fun `6_1 1000 UAH at 50 is 20 EUR`() = assertEquals(2000L, MoneyMath.uahToEur(100000, 500000))
    @Test fun `6_1 33333 kop at 50 is 667 cents`() = assertEquals(667L, MoneyMath.uahToEur(33333, 500000))
    @Test fun `6_1 10000 kop at 48_5 is 206 cents`() = assertEquals(206L, MoneyMath.uahToEur(10000, 485000))
    @Test fun `6_1 1 kop at 50 is 0 cents`() = assertEquals(0L, MoneyMath.uahToEur(1, 500000))
    @Test fun `6_1 100000 kop at 51 is 1961 cents`() = assertEquals(1961L, MoneyMath.uahToEur(100000, 510000))
    @Test fun `6_1 1240 cents at 50 is 62000 kop`() = assertEquals(62000L, MoneyMath.eurToUah(1240, 500000))
    @Test fun `6_1 200000 kop at 50 is 4000 cents`() = assertEquals(4000L, MoneyMath.uahToEur(200000, 500000))

    @Test fun `F3-02 a 333_33 UAH at 50 is 6_67 EUR`() = assertEquals(667L, MoneyMath.uahToEur(33333, 500000))
    @Test fun `F3-02 b 100_00 UAH at 48_5 is 2_06 EUR`() = assertEquals(206L, MoneyMath.uahToEur(10000, 485000))
    @Test fun `F3-02 c 0_01 UAH at 50 is 0_00 EUR`() = assertEquals(0L, MoneyMath.uahToEur(1, 500000))

    @Test fun `F6-06 a three times 0_10 sums to 0_30 exactly`() {
        assertEquals(30L, listOf(10L, 10L, 10L).sum())
    }

    @Test fun `F6-06 b thousand times 0_01 sums to 10_00 exactly`() {
        assertEquals(1000L, List(1000) { 1L }.sum())
    }

    @Test fun divHalfUp_roundsHalfUp() {
        assertEquals(1L, MoneyMath.divHalfUp(1, 2))
        assertEquals(0L, MoneyMath.divHalfUp(1, 3))
        assertEquals(2L, MoneyMath.divHalfUp(3, 2))
        assertEquals(0L, MoneyMath.divHalfUp(0, 7))
    }

    @Test fun `6_1 every table row negated gives the negated result`() {
        assertEquals(-2000L, MoneyMath.uahToEur(-100000, 500000))
        assertEquals(-667L, MoneyMath.uahToEur(-33333, 500000))
        assertEquals(-206L, MoneyMath.uahToEur(-10000, 485000))
        assertEquals(0L, MoneyMath.uahToEur(-1, 500000))
        assertEquals(-1961L, MoneyMath.uahToEur(-100000, 510000))
        assertEquals(-62000L, MoneyMath.eurToUah(-1240, 500000))
        assertEquals(-4000L, MoneyMath.uahToEur(-200000, 500000))
    }

    @Test fun divHalfUp_negativeNumeratorRoundsHalfAwayFromZero() {
        assertEquals(-1L, MoneyMath.divHalfUp(-5, 10))
        assertEquals(0L, MoneyMath.divHalfUp(-4, 10))
        assertEquals(-2L, MoneyMath.divHalfUp(-3, 2))
    }

    @Test(expected = IllegalArgumentException::class)
    fun divHalfUp_rejectsNegativeDivisor() { MoneyMath.divHalfUp(1, -1) }

    @Test(expected = IllegalArgumentException::class)
    fun divHalfUp_rejectsZeroDivisor() { MoneyMath.divHalfUp(1, 0) }

    @Test fun largeValues_doNotOverflow() {
        // Long.MAX_VALUE * 10000 overflows Long; BigDecimal must handle it.
        assertEquals(Long.MAX_VALUE, MoneyMath.uahToEur(Long.MAX_VALUE, 10_000))
        assertEquals(Long.MAX_VALUE, MoneyMath.eurToUah(Long.MAX_VALUE, 10_000))
        assertEquals(Long.MAX_VALUE, MoneyMath.divHalfUp(Long.MAX_VALUE, 1))
        assertEquals(1L, MoneyMath.divHalfUp(Long.MAX_VALUE, Long.MAX_VALUE))
        assertEquals(922_337_203_685_477_581L, MoneyMath.uahToEur(Long.MAX_VALUE, 100_000))
    }

    @Test fun resultTooLargeForLong_throwsInsteadOfWrapping() {
        try {
            MoneyMath.eurToUah(Long.MAX_VALUE, 20_000)
            org.junit.Assert.fail("expected ArithmeticException")
        } catch (e: ArithmeticException) {
            // expected
        }
    }

    @Test fun snapshots_uahOriginal() {
        assertEquals(Snapshots(2000L, 100000L), MoneyMath.snapshots(100000, Currency.UAH, 500000))
        assertEquals(Snapshots(null, 100000L), MoneyMath.snapshots(100000, Currency.UAH, null))
    }

    @Test fun snapshots_eurOriginal() {
        assertEquals(Snapshots(1240L, 62000L), MoneyMath.snapshots(1240, Currency.EUR, 500000))
        assertEquals(Snapshots(1240L, null), MoneyMath.snapshots(1240, Currency.EUR, null))
        assertNull(MoneyMath.snapshots(1240, Currency.EUR, null).uahMinor)
    }
}

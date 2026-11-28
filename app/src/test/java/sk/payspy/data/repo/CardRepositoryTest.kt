package sk.payspy.data.repo

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import sk.payspy.domain.AmountInput
import sk.payspy.domain.Currency
import sk.payspy.domain.TxSource
import sk.payspy.domain.TxType
import sk.payspy.testutil.RepoFixture

@RunWith(RobolectricTestRunner::class)
class CardRepositoryTest {
    private lateinit var f: RepoFixture
    private val rate50 = 500_000L

    @Before fun setUp() { f = RepoFixture() }
    @After fun tearDown() { f.close() }

    private fun input(type: TxType, amount: Long, cur: Currency, card: Long?, to: Long? = null, toAmount: Long? = null) =
        TxInput(
            type, f.d, amount, cur, card, to, toAmount,
            categoryId = null, merchant = if (type == TxType.TRANSFER) null else "Tesco", note = null,
        )

    private suspend fun balance(id: Long) = f.cards.observeWithBalances().first().first { it.card.id == id }

    @Test fun `income expense and transfers in and out`() = runBlocking {
        val tatra = f.card("Tatra", Currency.EUR, 10_000)
        val sense = f.card("Sense", Currency.EUR, 0)
        f.tx.addManual(input(TxType.INCOME, 5000, Currency.EUR, tatra))
        f.tx.addManual(input(TxType.EXPENSE, 1240, Currency.EUR, tatra))
        f.tx.addManual(input(TxType.TRANSFER, 2000, Currency.EUR, tatra, sense, 2000))
        f.cache(f.d, rate50)
        assertEquals(10_000L + 5000 - 1240 - 2000, balance(tatra).balanceMinor)
        assertEquals(2000L, balance(sense).balanceMinor)
        assertEquals(0, balance(tatra).convertedRows)
    }

    @Test fun `cross currency rows use the snapshot in the card currency`() = runBlocking {
        val tatra = f.card("Tatra", Currency.EUR, 10_000)
        val mono = f.card("mono", Currency.UAH, 0)
        f.source.rates[f.d] = rate50
        f.tx.addManual(input(TxType.INCOME, 5000, Currency.EUR, tatra))
        f.tx.addManual(input(TxType.EXPENSE, 100_000, Currency.UAH, tatra))       // -20,00 EUR via snapshot
        f.tx.addManual(input(TxType.EXPENSE, 1240, Currency.EUR, tatra))
        f.tx.addManual(input(TxType.TRANSFER, 2000, Currency.EUR, tatra, mono, 100_000))
        f.tx.addManual(input(TxType.TRANSFER, 50_000, Currency.UAH, mono, tatra, 1000))
        val t = balance(tatra)
        assertEquals(10_000L + 5000 - 2000 - 1240 - 2000 + 1000, t.balanceMinor)
        assertEquals(1, t.convertedRows)
        assertEquals(0, t.rowsWithoutRate)
        assertEquals(50_000L, balance(mono).balanceMinor)
        assertEquals(0, balance(mono).convertedRows)
    }

    @Test fun `a row without a rate is counted and left out of the balance`() = runBlocking {
        val tatra = f.card("Tatra", Currency.EUR, 10_000)
        f.source.online = false
        f.tx.addManual(input(TxType.EXPENSE, 100_000, Currency.UAH, tatra))
        val b = balance(tatra)
        assertEquals(10_000L, b.balanceMinor)
        assertEquals(1, b.rowsWithoutRate)
        assertEquals(0, b.convertedRows)
        assertTrue(f.cards.observeTotalFreeMoney().first().approximate)
    }

    @Test fun `rows without a card and unrecognized rows do not affect balances`() = runBlocking {
        val tatra = f.card("Tatra", Currency.EUR, 10_000)
        f.db.transactionDao().insert(
            sk.payspy.testutil.TestDb.notification(receivedAt = f.ms(f.d)).copy(amountEurMinor = 1240, cardId = null),
        )
        assertEquals(10_000L, balance(tatra).balanceMinor)
    }

    @Test fun `observeWithBalances is empty without cards and reacts to new rows`() = runBlocking {
        assertTrue(f.cards.observeWithBalances().first().isEmpty())
        val tatra = f.card("Tatra", Currency.EUR, 100)
        f.cache(f.d, rate50)
        f.tx.addManual(input(TxType.EXPENSE, 40, Currency.EUR, tatra))
        assertEquals(60L, balance(tatra).balanceMinor)
    }

    @Test fun `free money converts the other currency with the latest cached rate`() = runBlocking {
        f.card("Tatra", Currency.EUR, 10_000)
        f.card("mono", Currency.UAH, 100_000)
        f.cache(f.d, rate50)
        f.cache(f.d.minusDays(5), 400_000)
        val eur = f.cards.observeTotalFreeMoney().first()
        assertEquals(FreeMoney(12_000, Currency.EUR, true), eur)
        f.settings.setBaseCurrency(Currency.UAH)
        assertEquals(FreeMoney(600_000, Currency.UAH, true), f.cards.observeTotalFreeMoney().first())
    }

    @Test fun `free money without a cached rate leaves the other currency out and is approximate`() = runBlocking {
        f.card("Tatra", Currency.EUR, 10_000)
        f.card("mono", Currency.UAH, 100_000)
        assertEquals(FreeMoney(10_000, Currency.EUR, true), f.cards.observeTotalFreeMoney().first())
    }

    @Test fun `free money of cards in the base currency only is exact`() = runBlocking {
        f.card("Tatra", Currency.EUR, 10_000)
        f.card("Sense", Currency.EUR, 5)
        assertEquals(FreeMoney(10_005, Currency.EUR, false), f.cards.observeTotalFreeMoney().first())
        assertEquals(FreeMoney(0, Currency.EUR, false).totalMinor, 0L)
    }

    @Test fun `free money converts a negative balance symmetrically`() = runBlocking {
        f.card("Tatra", Currency.EUR, 10_000)
        f.card("mono", Currency.UAH, -100_000)
        f.card("mono2", Currency.UAH, 100_001)
        f.cache(f.d, rate50)
        // -2000 + (100_001 / 50 = 2000,02 -> 2000) + 10_000
        assertEquals(10_000L, f.cards.observeTotalFreeMoney().first().totalMinor)
        f.cards.add("odd", "x", Currency.UAH, -1) // -1 kop / 50 -> 0 (not rounded away from zero)
        f.cards.add("odd2", "x", Currency.UAH, -250_000)
        assertEquals(10_000L - 5000, f.cards.observeTotalFreeMoney().first().totalMinor)
    }

    @Test fun `free money is approximate when a card shows a converted row`() = runBlocking {
        val tatra = f.card("Tatra", Currency.EUR, 10_000)
        f.source.rates[f.d] = rate50
        f.tx.addManual(input(TxType.EXPENSE, 100_000, Currency.UAH, tatra))
        assertEquals(FreeMoney(8000, Currency.EUR, true), f.cards.observeTotalFreeMoney().first())
    }

    @Test fun `add and update cards`() = runBlocking {
        val id = f.cards.add(" Tatra ", " Tatra banka ", Currency.EUR, 123)
        f.cards.update(id, "Tatra 2", "TB", -50)
        val c = f.db.cardDao().getById(id)!!
        assertEquals("Tatra 2", c.name)
        assertEquals("TB", c.bank)
        assertEquals(Currency.EUR, c.currency)
        assertEquals(-50L, c.initialBalanceMinor)
        try { f.cards.add("  ", "x", Currency.EUR, 0); fail() } catch (e: IllegalArgumentException) { }
        try { f.cards.update(id, "", "x", 0); fail() } catch (e: IllegalArgumentException) { }
        try { f.cards.update(999, "x", "x", 0); fail() } catch (e: IllegalArgumentException) { }
        assertFalse(f.db.cardDao().getAll().isEmpty())
    }

    // ------------------------------------------------------------ F10 balance correction (design 1.4)

    private val nov23: Instant = LocalDate.of(2026, 11, 23).atTime(10, 0).atZone(ZoneId.of("Europe/Bratislava")).toInstant()
    private var tatra = 0L
    private var mono = 0L

    /** F10 base case: base EUR, clock 2026-11-23 10:00, Tatra EUR 100,00, monobank UAH 1 000,00, rate 50,0000. */
    private suspend fun baseCase() {
        f.clock.set(nov23)
        tatra = f.card("Tatra", Currency.EUR, 10_000)
        mono = f.card("monobank", Currency.UAH, 100_000)
        f.cache(LocalDate.of(2026, 11, 22), rate50)
    }

    private suspend fun adjustments(card: Long) =
        f.db.transactionDao().getAll().filter { it.type == TxType.ADJUSTMENT && it.cardId == card }

    @Test fun `F10-01 correction stores one signed ADJUSTMENT row and fixes the balance`() = runBlocking {
        baseCase()
        val before = f.db.transactionDao().count()
        val r = f.cards.correctBalance(tatra, 9_000)
        assertTrue(r is CorrectionResult.Saved)
        r as CorrectionResult.Saved
        assertEquals(-1000L, r.adjustmentMinor)
        assertEquals(Currency.EUR, r.currency)
        assertEquals(before + 1, f.db.transactionDao().count())
        val row = f.db.transactionDao().getById(r.id)!!
        assertEquals(TxType.ADJUSTMENT, row.type)
        assertEquals(TxSource.MANUAL, row.source)
        assertEquals(tatra, row.cardId)
        assertEquals(Currency.EUR, row.currency)
        assertEquals(-1000L, row.amountMinor)
        assertEquals(f.clock.millis(), row.occurredAt)
        assertEquals(f.clock.millis(), row.createdAt)
        assertNull(row.categoryId); assertNull(row.merchant); assertNull(row.merchantKey); assertNull(row.note)
        assertNull(row.receivedAt); assertNull(row.transferCardId); assertNull(row.transferAmountMinor)
        assertNull(row.amountEurMinor); assertNull(row.amountUahMinor)
        assertNull(row.rateX10000); assertNull(row.rateDate); assertFalse(row.rateProvisional)
        assertNull(row.rawTitle); assertNull(row.rawText)
        val b = balance(tatra)
        assertEquals(9_000L, b.balanceMinor)
        assertEquals(0, b.convertedRows)
        assertEquals(f.clock.millis(), b.lastCorrectionAt)
        assertEquals(LocalDate.of(2026, 11, 23), Instant.ofEpochMilli(b.lastCorrectionAt!!).atZone(f.zone).toLocalDate())
        assertFalse(f.syncEnqueued())
    }

    @Test fun `F10-03 free money before and after the correction`() = runBlocking {
        baseCase()
        val before = f.cards.observeTotalFreeMoney().first()
        assertEquals(FreeMoney(12_000, Currency.EUR, true), before)
        f.cards.correctBalance(tatra, 9_000)
        assertEquals(FreeMoney(11_000, Currency.EUR, true), f.cards.observeTotalFreeMoney().first())
    }

    @Test fun `F10-04 positive difference`() = runBlocking {
        baseCase()
        val r = f.cards.correctBalance(tatra, 11_235) as CorrectionResult.Saved
        assertEquals(1235L, r.adjustmentMinor)
        assertEquals(1235L, f.db.transactionDao().getById(r.id)!!.amountMinor)
        assertEquals(11_235L, balance(tatra).balanceMinor)
    }

    @Test fun `F10-05 negative real balance typed in the dialog`() = runBlocking {
        baseCase()
        assertEquals(-5000L, AmountInput.parseSigned("-50,00"))
        assertNull(AmountInput.parse("-50,00"))
        val r = f.cards.correctBalance(tatra, AmountInput.parseSigned("-50,00")!!) as CorrectionResult.Saved
        assertEquals(-15_000L, r.adjustmentMinor)
        assertEquals(-5000L, balance(tatra).balanceMinor)
    }

    @Test fun `F10-06 equal balance writes nothing`() = runBlocking {
        baseCase()
        val before = f.db.transactionDao().count()
        assertEquals(CorrectionResult.NoDifference, f.cards.correctBalance(tatra, 10_000))
        assertEquals(before, f.db.transactionDao().count())
        assertNull(balance(tatra).lastCorrectionAt)
    }

    @Test fun `F10-07 second correction after an expense`() = runBlocking {
        baseCase()
        f.cards.correctBalance(tatra, 9_000)
        f.tx.addManual(input(TxType.EXPENSE, 500, Currency.EUR, tatra))
        assertEquals(8_500L, balance(tatra).balanceMinor)
        f.clock.advanceBy(Duration.ofDays(1))
        val r = f.cards.correctBalance(tatra, 8_000) as CorrectionResult.Saved
        assertEquals(-500L, r.adjustmentMinor)
        val b = balance(tatra)
        assertEquals(8_000L, b.balanceMinor)
        assertEquals(-1500L, adjustments(tatra).sumOf { it.amountMinor!! })
        assertEquals(f.clock.millis(), b.lastCorrectionAt)
    }

    @Test fun `F10-08 deleting adjustments restores balance and last correction date`() = runBlocking {
        baseCase()
        val first = (f.cards.correctBalance(tatra, 9_000) as CorrectionResult.Saved)
        val firstAt = f.clock.millis()
        f.tx.addManual(input(TxType.EXPENSE, 500, Currency.EUR, tatra))
        f.clock.advanceBy(Duration.ofDays(1))
        val second = f.cards.correctBalance(tatra, 8_000) as CorrectionResult.Saved
        f.tx.delete(second.id)
        var b = balance(tatra)
        assertEquals(8_500L, b.balanceMinor)
        assertEquals(firstAt, b.lastCorrectionAt)
        f.tx.delete(first.id)
        b = balance(tatra)
        assertEquals(9_500L, b.balanceMinor)
        assertNull(b.lastCorrectionAt)
    }

    @Test fun `F10-09a row without a rate refuses the correction until sync fills it`() = runBlocking {
        baseCase()
        f.source.online = false
        f.tx.addManual(input(TxType.EXPENSE, 100_000, Currency.UAH, tatra))
        val before = f.db.transactionDao().count()
        assertEquals(CorrectionResult.RatesPending(1, 0), f.cards.correctBalance(tatra, 7_000))
        assertEquals(before, f.db.transactionDao().count())
        f.source.online = true
        f.source.rates[f.d] = rate50
        assertTrue(f.rateRepository.syncPending().isSuccess)
        val r = f.cards.correctBalance(tatra, 7_000) as CorrectionResult.Saved
        assertEquals(-1000L, r.adjustmentMinor)   // calculated 100,00 - 20,00 = 80,00
    }

    @Test fun `F10-09b provisional rate refuses the correction until sync replaces it`() = runBlocking {
        baseCase()
        f.cache(f.d.minusDays(1), rate50)
        f.source.online = false
        f.tx.addManual(input(TxType.EXPENSE, 100_000, Currency.UAH, tatra))
        val before = f.db.transactionDao().count()
        assertEquals(CorrectionResult.RatesPending(0, 1), f.cards.correctBalance(tatra, 7_000))
        assertEquals(before, f.db.transactionDao().count())
        f.source.online = true
        f.source.rates[f.d] = rate50
        assertTrue(f.rateRepository.syncPending().isSuccess)
        val r = f.cards.correctBalance(tatra, 7_000) as CorrectionResult.Saved
        assertEquals(-1000L, r.adjustmentMinor)
    }

    @Test fun `F10-10 UAH card is corrected in UAH`() = runBlocking {
        baseCase()
        val r = f.cards.correctBalance(mono, 95_050) as CorrectionResult.Saved
        assertEquals(-4950L, r.adjustmentMinor)
        assertEquals(Currency.UAH, r.currency)
        val row = f.db.transactionDao().getById(r.id)!!
        assertEquals(Currency.UAH, row.currency)
        assertEquals(-4950L, row.amountMinor)
        val b = balance(mono)
        assertEquals(95_050L, b.balanceMinor)
        assertEquals(0, b.convertedRows)
        // 100,00 + 950,50 UAH / 50 = 100,00 + 19,01
        assertEquals(FreeMoney(11_901, Currency.EUR, true), f.cards.observeTotalFreeMoney().first())
    }

    @Test fun `correction of an unknown card throws`() = runBlocking {
        baseCase()
        try { f.cards.correctBalance(9_999, 0); fail() } catch (e: IllegalArgumentException) { }
    }
}

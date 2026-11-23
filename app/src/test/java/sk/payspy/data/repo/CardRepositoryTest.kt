package sk.payspy.data.repo

import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import sk.payspy.domain.Currency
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
}

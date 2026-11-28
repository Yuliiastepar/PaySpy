package sk.payspy.data.repo

import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import sk.payspy.data.db.entity.TransactionEntity
import sk.payspy.domain.Currency
import sk.payspy.domain.TxSource
import sk.payspy.domain.TxType
import sk.payspy.testutil.RepoFixture

@RunWith(RobolectricTestRunner::class)
class TransactionRepositoryTest {
    private lateinit var f: RepoFixture
    private val rate50 = 500_000L

    @Before fun setUp() { f = RepoFixture() }
    @After fun tearDown() { f.close() }

    private fun expense(
        date: LocalDate, amount: Long, cur: Currency = Currency.UAH, card: Long?, merchant: String? = "Tesco",
        category: Long? = null,
    ) = TxInput(TxType.EXPENSE, date, amount, cur, card, categoryId = category, merchant = merchant, note = null)

    private suspend fun row(id: Long): TransactionEntity = f.db.transactionDao().getById(id)!!


    private suspend fun rejects(input: TxInput): String {
        try { f.tx.addManual(input) } catch (e: IllegalArgumentException) { return e.message!! }
        fail("expected IllegalArgumentException"); return ""
    }

    @Test fun `F3-01 UAH expense gets EUR snapshot at the payment day rate`() = runBlocking {
        val card = f.card("Tatra", Currency.EUR)
        f.source.rates[f.d] = rate50
        val r = row(f.tx.addManual(expense(f.d, 100_000, card = card)))
        assertEquals(100_000L, r.amountMinor)
        assertEquals(Currency.UAH, r.currency)
        assertEquals(2000L, r.amountEurMinor)
        assertEquals(100_000L, r.amountUahMinor)
        assertEquals(rate50, r.rateX10000)
        assertEquals(f.d, r.rateDate)
        assertFalse(r.rateProvisional)
        assertEquals(TxSource.MANUAL, r.source)
        assertNull(r.receivedAt)
        assertEquals(f.clock.millis(), r.createdAt)
        assertEquals(f.ms(f.d), r.occurredAt)
    }

    @Test fun `F3-02 rounding through the repository`() = runBlocking {
        val card = f.card("Tatra", Currency.EUR)
        f.cache(f.d, rate50)
        f.cache(f.d.plusDays(1), 485_000)
        assertEquals(667L, row(f.tx.addManual(expense(f.d, 33_333, card = card))).amountEurMinor)
        assertEquals(206L, row(f.tx.addManual(expense(f.d.plusDays(1), 10_000, card = card))).amountEurMinor)
        assertEquals(0L, row(f.tx.addManual(expense(f.d, 1, card = card))).amountEurMinor)
    }

    @Test fun `F3-03 EUR with base EUR makes no fetch and no rate when not cached`() = runBlocking {
        val card = f.card("Tatra", Currency.EUR)
        val r = row(f.tx.addManual(expense(f.d, 1240, Currency.EUR, card)))
        assertEquals(0, f.source.calls)
        assertEquals(1240L, r.amountEurMinor)
        assertNull(r.amountUahMinor)
        assertNull(r.rateX10000)
        assertTrue(f.syncEnqueued())
    }

    @Test fun `F3-03 EUR with base EUR uses the cached exact date rate`() = runBlocking {
        val card = f.card("Tatra", Currency.EUR)
        f.cache(f.d, rate50)
        val r = row(f.tx.addManual(expense(f.d, 1240, Currency.EUR, card)))
        assertEquals(0, f.source.calls)
        assertEquals(1240L, r.amountEurMinor)
        assertEquals(62_000L, r.amountUahMinor)
        assertEquals(rate50, r.rateX10000)
        assertEquals(f.d, r.rateDate)
        assertFalse(f.syncEnqueued())
    }

    @Test fun `F3-04 each day uses its own rate`() = runBlocking {
        val card = f.card("Tatra", Currency.EUR)
        f.source.rates[f.d] = rate50
        f.source.rates[f.d.plusDays(1)] = 510_000
        f.source.rates[f.today] = 600_000
        val a = row(f.tx.addManual(expense(f.d, 100_000, card = card)))
        val b = row(f.tx.addManual(expense(f.d.plusDays(1), 100_000, card = card)))
        assertEquals(2000L, a.amountEurMinor)
        assertEquals(1961L, b.amountEurMinor)
        assertEquals(510_000L, b.rateX10000)
    }

    @Test fun `F3-05 sync never changes stored rates and an amount edit uses the stored rate`() = runBlocking {
        val card = f.card("Tatra", Currency.EUR)
        f.source.rates[f.d] = rate50
        f.source.rates[f.d.plusDays(1)] = 510_000
        val a = f.tx.addManual(expense(f.d, 100_000, card = card))
        val b = f.tx.addManual(expense(f.d.plusDays(1), 100_000, card = card))
        f.source.rates[f.today] = 600_000
        assertTrue(f.rateRepository.syncPending().isSuccess)
        assertEquals(2000L, row(a).amountEurMinor)
        assertEquals(1961L, row(b).amountEurMinor)
        f.tx.update(a, expense(f.d, 200_000, card = card))
        val e = row(a)
        assertEquals(4000L, e.amountEurMinor)
        assertEquals(200_000L, e.amountUahMinor)
        assertEquals(rate50, e.rateX10000)
        assertEquals(f.d, e.rateDate)
    }

    @Test fun `F3-06a NBU says no rate for the day so the earlier cached rate is final`() = runBlocking {
        val card = f.card("Tatra", Currency.EUR)
        f.cache(f.d.plusDays(1), 510_000)
        val r = row(f.tx.addManual(expense(f.d.plusDays(2), 100_000, card = card)))
        assertEquals(1961L, r.amountEurMinor)
        assertEquals(510_000L, r.rateX10000)
        assertEquals(f.d.plusDays(1), r.rateDate)
        assertFalse(r.rateProvisional)
    }

    @Test fun `F3-06b NBU unreachable gives a provisional earlier rate and enqueues sync`() = runBlocking {
        val card = f.card("Tatra", Currency.EUR)
        f.cache(f.d.plusDays(1), 510_000)
        f.source.online = false
        val r = row(f.tx.addManual(expense(f.d.plusDays(2), 100_000, card = card)))
        assertEquals(1961L, r.amountEurMinor)
        assertEquals(510_000L, r.rateX10000)
        assertEquals(f.d.plusDays(1), r.rateDate)
        assertTrue(r.rateProvisional)
        assertTrue(f.syncEnqueued())
    }

    @Test fun `future-dated expense with an earlier rate cached and NBU offline is saved bez kurzu with no rate stored`() = runBlocking {
        val card = f.card("Tatra", Currency.EUR)
        f.cache(f.d, 500_000)
        f.source.online = false
        val r = row(f.tx.addManual(expense(f.today.plusDays(2), 100_000, card = card)))
        assertNull(r.rateX10000); assertNull(r.rateDate); assertNull(r.amountEurMinor)
        assertFalse(r.rateProvisional)
        assertEquals(100_000L, r.amountUahMinor)
        assertTrue(f.syncEnqueued())
    }

    @Test fun `F3-07a offline with an empty cache saves without a rate and sync fills it later`() = runBlocking {
        val card = f.card("Tatra", Currency.EUR)
        f.source.online = false
        val id = f.tx.addManual(expense(f.d, 100_000, card = card))
        var r = row(id)
        assertEquals(100_000L, r.amountMinor)
        assertNull(r.amountEurMinor)
        assertNull(r.rateX10000)
        assertTrue(f.rateRepository.syncPending().isFailure)
        assertNull(row(id).rateX10000)
        f.source.online = true
        f.source.rates[f.d] = rate50
        assertTrue(f.rateRepository.syncPending().isSuccess)
        r = row(id)
        assertEquals(2000L, r.amountEurMinor)
        assertEquals(rate50, r.rateX10000)
        assertEquals(f.d, r.rateDate)
        assertFalse(r.rateProvisional)
    }

    @Test fun `F3-07b sync replaces a provisional rate and keeps other columns`() = runBlocking {
        val card = f.card("Tatra", Currency.EUR)
        val cat = f.cat("Potraviny")
        f.cache(f.d.minusDays(1), 480_000)
        f.source.online = false
        val id = f.tx.addManual(
            TxInput(TxType.EXPENSE, f.d, 100_000, Currency.UAH, card, categoryId = cat, merchant = "Tesco", note = "poznámka"),
        )
        assertTrue(row(id).rateProvisional)
        assertEquals(480_000L, row(id).rateX10000)
        f.source.online = true
        f.source.rates[f.d] = rate50
        assertTrue(f.rateRepository.syncPending().isSuccess)
        val r = row(id)
        assertEquals(rate50, r.rateX10000)
        assertEquals(f.d, r.rateDate)
        assertFalse(r.rateProvisional)
        assertEquals(2000L, r.amountEurMinor)
        assertEquals(100_000L, r.amountMinor)
        assertEquals(cat, r.categoryId)
        assertEquals("poznámka", r.note)
    }

    @Test fun `F3-08 switching base to UAH works offline from stored snapshots`() = runBlocking {
        val card = f.card("Tatra", Currency.EUR)
        f.cache(f.d, rate50)
        f.source.rates.clear()
        val a = f.tx.addManual(expense(f.d, 100_000, Currency.UAH, card))
        val b = f.tx.addManual(expense(f.d, 1240, Currency.EUR, card))
        f.source.online = false
        val before = listOf(row(a), row(b))
        f.settings.setBaseCurrency(Currency.UAH)
        val after = listOf(row(a), row(b))
        assertEquals(before, after)
        assertEquals(100_000L, after[0].amountUahMinor)
        assertEquals(62_000L, after[1].amountUahMinor)
        assertEquals(rate50, after[1].rateX10000)
        // new EUR row in UAH base: currency differs from base, rate from cache, offline
        val c = row(f.tx.addManual(expense(f.d, 1240, Currency.EUR, card)))
        assertEquals(62_000L, c.amountUahMinor)
        assertFalse(c.rateProvisional)
    }

    @Test fun `date edit keeps the stored rate and moves the time to noon`() = runBlocking {
        val card = f.card("Tatra", Currency.EUR)
        f.source.rates[f.d] = rate50
        val id = f.tx.addManual(expense(f.d, 100_000, card = card))
        val newDate = f.d.plusDays(2)
        f.tx.update(id, expense(newDate, 100_000, card = card))
        val r = row(id)
        assertEquals(rate50, r.rateX10000)
        assertEquals(f.d, r.rateDate)
        assertEquals(2000L, r.amountEurMinor)
        assertEquals(f.ms(newDate), r.occurredAt)
    }

    @Test fun `update with the same date keeps the original time and created_at`() = runBlocking {
        val card = f.card("Tatra", Currency.EUR)
        val id = f.tx.addManual(expense(f.d, 1240, Currency.EUR, card))
        val custom = f.ms(f.d, 18)
        f.db.transactionDao().update(row(id).copy(occurredAt = custom))
        f.clock.advanceBy(java.time.Duration.ofHours(3))
        f.tx.update(id, expense(f.d, 1500, Currency.EUR, card))
        val r = row(id)
        assertEquals(custom, r.occurredAt)
        assertEquals(1500L, r.amountMinor)
        assertTrue(r.createdAt < f.clock.millis())
    }

    @Test fun `category auto assignment from rules default and income default`() = runBlocking {
        val card = f.card("Tatra", Currency.EUR)
        val potraviny = f.cat("Potraviny")
        f.rules.add("  TESCO ", potraviny)
        val matched = row(f.tx.addManual(expense(f.d, 1240, Currency.EUR, card, merchant = "Tesco Express")))
        assertEquals(potraviny, matched.categoryId)
        val none = row(f.tx.addManual(expense(f.d, 1240, Currency.EUR, card, merchant = "Billa")))
        assertEquals(f.cat("Nezaradené"), none.categoryId)
        val noMerchant = row(f.tx.addManual(expense(f.d, 1240, Currency.EUR, card, merchant = null)))
        assertEquals(f.cat("Nezaradené"), noMerchant.categoryId)
        val income = row(
            f.tx.addManual(TxInput(TxType.INCOME, f.d, 5000, Currency.EUR, card, categoryId = null, merchant = "Tesco", note = null)),
        )
        assertEquals(f.cat("Iný príjem"), income.categoryId)
        val explicit = row(f.tx.addManual(expense(f.d, 1240, Currency.EUR, card, merchant = "Tesco", category = f.cat("Zábava"))))
        assertEquals(f.cat("Zábava"), explicit.categoryId)
        assertEquals("tesco express", matched.merchantKey)
        assertEquals("Tesco Express", matched.merchant)
    }

    @Test fun `validation errors`() = runBlocking {
        val eur = f.card("Tatra", Currency.EUR)
        val eur2 = f.card("Sense", Currency.EUR)
        val uah = f.card("mono", Currency.UAH)
        val ok = expense(f.d, 1240, Currency.EUR, eur)
        rejects(ok.copy(amountMinor = -1))
        rejects(ok.copy(cardId = null))
        rejects(ok.copy(cardId = 999))
        rejects(ok.copy(categoryId = f.cat("Iný príjem")))                       // kind mismatch
        rejects(ok.copy(type = TxType.INCOME, categoryId = f.cat("Potraviny")))  // kind mismatch
        rejects(ok.copy(categoryId = 999))
        rejects(ok.copy(transferCardId = eur2))                                  // transfer fields must be null
        rejects(ok.copy(type = TxType.UNRECOGNIZED))
        val tr = TxInput(TxType.TRANSFER, f.d, 1000, Currency.EUR, eur, eur2, 1000, null, null, null)
        rejects(tr.copy(cardId = null))
        rejects(tr.copy(transferCardId = null))
        rejects(tr.copy(transferCardId = eur))                                   // same card
        rejects(tr.copy(amountMinor = 0, transferAmountMinor = 0))
        rejects(tr.copy(currency = Currency.UAH))                                // not the source card currency
        rejects(tr.copy(transferAmountMinor = null))
        rejects(tr.copy(transferAmountMinor = 0))
        rejects(tr.copy(transferAmountMinor = 900))                              // same currency -> equal
        rejects(tr.copy(categoryId = f.cat("Potraviny")))
        rejects(tr.copy(merchant = "Tesco"))
        assertEquals(0, f.db.transactionDao().count())
        // valid ones
        val t1 = row(f.tx.addManual(tr))
        assertNull(t1.categoryId); assertNull(t1.amountEurMinor); assertNull(t1.rateX10000)
        assertEquals(eur2, t1.transferCardId)
        val t2 = row(f.tx.addManual(tr.copy(transferCardId = uah, transferAmountMinor = 50_000)))
        assertEquals(50_000L, t2.transferAmountMinor)
        assertNull(t2.amountUahMinor)
        // a zero expense is allowed (amount >= 0)
        f.tx.addManual(ok.copy(amountMinor = 0))
        assertEquals(3, f.db.transactionDao().count())
    }

    @Test fun `validation message is Slovak and update of unknown id is rejected`() = runBlocking {
        val eur = f.card("Tatra", Currency.EUR)
        assertEquals("Vyber kartu.", rejects(expense(f.d, 1240, Currency.EUR, null)))
        try { f.tx.update(12345, expense(f.d, 1, Currency.EUR, eur)); fail("expected") } catch (e: IllegalArgumentException) { }
    }

    @Test fun `F1-07 completing an UNRECOGNIZED row keeps the raw text and notification identity`() = runBlocking {
        val card = f.card("Tatra", Currency.EUR)
        val postTime = f.ms(f.d, 9)
        val id = f.db.transactionDao().insert(
            TransactionEntity(
                type = TxType.UNRECOGNIZED, source = TxSource.NOTIFICATION, occurredAt = postTime,
                receivedAt = postTime, createdAt = postTime + 500, rawTitle = "Google Wallet",
                rawText = "Platba bola spracovaná  ľščť",
            ),
        )
        f.tx.update(id, expense(f.d, 1240, Currency.EUR, card, merchant = "Tesco"))
        val r = row(id)
        assertEquals(TxType.EXPENSE, r.type)
        assertEquals(1240L, r.amountMinor)
        assertEquals(Currency.EUR, r.currency)
        assertEquals("Tesco", r.merchant)
        assertEquals("tesco", r.merchantKey)
        assertEquals(card, r.cardId)
        assertNotNull(r.categoryId)
        assertEquals("Platba bola spracovaná  ľščť", r.rawText)
        assertEquals("Google Wallet", r.rawTitle)
        assertEquals(TxSource.NOTIFICATION, r.source)
        assertEquals(postTime, r.receivedAt)
        assertEquals(postTime + 500, r.createdAt)
        assertEquals(postTime, r.occurredAt)
        // completing as a transfer is refused
        val id2 = f.db.transactionDao().insert(r.copy(id = 0, type = TxType.UNRECOGNIZED, amountMinor = null, currency = null, categoryId = null, cardId = null))
        val card2 = f.card("Sense", Currency.EUR)
        try {
            f.tx.update(id2, TxInput(TxType.TRANSFER, f.d, 100, Currency.EUR, card, card2, 100, null, null, null))
            fail("expected")
        } catch (e: IllegalArgumentException) { }
    }

    @Test fun `a notification row without a card can be updated without choosing one`() = runBlocking {
        val id = f.db.transactionDao().insert(
            TransactionEntity(
                type = TxType.EXPENSE, source = TxSource.NOTIFICATION, occurredAt = f.ms(f.d), receivedAt = f.ms(f.d),
                createdAt = f.ms(f.d), merchant = "Tesco", merchantKey = "tesco", amountMinor = 1240, currency = Currency.EUR,
                categoryId = f.cat("Nezaradené"), rawTitle = "Tesco", rawText = "12,40 €",
            ),
        )
        f.tx.update(id, expense(f.d, 1300, Currency.EUR, null))
        assertEquals(1300L, row(id).amountMinor)
        assertNull(row(id).cardId)
    }

    @Test fun `observe filters by month category and card including transfer target`() = runBlocking {
        val a = f.card("Tatra", Currency.EUR)
        val b = f.card("Sense", Currency.EUR)
        val potraviny = f.cat("Potraviny")
        val e1 = f.tx.addManual(expense(LocalDate.of(2026, 9, 3), 1240, Currency.EUR, a, category = potraviny))
        val e2 = f.tx.addManual(expense(LocalDate.of(2026, 9, 10), 500, Currency.EUR, b))
        val tr = f.tx.addManual(TxInput(TxType.TRANSFER, LocalDate.of(2026, 9, 8), 2000, Currency.EUR, a, b, 2000, null, null, null))
        val oct = f.tx.addManual(expense(LocalDate.of(2026, 10, 2), 700, Currency.EUR, a))
        val sep = YearMonth.of(2026, 9)
        assertEquals(listOf(e2, tr, e1), f.tx.observe(TxFilter(sep)).first().map { it.tx.id })
        assertEquals(listOf(oct), f.tx.observe(TxFilter(YearMonth.of(2026, 10))).first().map { it.tx.id })
        assertEquals(listOf(e1), f.tx.observe(TxFilter(sep, categoryId = potraviny)).first().map { it.tx.id })
        assertEquals(listOf(tr, e1), f.tx.observe(TxFilter(sep, cardId = a)).first().map { it.tx.id })
        assertEquals(listOf(e2, tr), f.tx.observe(TxFilter(sep, cardId = b)).first().map { it.tx.id })
        val withRefs = f.tx.observe(TxFilter(sep, cardId = a)).first().first()
        assertEquals("Tatra", withRefs.cardName)
        assertEquals("Sense", withRefs.transferCardName)
        assertNull(withRefs.categoryName)
        val byId = f.tx.observeById(e1).first()!!
        assertEquals("Potraviny", byId.categoryName)
        assertEquals(Currency.EUR, byId.cardCurrency)
        assertNull(f.tx.observeById(99_999).first())
    }

    @Test fun `delete removes the row`() = runBlocking {
        val card = f.card("Tatra", Currency.EUR)
        val id = f.tx.addManual(expense(f.d, 1240, Currency.EUR, card))
        f.tx.delete(id)
        assertNull(f.db.transactionDao().getById(id))
    }

    private val nov23 by lazy { java.time.LocalDate.of(2026, 11, 23).atTime(10, 0).atZone(f.zone).toInstant() }

    @Test fun `F10-02 the adjustment is listed with no filter and the card filter but not with a category filter`() = runBlocking {
        f.clock.set(nov23)
        val tatra = f.card("Tatra", Currency.EUR, 10_000)
        f.card("monobank", Currency.UAH, 100_000)
        val r = f.cards.correctBalance(tatra, 9_000) as CorrectionResult.Saved
        val nov = YearMonth.of(2026, 11)
        assertEquals(listOf(r.id), f.tx.observe(TxFilter(nov)).first().map { it.tx.id })
        val listed = f.tx.observe(TxFilter(nov, cardId = tatra)).first().single()
        assertEquals("Tatra", listed.cardName)
        assertTrue(f.tx.observe(TxFilter(nov, categoryId = f.cat("Nezaradené"))).first().isEmpty())
        assertTrue(f.tx.observe(TxFilter(nov, cardId = f.card("other", Currency.EUR))).first().isEmpty())
    }

    @Test fun `F10-11 update and addManual reject ADJUSTMENT and the row is unchanged`() = runBlocking {
        f.clock.set(nov23)
        val tatra = f.card("Tatra", Currency.EUR, 10_000)
        val r = f.cards.correctBalance(tatra, 9_000) as CorrectionResult.Saved
        val before = row(r.id)
        val asAdjustment = TxInput(TxType.ADJUSTMENT, nov23.atZone(f.zone).toLocalDate(), 500, Currency.EUR, tatra, categoryId = null, merchant = null, note = null)
        try { f.tx.addManual(asAdjustment); fail() } catch (e: IllegalArgumentException) { }
        try { f.tx.update(r.id, asAdjustment); fail() } catch (e: IllegalArgumentException) { }
        try {
            f.tx.update(r.id, expense(f.d, 500, Currency.EUR, card = tatra)); fail()
        } catch (e: IllegalArgumentException) { }
        assertEquals(before, row(r.id))
        assertEquals(1, f.db.transactionDao().count())
        f.tx.delete(r.id)
        assertEquals(0, f.db.transactionDao().count())
    }
}

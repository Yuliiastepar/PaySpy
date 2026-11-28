package sk.payspy.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import sk.payspy.data.db.PaySpyDatabase
import sk.payspy.data.db.entity.ExchangeRateEntity
import sk.payspy.data.db.entity.TransactionEntity
import sk.payspy.domain.CategoryKind
import sk.payspy.domain.Currency
import sk.payspy.domain.TxSource
import sk.payspy.domain.TxType
import sk.payspy.testutil.TestDb
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class PaySpyDatabaseTest {
    private lateinit var db: PaySpyDatabase

    @Before fun setUp() { db = TestDb.create() }
    @After fun tearDown() { db.close() }

    private val t = 1_800_000_000_000L

    private fun tx(
        type: TxType, amount: Long, currency: Currency = Currency.EUR, at: Long = t,
        cardId: Long? = null, categoryId: Long? = null, eur: Long? = null, uah: Long? = null,
        transferCardId: Long? = null, transferAmount: Long? = null, rate: Long? = null,
    ) = TransactionEntity(
        type = type, source = TxSource.MANUAL, occurredAt = at, createdAt = at, cardId = cardId,
        transferCardId = transferCardId, categoryId = categoryId, amountMinor = amount, currency = currency,
        transferAmountMinor = transferAmount, amountEurMinor = eur, amountUahMinor = uah, rateX10000 = rate,
    )

    @Test fun `seed contains the default categories in order`() = runBlocking {
        val all = db.categoryDao().getAll()
        assertEquals(
            listOf("Nezaradené", "Potraviny", "Doprava", "Bývanie a účty", "Reštaurácie a kaviarne",
                "Zábava", "Zdravie", "Oblečenie"),
            all.filter { it.kind == CategoryKind.EXPENSE }.map { it.name },
        )
        assertEquals(
            listOf("Iný príjem", "Štipendium", "Brigáda"),
            all.filter { it.kind == CategoryKind.INCOME }.map { it.name },
        )
        assertEquals(11, all.size)
        assertEquals(listOf("Nezaradené", "Iný príjem"), all.filter { it.isDefault }.map { it.name })
        assertEquals("Nezaradené", db.categoryDao().getDefault(CategoryKind.EXPENSE)?.name)
        assertEquals("Iný príjem", db.categoryDao().getDefault(CategoryKind.INCOME)?.name)
        assertEquals(0, db.merchantRuleDao().getAll().size)
    }

    @Test fun `dedup query counts rows within 120000 ms inclusive`() = runBlocking {
        db.transactionDao().insert(TestDb.notification(receivedAt = t))
        val dao = db.transactionDao()
        assertEquals(1, dao.countDuplicates(Currency.EUR, 1240, "tesco", t + 120_000))
        assertEquals(1, dao.countDuplicates(Currency.EUR, 1240, "tesco", t - 120_000))
        assertEquals(0, dao.countDuplicates(Currency.EUR, 1240, "tesco", t + 120_001))
        assertEquals(0, dao.countDuplicates(Currency.EUR, 1241, "tesco", t))
        assertEquals(0, dao.countDuplicates(Currency.UAH, 1240, "tesco", t))
        assertEquals(0, dao.countDuplicates(Currency.EUR, 1240, "billa", t))
    }

    @Test fun `dedup query ignores manual rows`() = runBlocking {
        db.transactionDao().insert(TestDb.notification(receivedAt = t).copy(source = TxSource.MANUAL, receivedAt = null))
        assertEquals(0, db.transactionDao().countDuplicates(Currency.EUR, 1240, "tesco", t))
    }

    @Test fun `redelivery query is null safe`() = runBlocking {
        val dao = db.transactionDao()
        dao.insert(TestDb.notification(receivedAt = t, title = null, text = "abc"))
        assertEquals(1, dao.countRedeliveries(t, null, "abc"))
        assertEquals(0, dao.countRedeliveries(t, "x", "abc"))
        assertEquals(0, dao.countRedeliveries(t + 1, null, "abc"))
        assertEquals(0, dao.countRedeliveries(t, null, "abd"))
    }

    @Test fun `card flow query sums income expense and transfers in card currency`() = runBlocking {
        val tatra = TestDb.addCard(db, "Tatra", Currency.EUR, 10_000)
        val mono = TestDb.addCard(db, "mono", Currency.UAH)
        val cat = TestDb.categoryId(db, "Potraviny")
        val inc = TestDb.categoryId(db, "Brigáda")
        val dao = db.transactionDao()
        dao.insert(tx(TxType.INCOME, 5000, categoryId = inc, cardId = tatra, eur = 5000, uah = 250_000))
        dao.insert(tx(TxType.EXPENSE, 1240, cardId = tatra, categoryId = cat, eur = 1240, uah = 62_000))
        // UAH expense on the EUR card uses the EUR snapshot (D13)
        dao.insert(tx(TxType.EXPENSE, 100_000, Currency.UAH, cardId = tatra, categoryId = cat, eur = 2000, uah = 100_000))
        // no rate yet -> counted in rowsWithoutRate, skipped in sums
        dao.insert(tx(TxType.EXPENSE, 777, Currency.UAH, cardId = tatra, categoryId = cat))
        dao.insert(tx(TxType.TRANSFER, 20_000, cardId = tatra, transferCardId = mono, transferAmount = 1_000_000))
        // no card -> affects nobody
        dao.insert(tx(TxType.EXPENSE, 999, categoryId = cat, eur = 999, uah = 49_950))

        val a = dao.cardFlows(tatra)
        assertEquals(5000L, a.incomeMinor)
        assertEquals(3240L, a.expenseMinor)
        assertEquals(20_000L, a.transferOutMinor)
        assertEquals(0L, a.transferInMinor)
        assertEquals(1, a.rowsWithoutRate)
        assertEquals(1, a.convertedRows)

        val b = dao.cardFlows(mono)
        assertEquals(0L, b.incomeMinor)
        assertEquals(0L, b.expenseMinor)
        assertEquals(0L, b.transferOutMinor)
        assertEquals(1_000_000L, b.transferInMinor)
        assertEquals(0, b.rowsWithoutRate)
        assertEquals(0, b.convertedRows)

        val empty = dao.cardFlows(12345)
        assertEquals(CardFlowZero, listOf(empty.incomeMinor, empty.expenseMinor, empty.transferOutMinor, empty.transferInMinor))
    }

    @Test fun `card flow query lets the card currency decide which snapshot is summed`() = runBlocking {
        val eurCard = TestDb.addCard(db, "Tatra", Currency.EUR)
        val uahCard = TestDb.addCard(db, "mono", Currency.UAH)
        val cat = TestDb.categoryId(db, "Potraviny")
        val dao = db.transactionDao()
        // identical rows on two cards: only the card's currency differs
        dao.insert(tx(TxType.EXPENSE, 100_000, Currency.UAH, cardId = eurCard, categoryId = cat, eur = 2000, uah = 100_000))
        dao.insert(tx(TxType.EXPENSE, 100_000, Currency.UAH, cardId = uahCard, categoryId = cat, eur = 2000, uah = 100_000))
        dao.insert(tx(TxType.EXPENSE, 1240, Currency.EUR, cardId = uahCard, categoryId = cat, eur = 1240, uah = 62_000))
        val e = dao.cardFlows(eurCard)
        assertEquals(2000L, e.expenseMinor)
        assertEquals(1, e.convertedRows)
        val u = dao.cardFlows(uahCard)
        assertEquals(162_000L, u.expenseMinor)
        assertEquals(1, u.convertedRows)
        assertEquals(162_000L, dao.observeCardFlows(uahCard).first().expenseMinor)
    }

    @Test fun `card flow query sums ADJUSTMENT rows and counts provisional and no-rate rows`() = runBlocking {
        val tatra = TestDb.addCard(db, "Tatra", Currency.EUR)
        val mono = TestDb.addCard(db, "mono", Currency.UAH)
        val cat = TestDb.categoryId(db, "Potraviny")
        val dao = db.transactionDao()
        dao.insert(tx(TxType.ADJUSTMENT, -1000, cardId = tatra, at = t + 10))
        dao.insert(tx(TxType.ADJUSTMENT, 350, cardId = tatra, at = t + 20))
        dao.insert(tx(TxType.ADJUSTMENT, 777, Currency.UAH, cardId = mono, at = t + 99))
        dao.insert(tx(TxType.EXPENSE, 1240, cardId = tatra, categoryId = cat, eur = 1240, uah = 62_000))
        dao.insert(tx(TxType.EXPENSE, 100_000, Currency.UAH, cardId = tatra, categoryId = cat, eur = 2000, uah = 100_000, rate = 500_000)
            .copy(rateProvisional = true))
        dao.insert(tx(TxType.EXPENSE, 100_000, Currency.UAH, cardId = tatra, categoryId = cat, uah = 100_000))
        val a = dao.cardFlows(tatra)
        assertEquals(-650L, a.adjustmentMinor)
        assertEquals(1, a.provisionalRows)
        assertEquals(1, a.rowsWithoutRate)
        assertEquals(3240L, a.expenseMinor)
        assertEquals(1, a.convertedRows)
        assertEquals(t + 20, a.lastAdjustmentAt)
        val o = dao.observeCardFlows(tatra).first()
        assertEquals(a, o)
        val m = dao.cardFlows(mono)
        assertEquals(777L, m.adjustmentMinor)
        assertEquals(0, m.provisionalRows)
        assertEquals(0L, m.expenseMinor)
        assertEquals(t + 99, m.lastAdjustmentAt)
        val none = dao.cardFlows(12345)
        assertEquals(0L, none.adjustmentMinor)
        assertEquals(null, none.lastAdjustmentAt)
    }

    private val CardFlowZero = listOf(0L, 0L, 0L, 0L)

    @Test fun `month sums exclude NULL snapshots and other months`() = runBlocking {
        val cat = TestDb.categoryId(db, "Potraviny")
        val cat2 = TestDb.categoryId(db, "Doprava")
        val inc = TestDb.categoryId(db, "Štipendium")
        val dao = db.transactionDao()
        val from = 1000L
        val to = 2000L
        dao.insert(tx(TxType.EXPENSE, 1000, at = 1000, categoryId = cat, eur = 1000, uah = 50_000))
        dao.insert(tx(TxType.EXPENSE, 500, at = 1999, categoryId = cat, eur = 500, uah = 25_000))
        dao.insert(tx(TxType.EXPENSE, 700, at = 1500, categoryId = cat2, eur = 700, uah = 35_000))
        dao.insert(tx(TxType.EXPENSE, 9999, Currency.UAH, at = 1500, categoryId = cat)) // NULL snapshots
        dao.insert(tx(TxType.EXPENSE, 4444, at = 2000, categoryId = cat, eur = 4444, uah = 1)) // outside
        dao.insert(tx(TxType.EXPENSE, 4444, at = 999, categoryId = cat, eur = 4444, uah = 1)) // outside
        dao.insert(tx(TxType.INCOME, 30_000, at = 1200, categoryId = inc, eur = 30_000, uah = 1_500_000))
        dao.insert(tx(TxType.TRANSFER, 8000, at = 1200, eur = null))

        assertEquals(2200L, dao.sum(TxType.EXPENSE, Currency.EUR, from, to))
        assertEquals(110_000L, dao.sum(TxType.EXPENSE, Currency.UAH, from, to))
        assertEquals(30_000L, dao.sum(TxType.INCOME, Currency.EUR, from, to))
        assertEquals(0L, dao.sum(TxType.EXPENSE, Currency.EUR, 5000, 6000))
        assertEquals(1, dao.excludedCount(Currency.EUR, from, to))

        val slices = dao.categorySums(Currency.EUR, from, to)
        assertEquals(listOf("Potraviny" to 1500L, "Doprava" to 700L), slices.map { it.name to it.amountMinor })
        assertEquals(cat, slices[0].categoryId)
    }

    @Test fun `rows without rate and latest rate before a date`() = runBlocking {
        val cat = TestDb.categoryId(db, "Potraviny")
        val dao = db.transactionDao()
        dao.insert(tx(TxType.EXPENSE, 100, Currency.UAH, categoryId = cat))
        dao.insert(tx(TxType.EXPENSE, 200, Currency.UAH, categoryId = cat, eur = 4, uah = 200, rate = 500_000))
        dao.insert(tx(TxType.TRANSFER, 300))
        assertEquals(listOf(100L), dao.getRowsWithoutRate().map { it.amountMinor })

        val r = db.exchangeRateDao()
        val d = LocalDate.of(2026, 9, 20)
        assertNull(r.latest())
        r.upsert(ExchangeRateEntity(d, 500_000))
        r.upsert(ExchangeRateEntity(d.plusDays(1), 510_000))
        r.upsert(ExchangeRateEntity(d, 505_000)) // REPLACE
        assertEquals(505_000L, r.getByDate(d)?.uahPerEurX10000)
        assertEquals(d.plusDays(1), r.latestBefore(d.plusDays(2))?.rateDate)
        assertEquals(d, r.latestBefore(d.plusDays(1))?.rateDate)
        assertNull(r.latestBefore(d))
        assertEquals(d.plusDays(1), r.latest()?.rateDate)
    }
}

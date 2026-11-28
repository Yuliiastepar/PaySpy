package sk.payspy.data.rates

import androidx.work.WorkManager
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import androidx.work.Configuration
import androidx.work.testing.WorkManagerTestInitHelper
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import sk.payspy.data.db.PaySpyDatabase
import sk.payspy.data.db.entity.ExchangeRateEntity
import sk.payspy.data.db.entity.TransactionEntity
import sk.payspy.domain.Currency
import sk.payspy.domain.TxSource
import sk.payspy.domain.TxType
import sk.payspy.testutil.FakeRateSource
import sk.payspy.testutil.MutableClock
import sk.payspy.testutil.TestDb

@RunWith(RobolectricTestRunner::class)
class RateSyncTest {
    private lateinit var db: PaySpyDatabase
    private val zone = ZoneId.of("Europe/Bratislava")
    private val d = LocalDate.of(2026, 9, 20)
    private val d1 = d.plusDays(1)
    private val today = LocalDate.of(2026, 9, 25)
    private val clock = MutableClock(today.atTime(10, 0).atZone(zone).toInstant(), zone)
    private val source = FakeRateSource()
    private lateinit var repo: RateRepository

    private fun ms(date: LocalDate) = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(ctx, Configuration.Builder().build())
        db = TestDb.create()
        repo = RateRepository(
            RateResolver(db.exchangeRateDao(), source, clock), db.exchangeRateDao(), db.transactionDao(),
            clock, WorkManager.getInstance(ctx),
        )
    }

    @After fun tearDown() { db.close() }

    private suspend fun expense(
        date: LocalDate, amount: Long, cur: Currency = Currency.UAH, rate: Long? = null,
        provisional: Boolean = false, rateDate: LocalDate? = null,
    ): Long {
        val cat = TestDb.categoryId(db, "Nezaradené")
        val s = if (rate != null) sk.payspy.domain.MoneyMath.snapshots(amount, cur, rate) else null
        return db.transactionDao().insert(
            TransactionEntity(
                type = TxType.EXPENSE, source = TxSource.MANUAL, occurredAt = ms(date),
                createdAt = ms(date), categoryId = cat, amountMinor = amount, currency = cur,
                amountEurMinor = s?.eurMinor ?: if (cur == Currency.EUR) amount else null,
                amountUahMinor = s?.uahMinor ?: if (cur == Currency.UAH) amount else null,
                rateX10000 = rate, rateDate = if (rate != null) (rateDate ?: date) else null,
                rateProvisional = provisional,
            )
        )
    }

    @Test fun `F3-07a fills rows without rate after network returns`() = runBlocking {
        source.online = false
        val id = expense(d, 100000)
        assertTrue(repo.syncPending().isFailure)
        assertNull(db.transactionDao().getById(id)!!.rateX10000)

        source.online = true
        source.rates[d] = 500000
        assertTrue(repo.syncPending().isSuccess)
        val row = db.transactionDao().getById(id)!!
        assertEquals(500000L, row.rateX10000)
        assertEquals(d, row.rateDate)
        assertEquals(2000L, row.amountEurMinor)
        assertEquals(100000L, row.amountUahMinor)
    }

    @Test fun `a future-dated row without a rate leaves syncPending successful and unchanged, and is filled once its date has come`() = runBlocking {
        val future = today.plusDays(3)
        val id = expense(future, 100000)
        assertTrue(repo.syncPending().isSuccess)
        val row = db.transactionDao().getById(id)!!
        assertNull(row.rateX10000); assertNull(row.rateDate); assertNull(row.amountEurMinor)
        assertEquals(false, row.rateProvisional)

        clock.set(future.atTime(10, 0).atZone(zone).toInstant())
        source.rates[future] = 500000
        assertTrue(repo.syncPending().isSuccess)
        val filled = db.transactionDao().getById(id)!!
        assertEquals(500000L, filled.rateX10000); assertEquals(future, filled.rateDate)
        assertEquals(2000L, filled.amountEurMinor)
    }

    @Test fun `a future-dated row is skipped while a past row without rate still makes sync fail`() = runBlocking {
        expense(today.plusDays(3), 100000)
        val past = expense(d, 100000)
        assertTrue(repo.syncPending().isFailure)
        assertNull(db.transactionDao().getById(past)!!.rateX10000)
    }

    @Test fun `F3-05 sync does not touch rows with a rate`() = runBlocking {
        val a = expense(d, 100000, rate = 500000)
        val b = expense(d1, 100000, rate = 510000)
        source.rates[today] = 600000
        source.rates[d] = 999999
        assertTrue(repo.syncPending().isSuccess)
        val ra = db.transactionDao().getById(a)!!
        val rb = db.transactionDao().getById(b)!!
        assertEquals(500000L, ra.rateX10000); assertEquals(2000L, ra.amountEurMinor)
        assertEquals(510000L, rb.rateX10000); assertEquals(1961L, rb.amountEurMinor)
        assertEquals(600000L, db.exchangeRateDao().getByDate(today)?.uahPerEurX10000)
    }

    @Test fun `EUR row gets UAH snapshot and fallback rate keeps its own date`() = runBlocking {
        val id = expense(d.plusDays(2), 1240, Currency.EUR)
        db.exchangeRateDao().upsert(ExchangeRateEntity(d1, 500000))
        assertTrue(repo.syncPending().isSuccess)
        val row = db.transactionDao().getById(id)!!
        assertEquals(500000L, row.rateX10000)
        assertEquals(d1, row.rateDate)
        assertEquals(false, row.rateProvisional)
        assertEquals(1240L, row.amountEurMinor)
        assertEquals(62000L, row.amountUahMinor)
    }

    @Test fun `syncPending fetches today and tomorrow and latestCached sees them`() = runBlocking {
        assertNull(repo.latestCached())
        source.rates[today] = 520000
        repo.syncPending()
        assertTrue(source.fetchedDates.containsAll(listOf(today, today.plusDays(1))))
        assertEquals(RateLookup.Found(today, 520000, false), repo.latestCached())
    }

    @Test fun `stale sync write never replaces a rate stored meanwhile`() = runBlocking {
        val id = expense(d, 100000)
        source.rates[d] = 999999
        source.onFetch = { day ->
            if (day == d) {
                // another worker stored a fallback rate while this fetch was in flight
                val cur = db.transactionDao().getById(id)!!
                val s = sk.payspy.domain.MoneyMath.snapshots(100000, Currency.UAH, 480000)
                db.transactionDao().update(
                    cur.copy(rateX10000 = 480000, rateDate = d.minusDays(1),
                        amountEurMinor = s.eurMinor, amountUahMinor = s.uahMinor)
                )
            }
        }
        assertTrue(repo.syncPending().isSuccess)
        val row = db.transactionDao().getById(id)!!
        assertEquals(480000L, row.rateX10000)
        assertEquals(d.minusDays(1), row.rateDate)
    }

    @Test fun `concurrent amount edit survives and snapshots follow the current amount`() = runBlocking {
        val id = expense(d, 100000)
        val other = TestDb.categoryId(db, "Potraviny")
        source.rates[d] = 500000
        var edited = false
        source.onFetch = { day ->
            if (day == d && !edited) {
                edited = true
                val cur = db.transactionDao().getById(id)!!
                db.transactionDao().update(
                    cur.copy(amountMinor = 250000, amountUahMinor = 250000, categoryId = other, note = "edited")
                )
            }
        }
        assertTrue(repo.syncPending().isSuccess)
        val row = db.transactionDao().getById(id)!!
        assertEquals(250000L, row.amountMinor)
        assertEquals(other, row.categoryId)
        assertEquals("edited", row.note)
        assertEquals(500000L, row.rateX10000)
        assertEquals(5000L, row.amountEurMinor)
        assertEquals(250000L, row.amountUahMinor)
    }

    @Test fun `applyFinalRate is a no-op when a final rate exists`() = runBlocking {
        val id = expense(d, 100000, rate = 500000)
        val n = db.transactionDao().applyFinalRate(id, 1, d, 1, 1, ms(d), 100000, Currency.UAH)
        assertEquals(0, n)
        assertEquals(500000L, db.transactionDao().getById(id)!!.rateX10000)
    }

    @Test fun `R6 sync writes nothing when NBU fails even if an earlier rate is cached`() = runBlocking {
        db.exchangeRateDao().upsert(ExchangeRateEntity(d.minusDays(1), 490000))
        source.online = false
        val id = expense(d, 100000)
        assertTrue(repo.syncPending().isFailure)
        val row = db.transactionDao().getById(id)!!
        assertNull(row.rateX10000); assertNull(row.rateDate); assertNull(row.amountEurMinor)
        assertEquals(false, row.rateProvisional)
    }

    @Test fun `F3-07b provisional rate is replaced by the payment day rate and other columns are unchanged`() = runBlocking {
        val id = expense(d, 100000, rate = 490000, provisional = true, rateDate = d.minusDays(1))
        db.transactionDao().getById(id)!!.let { db.transactionDao().update(it.copy(note = "poznámka", merchant = "Tesco")) }
        val before = db.transactionDao().getById(id)!!
        source.rates[d] = 500000
        assertTrue(repo.syncPending().isSuccess)
        val row = db.transactionDao().getById(id)!!
        assertEquals(500000L, row.rateX10000); assertEquals(d, row.rateDate)
        assertEquals(false, row.rateProvisional)
        assertEquals(2000L, row.amountEurMinor); assertEquals(100000L, row.amountUahMinor)
        assertEquals(before.amountMinor, row.amountMinor)
        assertEquals(before.categoryId, row.categoryId)
        assertEquals("poznámka", row.note)
        assertEquals("Tesco", row.merchant)
    }

    @Test fun `provisional rate stays and sync fails while NBU is unreachable`() = runBlocking {
        val id = expense(d, 100000, rate = 490000, provisional = true, rateDate = d.minusDays(1))
        source.online = false
        assertTrue(repo.syncPending().isFailure)
        val row = db.transactionDao().getById(id)!!
        assertEquals(490000L, row.rateX10000); assertEquals(d.minusDays(1), row.rateDate)
        assertEquals(true, row.rateProvisional)
        assertEquals(2041L, row.amountEurMinor)
    }

    @Test fun `provisional rate becomes final earlier-day rate when NBU says the day has no rate`() = runBlocking {
        val day = d.plusDays(1) // no rate published for it
        val id = expense(day, 100000, rate = 470000, provisional = true, rateDate = d.minusDays(5))
        source.rates[d] = 500000
        assertTrue(repo.syncPending().isSuccess)
        val row = db.transactionDao().getById(id)!!
        assertEquals(500000L, row.rateX10000); assertEquals(d, row.rateDate)
        assertEquals(false, row.rateProvisional)
    }

    @Test fun `a final rate is never touched, a stale provisional write does not replace a final rate stored meanwhile`() = runBlocking {
        val id = expense(d, 100000, rate = 490000, provisional = true, rateDate = d.minusDays(1))
        source.rates[d] = 999999
        source.onFetch = { day ->
            if (day == d) {
                val cur = db.transactionDao().getById(id)!!
                val s = sk.payspy.domain.MoneyMath.snapshots(100000, Currency.UAH, 480000)
                db.transactionDao().update(
                    cur.copy(rateX10000 = 480000, rateDate = d, rateProvisional = false,
                        amountEurMinor = s.eurMinor, amountUahMinor = s.uahMinor)
                )
            }
        }
        assertTrue(repo.syncPending().isSuccess)
        val row = db.transactionDao().getById(id)!!
        assertEquals(480000L, row.rateX10000)
    }

    @Test fun `race guard - date edited during the fetch gets the new date's rate, not the old one`() = runBlocking {
        val id = expense(d, 100000)
        source.rates[d] = 500000
        source.rates[d1] = 510000
        var edited = false
        source.onFetch = { day ->
            if (day == d && !edited) {
                edited = true
                val cur = db.transactionDao().getById(id)!!
                db.transactionDao().update(cur.copy(occurredAt = ms(d1)))
            }
        }
        assertTrue(repo.syncPending().isSuccess)
        val row = db.transactionDao().getById(id)!!
        assertEquals(ms(d1), row.occurredAt)
        assertEquals(510000L, row.rateX10000); assertEquals(d1, row.rateDate)
        assertEquals(1961L, row.amountEurMinor)
    }

    @Test fun `race guard - row changed to TRANSFER during the fetch gets no rate`() = runBlocking {
        val id = expense(d, 100000)
        source.rates[d] = 500000
        source.onFetch = { day ->
            if (day == d) {
                val cur = db.transactionDao().getById(id)!!
                db.transactionDao().update(cur.copy(type = TxType.TRANSFER, categoryId = null))
            }
        }
        assertTrue(repo.syncPending().isSuccess)
        val row = db.transactionDao().getById(id)!!
        assertEquals(TxType.TRANSFER, row.type)
        assertNull(row.rateX10000); assertNull(row.rateDate)
        assertNull(row.amountEurMinor)
    }

    @Test fun `race guard - retries are limited and exhausting them reports failure`() = runBlocking {
        val id = expense(d, 100000)
        source.rates[d.minusDays(1)] = 500000 // no rate for d itself, so every attempt fetches d again (hook fires)
        var amount = 100000L
        source.onFetch = { day ->
            if (day == d) {
                amount += 1000
                val cur = db.transactionDao().getById(id)!!
                db.transactionDao().update(cur.copy(amountMinor = amount, amountUahMinor = amount))
            }
        }
        val result = repo.syncPending()
        assertTrue(result.isFailure)
        assertNull(db.transactionDao().getById(id)!!.rateX10000)
    }

    @Test fun `one failing row does not stop the others`() = runBlocking {
        val bad = expense(d, 100000)
        val good = expense(d1, 100000)
        source.rates[d] = 500000
        source.rates[d1] = 510000
        source.onFetch = { day -> if (day == d) throw IllegalStateException("boom") }
        assertTrue(repo.syncPending().isFailure)
        assertNull(db.transactionDao().getById(bad)!!.rateX10000)
        assertEquals(510000L, db.transactionDao().getById(good)!!.rateX10000)
    }

    @Test fun `unresolved row does not stop the others`() = runBlocking {
        val none = expense(d.minusDays(30), 100000) // NBU has no rate for 8 days back: unresolved
        val good = expense(d1, 100000)
        source.rates[d1] = 510000
        assertTrue(repo.syncPending().isFailure)
        assertNull(db.transactionDao().getById(none)!!.rateX10000)
        assertEquals(510000L, db.transactionDao().getById(good)!!.rateX10000)
    }

    @Test fun `enqueue and schedule do not throw`() {
        repo.enqueueSyncNow()
        repo.schedulePeriodic()
    }

    @Test fun `F10-11 sync ignores an ADJUSTMENT row and does not count it as unresolved`() = runBlocking {
        val card = TestDb.addCard(db, "Tatra", Currency.EUR, 10_000)
        val adj = TransactionEntity(
            type = TxType.ADJUSTMENT, source = TxSource.MANUAL, occurredAt = clock.millis(), createdAt = clock.millis(),
            cardId = card, amountMinor = -1000, currency = Currency.EUR,
        )
        val id = db.transactionDao().insert(adj)
        source.online = false
        assertTrue(repo.syncPending().isSuccess)
        source.online = true
        source.rates[today] = 500000
        assertTrue(repo.syncPending().isSuccess)
        assertEquals(adj.copy(id = id), db.transactionDao().getById(id))
    }
}

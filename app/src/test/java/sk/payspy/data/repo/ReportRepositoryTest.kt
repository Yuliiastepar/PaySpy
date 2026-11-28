package sk.payspy.data.repo

import java.time.LocalDate
import java.time.YearMonth
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import sk.payspy.domain.BalanceSign
import sk.payspy.domain.Currency
import sk.payspy.domain.MonthReport
import sk.payspy.testutil.RepoFixture
import sk.payspy.testutil.T6Fixture

@RunWith(RobolectricTestRunner::class)
class ReportRepositoryTest {
    private lateinit var f: RepoFixture
    private val sep = YearMonth.of(2026, 9)

    @Before fun setUp() { f = RepoFixture() }
    @After fun tearDown() { f.close() }

    private suspend fun rep(m: YearMonth = sep): MonthReport = f.report.observeMonth(m).first()

    @Test fun `F6-01 T6 September`() = runBlocking {
        T6Fixture(f).insert()
        val r = rep()
        assertEquals(45_050L, r.incomeMinor)
        assertEquals(18_600L, r.expenseMinor)
        assertEquals(26_450L, r.balanceMinor)
        assertEquals(BalanceSign.POSITIVE, r.sign)
        assertFalse(r.approximate)
        assertEquals(0, r.excludedWithoutRate)
    }

    @Test fun `F6-02 extra expense 500 makes the balance negative`() = runBlocking {
        val t6 = T6Fixture(f).insert()
        t6.expense(LocalDate.of(2026, 9, 20), 50_000, "Zábava")
        val r = rep()
        assertEquals(68_600L, r.expenseMinor)
        assertEquals(-23_550L, r.balanceMinor)
        assertEquals(BalanceSign.NEGATIVE, r.sign)
    }

    @Test fun `F6-03 equal income and expense is ZERO`() = runBlocking {
        val t6 = T6Fixture(f)
        t6.insert()
        val m = YearMonth.of(2026, 7)
        t6.income(LocalDate.of(2026, 7, 3), 10_000, "Brigáda")
        t6.expense(LocalDate.of(2026, 7, 4), 10_000, "Zábava")
        val r = rep(m)
        assertEquals(10_000L, r.incomeMinor); assertEquals(10_000L, r.expenseMinor)
        assertEquals(0L, r.balanceMinor)
        assertEquals(BalanceSign.ZERO, r.sign)
    }

    @Test fun `F6-04 empty month`() = runBlocking {
        T6Fixture(f).insert()
        val r = rep(YearMonth.of(2026, 11))
        assertEquals(0L, r.incomeMinor); assertEquals(0L, r.expenseMinor); assertEquals(0L, r.balanceMinor)
        assertEquals(BalanceSign.ZERO, r.sign)
        assertEquals(0L, r.avgDailyExpenseMinor)
        assertTrue(r.slices.isEmpty()); assertNull(r.largest)
    }

    @Test fun `F6-05 stored snapshot is used when today's rate changes`() = runBlocking {
        val t6 = T6Fixture(f).insert()
        f.source.rates[LocalDate.of(2026, 9, 14)] = 500_000
        t6.expense(LocalDate.of(2026, 9, 14), 100_000, "Zábava", Currency.UAH)
        val before = rep()
        assertEquals(20_600L, before.expenseMinor)
        assertEquals(24_450L, before.balanceMinor)
        assertTrue(before.approximate)
        f.cache(f.today, 600_000)
        f.source.rates[f.today] = 600_000
        val after = rep()
        assertEquals(20_600L, after.expenseMinor)
        assertEquals(24_450L, after.balanceMinor)
    }

    @Test fun `F6-06 cents add up exactly`() = runBlocking {
        val t6 = T6Fixture(f)
        t6.insert()
        val jan = YearMonth.of(2026, 1)
        repeat(3) { t6.expense(LocalDate.of(2026, 1, 5), 10, "Zábava") }
        assertEquals(30L, rep(jan).expenseMinor)
        val feb = YearMonth.of(2026, 2)
        repeat(1000) { t6.expense(LocalDate.of(2026, 2, 5), 1, "Zábava") }
        assertEquals(1000L, rep(feb).expenseMinor)
    }

    @Test fun `F6-07 flow emits new values after update and delete`() = runBlocking {
        val t6 = T6Fixture(f).insert()
        val seen = java.util.Collections.synchronizedList(mutableListOf<MonthReport>())
        val job = launch(Dispatchers.IO) { f.report.observeMonth(sep).collect { seen += it } }
        awaitUntil { seen.lastOrNull()?.expenseMinor == 18_600L }
        f.tx.update(t6.doprava, TxInput(
            sk.payspy.domain.TxType.EXPENSE, LocalDate.of(2026, 9, 10), 5_500, Currency.EUR, t6.tatra,
            categoryId = f.cat("Doprava"), merchant = null, note = null,
        ))
        awaitUntil { seen.lastOrNull()?.expenseMinor == 19_600L }
        assertEquals(25_450L, seen.last().balanceMinor)
        f.tx.delete(t6.doprava)
        awaitUntil { seen.lastOrNull()?.expenseMinor == 14_100L }
        assertEquals(30_950L, seen.last().balanceMinor)
        job.cancel()
    }

    private suspend fun awaitUntil(cond: () -> Boolean) {
        withTimeout(10_000) { while (!cond()) kotlinx.coroutines.delay(10) }
    }

    @Test fun `F6-08 switching months`() = runBlocking {
        T6Fixture(f).insert()
        val aug = rep(YearMonth.of(2026, 8))
        assertEquals(100_000L, aug.incomeMinor); assertEquals(0L, aug.expenseMinor)
        assertEquals(100_000L, aug.balanceMinor); assertEquals(BalanceSign.POSITIVE, aug.sign)
        val sepR = rep()
        assertEquals(45_050L, sepR.incomeMinor); assertEquals(18_600L, sepR.expenseMinor)
        assertEquals(26_450L, sepR.balanceMinor)
    }

    @Test fun `F6-09 average daily expense past and current month`() = runBlocking {
        val t6 = T6Fixture(f).insert()
        assertEquals(744L, rep().avgDailyExpenseMinor)               // today = 25.9. -> September is current: 186,00 / 25
        f.clock.set(ZonedDateTime.of(2026, 10, 25, 10, 0, 0, 0, f.zone).toInstant())
        assertEquals(620L, rep().avgDailyExpenseMinor)               // past month: 186,00 / 30
        // October: 50,00 (2.10., T6) + 125,00 (20.10.) = 175,00 / 25 = 7,00
        t6.expense(LocalDate.of(2026, 10, 20), 12_500, "Zábava")
        assertEquals(700L, rep(YearMonth.of(2026, 10)).avgDailyExpenseMinor)
    }

    @Test fun `F6-10 largest category`() = runBlocking {
        T6Fixture(f).insert()
        val r = rep()
        assertEquals("Bývanie a účty", r.largest!!.name)
        assertEquals(65, r.largest!!.percent)
        assertEquals(listOf("Bývanie a účty", "Doprava", "Potraviny"), r.slices.map { it.name })
        assertEquals(2_100L, r.slices[2].amountMinor)
    }

    @Test fun `F3-08 report in UAH base uses stored snapshots offline`() = runBlocking {
        val card = f.card("Tatra", Currency.EUR)
        val uah = f.card("mono", Currency.UAH)
        f.cache(f.d, 500_000)
        f.source.rates[f.d] = 500_000
        val cat = f.cat("Potraviny")
        f.tx.addManual(TxInput(sk.payspy.domain.TxType.EXPENSE, f.d, 100_000, Currency.UAH, uah, categoryId = cat, merchant = null, note = null))
        f.tx.addManual(TxInput(sk.payspy.domain.TxType.EXPENSE, f.d, 1_240, Currency.EUR, card, categoryId = cat, merchant = null, note = null))
        f.source.online = false
        f.settings.setBaseCurrency(Currency.UAH)
        val r = rep()
        assertEquals(Currency.UAH, r.base)
        assertEquals(162_000L, r.expenseMinor)   // 1 000,00 + 620,00
        assertTrue(r.approximate)
        assertEquals(0, r.excludedWithoutRate)
    }

    @Test fun `F10-02 an adjustment never enters the November report`() = runBlocking {
        f.clock.set(java.time.LocalDate.of(2026, 11, 23).atTime(10, 0).atZone(f.zone).toInstant())
        val tatra = f.card("Tatra", Currency.EUR, 10_000)
        f.cards.correctBalance(tatra, 9_000)
        val r = rep(YearMonth.of(2026, 11))
        assertEquals(0L, r.incomeMinor)
        assertEquals(0L, r.expenseMinor)
        assertEquals(0L, r.balanceMinor)
        assertEquals(BalanceSign.ZERO, r.sign)
        assertTrue(r.slices.isEmpty())
        assertEquals(0L, r.avgDailyExpenseMinor)
        assertEquals(0, r.excludedWithoutRate)
        assertFalse(r.approximate)
    }
}

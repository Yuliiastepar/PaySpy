package sk.payspy.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import sk.payspy.data.repo.TxInput
import sk.payspy.domain.CategoryKind
import sk.payspy.domain.Currency
import sk.payspy.domain.TxType
import sk.payspy.testutil.RepoFixture
import sk.payspy.ui.report.ReportViewModel
import sk.payspy.ui.settings.CategoriesViewModel
import sk.payspy.ui.settings.RateDownload
import sk.payspy.ui.settings.rateDownloadOf
import sk.payspy.data.rates.SyncNowStatus
import androidx.work.WorkInfo
import sk.payspy.ui.settings.RulesViewModel
import sk.payspy.ui.settings.SettingsViewModel

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class SettingsViewModelTest {
    private lateinit var f: RepoFixture
    private val viewModels = mutableListOf<ViewModel>()

    @Before fun setUp() { Dispatchers.setMain(UnconfinedTestDispatcher()); f = RepoFixture() }
    @After fun tearDown() {
        runBlocking { viewModels.forEach { it.viewModelScope.coroutineContext[Job]?.cancelAndJoin() } }
        viewModels.clear()
        f.close(); Dispatchers.resetMain()
    }

    private fun <T : ViewModel> T.track() = also { viewModels += it }
    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    @Test fun `F3-08 switching the base in Settings updates the report state offline`() = await {
        val card = f.card("Tatra", Currency.EUR)
        val uah = f.card("monobank", Currency.UAH)
        f.cache(f.d, 500_000)
        f.source.rates[f.d] = 500_000
        val cat = f.cat("Potraviny")
        f.tx.addManual(TxInput(TxType.EXPENSE, f.d, 100_000, Currency.UAH, uah, categoryId = cat, merchant = null, note = null))
        f.tx.addManual(TxInput(TxType.EXPENSE, f.d, 1_240, Currency.EUR, card, categoryId = cat, merchant = null, note = null))
        f.source.online = false

        val report = ReportViewModel(f.report, f.clock).track()
        val settings = SettingsViewModel(f.settings, f.rateRepository).track()
        val eur = report.uiState.first { it.report?.base == Currency.EUR && it.report.month.monthValue == 9 }.report!!
        assertEquals(2_000L + 1_240L, eur.expenseMinor)

        settings.setBase(Currency.UAH)
        assertEquals(Currency.UAH, settings.uiState.first { it.base == Currency.UAH }.base)
        val uahReport = report.uiState.first { it.report?.base == Currency.UAH && it.report.month.monthValue == 9 }.report!!
        assertEquals(162_000L, uahReport.expenseMinor)     // 1 000,00 + 620,00
        assertEquals(0, uahReport.excludedWithoutRate)
    }

    @Test fun `rate download exposes the latest rate date and the button enqueues rate-sync-now`() = await {
        val settings = SettingsViewModel(f.settings, f.rateRepository).track()
        assertNull(settings.uiState.first().latestRateDate)
        f.cache(f.d, 500_000)
        assertEquals(f.d, settings.uiState.first { it.latestRateDate != null }.latestRateDate)

        assertTrue(!f.syncEnqueued())
        settings.downloadRates()
        assertTrue(f.syncEnqueued())
        // The test WorkManager never meets the CONNECTED constraint, so the work stays queued.
        assertEquals(RateDownload.WAITING, settings.uiState.first { it.download != RateDownload.IDLE }.download)
    }

    @Test fun `rate download queued for a connection shows waiting and keeps the button enabled`() {
        assertEquals(RateDownload.WAITING, rateDownloadOf(null))
        assertEquals(RateDownload.WAITING, rateDownloadOf(SyncNowStatus(WorkInfo.State.ENQUEUED, 0)))
        assertEquals(RateDownload.WAITING, rateDownloadOf(SyncNowStatus(WorkInfo.State.BLOCKED, 0)))
    }

    @Test fun `rate download that failed with a retry scheduled shows retrying`() {
        assertEquals(RateDownload.RETRYING, rateDownloadOf(SyncNowStatus(WorkInfo.State.ENQUEUED, 1)))
        assertEquals(RateDownload.RETRYING, rateDownloadOf(SyncNowStatus(WorkInfo.State.ENQUEUED, 3)))
    }

    @Test fun `rate download shows running only while the worker runs and done after success`() {
        assertEquals(RateDownload.RUNNING, rateDownloadOf(SyncNowStatus(WorkInfo.State.RUNNING, 0)))
        assertEquals(RateDownload.RUNNING, rateDownloadOf(SyncNowStatus(WorkInfo.State.RUNNING, 2)))
        assertEquals(RateDownload.DONE, rateDownloadOf(SyncNowStatus(WorkInfo.State.SUCCEEDED, 1)))
    }

    @Test fun `S5-03 categories ViewModel adds renames deletes and surfaces validation errors`() = await {
        val vm = CategoriesViewModel(f.categories).track()
        vm.add("Kino", CategoryKind.EXPENSE)
        val s1 = vm.uiState.first { s -> s.expense.any { it.name == "Kino" } }
        assertNull(s1.error)
        vm.add("Kino", CategoryKind.EXPENSE)                        // exact duplicate
        assertTrue(vm.uiState.first { it.error != null }.error!!.isNotBlank())
        val kino = s1.expense.first { it.name == "Kino" }
        vm.rename(kino.id, "Film")
        assertTrue(vm.uiState.first { s -> s.expense.any { it.name == "Film" } }.error == null)
        vm.delete(kino.id)
        assertTrue(vm.uiState.first { s -> s.expense.none { it.name == "Film" } }.income.isNotEmpty())
        val default = vm.uiState.first().expense.first { it.isDefault }
        vm.delete(default.id)
        assertTrue(vm.uiState.first { it.error != null }.expense.any { it.isDefault })
    }

    @Test fun `S5-03 rules ViewModel adds a rule with a normalised pattern and deletes it`() = await {
        val vm = RulesViewModel(f.rules, f.categories).track()
        f.categories.add("Plat2", CategoryKind.INCOME)
        val cat = f.cat("Potraviny")
        vm.add("  TESCO ", cat)
        val row = vm.uiState.first { it.rules.isNotEmpty() }.rules.single()
        assertEquals("tesco", row.pattern); assertEquals("Potraviny", row.categoryName)
        val cats = vm.uiState.first().categories
        assertTrue(cats.isNotEmpty())
        assertTrue(cats.all { it.kind == CategoryKind.EXPENSE })
        assertTrue(cats.any { it.id == cat })
        vm.delete(row.id)
        assertTrue(vm.uiState.first { it.rules.isEmpty() }.rules.isEmpty())
    }
}

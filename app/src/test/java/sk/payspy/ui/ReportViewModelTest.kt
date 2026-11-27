package sk.payspy.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import java.time.YearMonth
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
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import sk.payspy.domain.BalanceSign
import sk.payspy.testutil.RepoFixture
import sk.payspy.testutil.T6Fixture
import sk.payspy.ui.report.ReportViewModel

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ReportViewModelTest {
    private lateinit var f: RepoFixture
    private val viewModels = mutableListOf<ViewModel>()

    @Before fun setUp() { Dispatchers.setMain(UnconfinedTestDispatcher()); f = RepoFixture() }
    @After fun tearDown() {
        runBlocking { viewModels.forEach { it.viewModelScope.coroutineContext[Job]?.cancelAndJoin() } }
        viewModels.clear()
        f.close(); Dispatchers.resetMain()
    }

    private fun vm() = ReportViewModel(f.report, f.clock).also { viewModels += it }
    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    @Test fun `F6-08 month switching in the ViewModel shows August then September again`() = await {
        T6Fixture(f).insert()
        val vm = vm()
        val sep = vm.uiState.first { it.month == YearMonth.of(2026, 9) && it.report != null }.report!!
        assertEquals(45_050L, sep.incomeMinor); assertEquals(18_600L, sep.expenseMinor); assertEquals(26_450L, sep.balanceMinor)

        vm.previousMonth()
        val aug = vm.uiState.first { it.month == YearMonth.of(2026, 8) && it.report?.month == YearMonth.of(2026, 8) }.report!!
        assertEquals(100_000L, aug.incomeMinor); assertEquals(0L, aug.expenseMinor); assertEquals(100_000L, aug.balanceMinor)

        vm.nextMonth()
        val back = vm.uiState.first { it.month == YearMonth.of(2026, 9) && it.report?.month == YearMonth.of(2026, 9) }.report!!
        assertEquals(sep, back)
    }

    @Test fun `F6-01 ViewModel exposes BalanceSign for colouring`() = await {
        val t6 = T6Fixture(f).insert()
        val vm = vm()
        assertEquals(BalanceSign.POSITIVE, vm.uiState.first { it.report != null }.report!!.sign)

        t6.expense(LocalDate.of(2026, 9, 20), 50_000, "Nezaradené")                  // F6-02: -235,50
        val neg = vm.uiState.first { it.report?.sign == BalanceSign.NEGATIVE }.report!!
        assertEquals(-23_550L, neg.balanceMinor)

        vm.nextMonth()                                                               // October: only the 50,00 expense
        vm.nextMonth()                                                               // November: empty month, F6-04
        val empty = vm.uiState.first { it.report?.month == YearMonth.of(2026, 11) }.report!!
        assertEquals(BalanceSign.ZERO, empty.sign)
        assertEquals(0L, empty.balanceMinor)
    }
}

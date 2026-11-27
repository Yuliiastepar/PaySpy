package sk.payspy.ui.report

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Clock
import java.time.YearMonth
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import sk.payspy.data.repo.ReportRepository
import sk.payspy.domain.MonthReport

/** [report] is null until the first emission for [month]; [MonthReport.sign] drives the balance colour (6.8). */
data class ReportUiState(
    val month: YearMonth,
    val report: MonthReport? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ReportViewModel(reports: ReportRepository, clock: Clock) : ViewModel() {
    private val month = MutableStateFlow(YearMonth.now(clock))

    val uiState: StateFlow<ReportUiState> = month
        .flatMapLatest { m -> reports.observeMonth(m).map { ReportUiState(m, it) } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReportUiState(month.value))

    fun previousMonth() { month.value = month.value.minusMonths(1) }
    fun nextMonth() { month.value = month.value.plusMonths(1) }
}

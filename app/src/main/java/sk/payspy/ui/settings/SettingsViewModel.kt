package sk.payspy.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import sk.payspy.data.prefs.SettingsRepository
import sk.payspy.data.rates.RateRepository
import sk.payspy.data.rates.SyncNowStatus
import sk.payspy.domain.Currency

/**
 * Feedback for "Stiahnuť kurzy". Only [RUNNING] disables the button; tapping again in any other state is
 * safe because "rate-sync-now" is unique work with policy KEEP.
 */
enum class RateDownload {
    IDLE,
    /** Queued, waiting for a connection: "Čaká na pripojenie…". */
    WAITING,
    /** The worker is running now: "Sťahujem…". */
    RUNNING,
    /** A run failed and WorkManager has scheduled a retry: "Kurzy sa nepodarilo stiahnuť, skúsim znova.". */
    RETRYING,
    /** "Kurzy sú aktuálne.". */
    DONE,
    /** Terminal failure or cancellation, no retry scheduled. */
    FAILED,
}

/** Maps the "rate-sync-now" work to the Settings feedback; null means it was just enqueued. */
fun rateDownloadOf(status: SyncNowStatus?): RateDownload = when (status?.state) {
    null, WorkInfo.State.BLOCKED -> RateDownload.WAITING
    WorkInfo.State.ENQUEUED -> if (status.runAttemptCount > 0) RateDownload.RETRYING else RateDownload.WAITING
    WorkInfo.State.RUNNING -> RateDownload.RUNNING
    WorkInfo.State.SUCCEEDED -> RateDownload.DONE
    WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> RateDownload.FAILED
}

data class SettingsUiState(
    val base: Currency = Currency.EUR,
    /** Date of the latest cached NBU rate, null when the cache is empty. */
    val latestRateDate: LocalDate? = null,
    val download: RateDownload = RateDownload.IDLE,
)

/** Base currency (S5.2) and rate download (6.2). System status (access, battery) is read live by the screen. */
class SettingsViewModel(
    private val settings: SettingsRepository,
    private val rates: RateRepository,
) : ViewModel() {
    private val requested = MutableStateFlow(false)

    private val download = combine(requested, rates.observeSyncNowState()) { r, w ->
        if (!r) RateDownload.IDLE else rateDownloadOf(w)
    }

    val uiState: StateFlow<SettingsUiState> = combine(
        settings.baseCurrency, rates.observeLatestDate(), download,
    ) { base, latest, d -> SettingsUiState(base, latest, d) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    /** Changes only the preference; stored amounts and rates stay untouched (F3-08). */
    fun setBase(c: Currency) {
        viewModelScope.launch { settings.setBaseCurrency(c) }
    }

    /** "Stiahnuť kurzy": enqueues the unique "rate-sync-now" work (design 6.2); state is observed from WorkManager. */
    fun downloadRates() {
        requested.value = true
        rates.enqueueSyncNow()
    }
}

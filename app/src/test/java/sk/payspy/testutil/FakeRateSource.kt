package sk.payspy.testutil

import java.time.LocalDate
import sk.payspy.data.rates.FetchResult
import sk.payspy.data.rates.RateSource

/**
 * Returns Failed when [online] is false, NoRateForDate for a date missing from [rates], else Rate.
 * Counts fetch calls.
 */
class FakeRateSource(
    val rates: MutableMap<LocalDate, Long> = mutableMapOf(),
    var online: Boolean = true,
) : RateSource {
    var calls = 0
        private set
    val fetchedDates = mutableListOf<LocalDate>()

    /** Dates for which the source behaves as offline, whatever [online] says. */
    val failingDates = mutableSetOf<LocalDate>()

    /** Runs inside fetch (before the result is returned) to simulate concurrent writes during a slow lookup. */
    var onFetch: (suspend (LocalDate) -> Unit)? = null

    override suspend fun fetch(date: LocalDate): FetchResult {
        calls++
        onFetch?.invoke(date)
        fetchedDates += date
        if (!online || date in failingDates) return FetchResult.Failed
        return rates[date]?.let { FetchResult.Rate(it) } ?: FetchResult.NoRateForDate
    }
}

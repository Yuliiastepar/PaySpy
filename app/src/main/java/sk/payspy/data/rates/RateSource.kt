package sk.payspy.data.rates

import java.time.LocalDate

sealed interface FetchResult {
    /** NBU returned a positive rate for exactly this date. */
    data class Rate(val rateX10000: Long) : FetchResult
    /** NBU answered, but the list is empty (weekend, holiday, future date). */
    data object NoRateForDate : FetchResult
    /** HTTP error, timeout, no network, malformed JSON, rate <= 0. */
    data object Failed : FetchResult
}

interface RateSource {
    /** Never throws (except CancellationException). */
    suspend fun fetch(date: LocalDate): FetchResult
}

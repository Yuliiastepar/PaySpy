package sk.payspy.data.rates

import java.time.LocalDate
import kotlinx.coroutines.withTimeoutOrNull
import sk.payspy.data.db.dao.ExchangeRateDao
import sk.payspy.data.db.entity.ExchangeRateEntity

enum class NetworkPolicy { NONE, FAST /* the whole network part under withTimeoutOrNull(2_000); timeout = Failed */, FULL }

enum class Fallback {
    NEVER,           // no earlier-day rate at all
    IF_NO_RATE,      // only when NBU answered NoRateForDate -> final earlier-day rate
    ALSO_ON_FAILURE, // additionally, when NBU could not be reached -> provisional earlier-day rate from the cache
}

sealed interface RateLookup {
    data class Found(val date: LocalDate, val rateX10000: Long, val provisional: Boolean) : RateLookup
    data object None : RateLookup
}

class RateResolver(private val dao: ExchangeRateDao, private val source: RateSource) {

    /** Design 5.2. Step numbers in the comments refer to the algorithm in the design document. */
    suspend fun resolve(date: LocalDate, network: NetworkPolicy, fallback: Fallback): RateLookup {
        // 1) exact date in cache
        dao.getByDate(date)?.let { return RateLookup.Found(it.rateDate, it.uahPerEurX10000, false) }
        // 2) NONE counts as "not reached"
        if (network != NetworkPolicy.NONE) {
            val outcome = when (network) {
                NetworkPolicy.FAST -> withTimeoutOrNull(2_000) { networkPart(date, fallback) } // timeout = Failed
                else -> networkPart(date, fallback)
            }
            if (outcome is Outcome.Done) return outcome.lookup
        }
        return notReached(date, fallback)
    }

    private sealed interface Outcome {
        data class Done(val lookup: RateLookup) : Outcome
        data object NotReached : Outcome
    }

    /** Step 3. */
    private suspend fun networkPart(date: LocalDate, fallback: Fallback): Outcome =
        when (val r = source.fetch(date)) {
            is FetchResult.Rate -> {
                dao.upsert(ExchangeRateEntity(date, r.rateX10000))
                Outcome.Done(RateLookup.Found(date, r.rateX10000, false))
            }
            FetchResult.Failed -> Outcome.NotReached
            FetchResult.NoRateForDate ->
                if (fallback == Fallback.NEVER) Outcome.Done(RateLookup.None) else walkBack(date)
        }

    private suspend fun walkBack(date: LocalDate): Outcome {
        for (back in 1L..WALK_BACK_DAYS) {
            val d = date.minusDays(back)
            dao.getByDate(d)?.let {
                return Outcome.Done(RateLookup.Found(d, it.uahPerEurX10000, false))
            }
            when (val r = source.fetch(d)) {
                is FetchResult.Rate -> {
                    dao.upsert(ExchangeRateEntity(d, r.rateX10000))
                    return Outcome.Done(RateLookup.Found(d, r.rateX10000, false))
                }
                FetchResult.NoRateForDate -> Unit
                FetchResult.Failed -> return Outcome.NotReached
            }
        }
        return Outcome.NotReached // nothing within 7 days
    }

    /** Step 4. */
    private suspend fun notReached(date: LocalDate, fallback: Fallback): RateLookup {
        if (fallback == Fallback.ALSO_ON_FAILURE) {
            dao.latestBefore(date)?.let { return RateLookup.Found(it.rateDate, it.uahPerEurX10000, true) }
        }
        return RateLookup.None
    }

    companion object { const val WALK_BACK_DAYS = 7L }
}

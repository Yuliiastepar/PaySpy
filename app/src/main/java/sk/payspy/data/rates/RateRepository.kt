package sk.payspy.data.rates

import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import android.util.Log
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit
import sk.payspy.data.db.dao.ExchangeRateDao
import sk.payspy.data.db.dao.TransactionDao
import kotlinx.coroutines.CancellationException
import sk.payspy.domain.MoneyMath
import sk.payspy.domain.TxType

class RateRepository(
    private val resolver: RateResolver,
    private val dao: ExchangeRateDao,
    private val txDao: TransactionDao,
    private val clock: Clock,
    private val workManager: WorkManager,
) {
    suspend fun latestCached(): RateLookup.Found? =
        dao.latest()?.let { RateLookup.Found(it.rateDate, it.uahPerEurX10000, false) }

    /** Date of the latest cached rate, or null (Settings, "Stiahnuť kurzy"). */
    fun observeLatestDate(): Flow<LocalDate?> = dao.observeLatest().map { it?.rateDate }

    /**
     * Design 5.2/6.2. Fetches today's and tomorrow's rate (FULL, Fallback.NEVER; their absence is not a failure),
     * then resolves every EXPENSE/INCOME row with no rate or a provisional one, each independently: an exception
     * on one row is logged and counts as unresolved, it never stops the other rows. Failure = at least one row
     * is unresolved (the worker then retries). No earlier-day rate is ever written because NBU failed.
     */
    suspend fun syncPending(): Result<Unit> {
        val today = clock.instant().atZone(clock.zone).toLocalDate()
        for (day in listOf(today, today.plusDays(1))) {
            try {
                resolver.resolve(day, NetworkPolicy.FULL, Fallback.NEVER)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Rate prefetch for $day failed", e)
            }
        }
        val candidates = try {
            txDao.getRowsWithoutRate()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Result.failure(e)
        }
        var unresolved = 0
        for (candidate in candidates) {
            val ok = try {
                fillRow(candidate.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Rate sync of row ${candidate.id} failed", e)
                false
            }
            if (!ok) unresolved++
        }
        return if (unresolved == 0) Result.success(Unit)
        else Result.failure(IllegalStateException("$unresolved rows still without a final rate"))
    }

    /**
     * Resolves and stores the final rate for one row. After the (slow) lookup the row is written with one
     * conditional UPDATE guarded by id, type, date, amount, currency and "still pending", so a concurrent edit
     * is never overwritten and snapshots always match the stored amount. 0 rows changed -> re-read and retry
     * (at most [MAX_ATTEMPTS]). Returns true if the row needs nothing (any more), false if unresolved.
     */
    private suspend fun fillRow(id: Long): Boolean {
        repeat(MAX_ATTEMPTS) {
            val row = txDao.getById(id) ?: return true
            if (row.type != TxType.EXPENSE && row.type != TxType.INCOME) return true
            if (row.rateX10000 != null && !row.rateProvisional) return true
            val amount = row.amountMinor ?: return true
            val currency = row.currency ?: return true
            val date = Instant.ofEpochMilli(row.occurredAt).atZone(clock.zone).toLocalDate()
            val found = resolver.resolve(date, NetworkPolicy.FULL, Fallback.IF_NO_RATE)
            if (found !is RateLookup.Found) {
                // A future-dated row has no rate yet (design 1.3): skipped, not unresolved; a later sync picks it up.
                val today = clock.instant().atZone(clock.zone).toLocalDate()
                return date.isAfter(today)
            }
            val s = MoneyMath.snapshots(amount, currency, found.rateX10000)
            val changed = txDao.applyFinalRate(
                id, found.rateX10000, found.date, s.eurMinor!!, s.uahMinor!!, row.occurredAt, amount, currency,
            )
            if (changed > 0) return true
            // Lost a race: re-read; the row may be done, gone, or changed (retry).
        }
        return false
    }

    fun enqueueSyncNow() {
        val request = OneTimeWorkRequestBuilder<RateSyncWorker>().setConstraints(connected()).build()
        workManager.enqueueUniqueWork(SYNC_NOW, ExistingWorkPolicy.KEEP, request)
    }

    /** State and attempt count of the unique "rate-sync-now" work (null when none), for Settings feedback. */
    fun observeSyncNowState(): Flow<SyncNowStatus?> =
        workManager.getWorkInfosForUniqueWorkFlow(SYNC_NOW).map { infos ->
            infos.firstOrNull()?.let { SyncNowStatus(it.state, it.runAttemptCount) }
        }

    fun schedulePeriodic() {
        val request = PeriodicWorkRequestBuilder<RateSyncWorker>(24, TimeUnit.HOURS)
            .setConstraints(connected()).build()
        workManager.enqueueUniquePeriodicWork(SYNC_DAILY, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private fun connected() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    companion object {
        const val TAG = "RateRepository"
        const val MAX_ATTEMPTS = 3
        const val SYNC_NOW = "rate-sync-now"
        const val SYNC_DAILY = "rate-sync-daily"
    }
}

/** [runAttemptCount] > 0 on an ENQUEUED work means an earlier run returned retry and a new run is scheduled. */
data class SyncNowStatus(val state: androidx.work.WorkInfo.State, val runAttemptCount: Int)

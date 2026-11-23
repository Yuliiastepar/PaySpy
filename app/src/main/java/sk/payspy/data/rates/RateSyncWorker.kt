package sk.payspy.data.rates

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import sk.payspy.PaySpyApp

/** Gets its dependencies from the Application container; no custom WorkerFactory. */
class RateSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as PaySpyApp).container
        return if (container.rateRepository.syncPending().isSuccess) Result.success() else Result.retry()
    }
}

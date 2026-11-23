package sk.payspy.data.rates

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import sk.payspy.PaySpyApp
import sk.payspy.TestPaySpyApp
import sk.payspy.data.db.entity.TransactionEntity
import sk.payspy.domain.Currency
import sk.payspy.domain.TxSource
import sk.payspy.domain.TxType
import sk.payspy.testutil.TestDb

/**
 * Runs RateSyncWorker.doWork through the real `(applicationContext as PaySpyApp).container` lookup, against
 * [TestPaySpyApp] (fake rate source, in-memory DB). No test can reach the real NBU.
 */
@RunWith(RobolectricTestRunner::class)
class RateSyncWorkerTest {
    private val d = LocalDate.of(2026, 9, 20)
    private val app = ApplicationProvider.getApplicationContext<Context>() as TestPaySpyApp

    private suspend fun insertRow(): Long {
        val db = app.container.database
        val ms = d.atTime(12, 0).atZone(ZoneId.of("Europe/Bratislava")).toInstant().toEpochMilli()
        return db.transactionDao().insert(
            TransactionEntity(
                type = TxType.EXPENSE, source = TxSource.MANUAL, occurredAt = ms, createdAt = ms,
                categoryId = TestDb.categoryId(db, "Nezaradené"), amountMinor = 100000, currency = Currency.UAH,
                amountUahMinor = 100000,
            )
        )
    }

    private fun worker() = TestListenableWorkerBuilder<RateSyncWorker>(app).build()

    @Test fun `test application is used and its container has the fake source`() {
        assertTrue(app is PaySpyApp)
        assertTrue(app.container.rateSource === app.fakeRateSource)
    }

    @Test fun `doWork fills pending rows and returns success`() = runBlocking {
        val id = insertRow()
        app.fakeRateSource.rates[d] = 500000
        assertEquals(ListenableWorker.Result.success(), worker().doWork())
        val row = app.container.database.transactionDao().getById(id)!!
        assertEquals(500000L, row.rateX10000)
        assertEquals(2000L, row.amountEurMinor)
    }

    @Test fun `doWork returns retry when NBU fails and writes nothing`() = runBlocking {
        val id = insertRow()
        app.fakeRateSource.online = false
        assertEquals(ListenableWorker.Result.retry(), worker().doWork())
        assertNull(app.container.database.transactionDao().getById(id)!!.rateX10000)
    }
}

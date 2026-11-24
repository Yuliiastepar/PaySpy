package sk.payspy

import androidx.work.Configuration
import androidx.work.testing.WorkManagerTestInitHelper
import sk.payspy.testutil.FakeRateSource
import sk.payspy.testutil.TestDb

/**
 * Application used by every Robolectric test (src/test/resources/robolectric.properties). Its container uses a
 * [FakeRateSource] and an in-memory database, so no automated test can reach the real NBU, and
 * RateSyncWorker.doWork can be run against fakes while still getting its dependencies from
 * `(applicationContext as PaySpyApp).container` (design 5.2).
 */
class TestPaySpyApp : PaySpyApp() {
    val fakeRateSource = FakeRateSource()

    /**
     * PaySpyApp.onCreate calls schedulePeriodic(); the test WorkManager must exist before that, so no test
     * enqueues real work (design 1.5).
     */
    override fun onCreate() {
        WorkManagerTestInitHelper.initializeTestWorkManager(this, Configuration.Builder().build())
        super.onCreate()
    }

    override fun createContainer(): AppContainer =
        AppContainer(this, rateSourceFactory = { fakeRateSource }, databaseFactory = { TestDb.create(it) })
}

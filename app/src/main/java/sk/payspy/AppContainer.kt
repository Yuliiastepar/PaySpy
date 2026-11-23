package sk.payspy

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.WorkManager
import java.time.Clock
import sk.payspy.data.db.PaySpyDatabase
import sk.payspy.data.prefs.SettingsRepository
import sk.payspy.data.rates.NbuRateSource
import sk.payspy.data.rates.RateRepository
import sk.payspy.data.rates.RateResolver
import sk.payspy.data.rates.RateSource

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/**
 * Manual dependency wiring. Later steps add repositories and capture.
 * The factories exist so a test Application can supply a fake [RateSource] and an in-memory database;
 * production uses the defaults.
 */
class AppContainer(
    context: Context,
    rateSourceFactory: () -> RateSource = { NbuRateSource.create() },
    databaseFactory: (Context) -> PaySpyDatabase = { PaySpyDatabase.create(it) },
) {
    private val appContext = context.applicationContext

    val clock: Clock = Clock.systemDefaultZone()
    val database: PaySpyDatabase by lazy { databaseFactory(appContext) }
    val rateSource: RateSource by lazy { rateSourceFactory() }
    val rateResolver: RateResolver by lazy { RateResolver(database.exchangeRateDao(), rateSource) }
    val rateRepository: RateRepository by lazy {
        RateRepository(
            rateResolver, database.exchangeRateDao(), database.transactionDao(), clock,
            WorkManager.getInstance(appContext),
        )
    }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(appContext.settingsDataStore) }
}

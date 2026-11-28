package sk.payspy

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.WorkManager
import java.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import sk.payspy.capture.CaptureService
import sk.payspy.data.db.PaySpyDatabase
import sk.payspy.data.prefs.SettingsRepository
import sk.payspy.data.rates.NbuRateSource
import sk.payspy.data.rates.RateRepository
import sk.payspy.data.rates.RateResolver
import sk.payspy.data.rates.RateSource
import sk.payspy.data.repo.CardRepository
import sk.payspy.data.repo.CategoryRepository
import sk.payspy.data.repo.ReportRepository
import sk.payspy.data.repo.RuleRepository
import sk.payspy.data.repo.TransactionRepository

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

    /** Owned by the Application, so work started by the listener is not cancelled when the service unbinds (6.4). */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val database: PaySpyDatabase by lazy { databaseFactory(appContext) }
    val rateSource: RateSource by lazy { rateSourceFactory() }
    val rateResolver: RateResolver by lazy { RateResolver(database.exchangeRateDao(), rateSource, clock) }
    val rateRepository: RateRepository by lazy {
        RateRepository(
            rateResolver, database.exchangeRateDao(), database.transactionDao(), clock,
            WorkManager.getInstance(appContext),
        )
    }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(appContext.settingsDataStore) }
    val transactionRepository: TransactionRepository by lazy {
        TransactionRepository(database, rateResolver, rateRepository, settingsRepository, clock)
    }
    val cardRepository: CardRepository by lazy {
        CardRepository(database.cardDao(), database.transactionDao(), database.exchangeRateDao(), settingsRepository, database, clock)
    }
    val reportRepository: ReportRepository by lazy { ReportRepository(database.transactionDao(), settingsRepository, clock) }
    val categoryRepository: CategoryRepository by lazy { CategoryRepository(database) }
    val ruleRepository: RuleRepository by lazy { RuleRepository(database.merchantRuleDao(), database.categoryDao()) }
    val captureService: CaptureService by lazy {
        CaptureService(
            database, clock, rateResolver, rateRepository,
            database.merchantRuleDao(), database.cardDao(), database.transactionDao(),
        )
    }
}

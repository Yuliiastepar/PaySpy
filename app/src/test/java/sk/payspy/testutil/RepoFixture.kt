package sk.payspy.testutil

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import sk.payspy.data.db.PaySpyDatabase
import sk.payspy.data.db.entity.ExchangeRateEntity
import sk.payspy.data.prefs.SettingsRepository
import sk.payspy.data.rates.RateRepository
import sk.payspy.data.rates.RateResolver
import sk.payspy.data.repo.CardRepository
import sk.payspy.data.repo.CategoryRepository
import sk.payspy.data.repo.ReportRepository
import sk.payspy.data.repo.RuleRepository
import sk.payspy.data.repo.TransactionRepository
import sk.payspy.domain.Currency

/** Real repositories over an in-memory DB with a fake rate source, a mutable clock and a real DataStore file. */
class RepoFixture {
    val ctx: Context = ApplicationProvider.getApplicationContext()
    val zone: ZoneId = ZoneId.of("Europe/Bratislava")
    val d: LocalDate = LocalDate.of(2026, 9, 20)
    val today: LocalDate = LocalDate.of(2026, 9, 25)
    val clock = MutableClock(today.atTime(10, 0).atZone(zone).toInstant(), zone)
    val source = FakeRateSource()
    val db: PaySpyDatabase
    val settings: SettingsRepository
    val rateRepository: RateRepository
    val tx: TransactionRepository
    val cards: CardRepository
    val categories: CategoryRepository
    val rules: RuleRepository
    val report: ReportRepository

    init {
        WorkManagerTestInitHelper.initializeTestWorkManager(ctx, Configuration.Builder().build())
        db = TestDb.create(ctx)
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)) {
            File(ctx.cacheDir, "settings-${UUID.randomUUID()}.preferences_pb")
        }
        settings = SettingsRepository(store)
        val resolver = RateResolver(db.exchangeRateDao(), source, clock)
        rateRepository = RateRepository(
            resolver, db.exchangeRateDao(), db.transactionDao(), clock, WorkManager.getInstance(ctx),
        )
        tx = TransactionRepository(db, resolver, rateRepository, settings, clock)
        cards = CardRepository(db.cardDao(), db.transactionDao(), db.exchangeRateDao(), settings, db, clock)
        categories = CategoryRepository(db)
        rules = RuleRepository(db.merchantRuleDao(), db.categoryDao())
        report = ReportRepository(db.transactionDao(), settings, clock)
    }

    fun ms(date: LocalDate, hour: Int = 12) = date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    suspend fun cache(date: LocalDate, rate: Long) = db.exchangeRateDao().upsert(ExchangeRateEntity(date, rate))
    suspend fun card(name: String, currency: Currency, initial: Long = 0) = TestDb.addCard(db, name, currency, initial)
    suspend fun cat(name: String) = TestDb.categoryId(db, name)

    /** True if a "rate-sync-now" work request has been enqueued. */
    fun syncEnqueued(): Boolean =
        WorkManager.getInstance(ctx).getWorkInfosForUniqueWork(RateRepository.SYNC_NOW).get().isNotEmpty()

    fun close() = db.close()
}

package sk.payspy.data.repo

import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import sk.payspy.data.db.dao.TransactionDao
import sk.payspy.data.prefs.SettingsRepository
import sk.payspy.domain.MonthReport
import sk.payspy.domain.ReportCalculator
import sk.payspy.domain.TxType

/** Monthly report (6.8): combines the base-currency flow with the DB flows; TRANSFER/UNRECOGNIZED/ADJUSTMENT never count. */
class ReportRepository(
    private val txDao: TransactionDao,
    private val settings: SettingsRepository,
    private val clock: Clock,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeMonth(month: YearMonth): Flow<MonthReport> {
        val from = month.atDay(1).atStartOfDay(clock.zone).toInstant().toEpochMilli()
        val to = month.plusMonths(1).atDay(1).atStartOfDay(clock.zone).toInstant().toEpochMilli()
        return settings.baseCurrency.distinctUntilChanged().flatMapLatest { base ->
            combine(
                txDao.observeSum(TxType.INCOME, base, from, to),
                txDao.observeSum(TxType.EXPENSE, base, from, to),
                txDao.observeCategorySums(base, from, to),
                txDao.observeExcludedCount(base, from, to),
                txDao.observeConvertedCount(base, from, to),
            ) { income, expense, sums, excluded, converted ->
                ReportCalculator.build(
                    month, LocalDate.now(clock), base, income, expense,
                    sums.map { Triple(it.categoryId, it.name, it.amountMinor) }, excluded, converted > 0,
                )
            }
        }
    }
}

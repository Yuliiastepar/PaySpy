package sk.payspy.capture

import androidx.room.withTransaction
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import sk.payspy.data.db.PaySpyDatabase
import sk.payspy.data.db.dao.CardDao
import sk.payspy.data.db.dao.MerchantRuleDao
import sk.payspy.data.db.dao.TransactionDao
import sk.payspy.data.db.entity.TransactionEntity
import sk.payspy.data.rates.Fallback
import sk.payspy.data.rates.NetworkPolicy
import sk.payspy.data.rates.RateLookup
import sk.payspy.data.rates.RateRepository
import sk.payspy.data.rates.RateResolver
import sk.payspy.domain.CategoryKind
import sk.payspy.domain.CategoryMatcher
import sk.payspy.domain.MoneyMath
import sk.payspy.domain.NotificationParser
import sk.payspy.domain.ParseResult
import sk.payspy.domain.Rule
import sk.payspy.domain.TxSource
import sk.payspy.domain.TxType
import sk.payspy.domain.merchantKey

sealed interface CaptureOutcome {
    data class Saved(val id: Long, val type: TxType) : CaptureOutcome
    data object IgnoredPackage : CaptureOutcome
    data object Duplicate : CaptureOutcome
    data object Redelivery : CaptureOutcome
}

/** Capture pipeline, design 6.4 and 6.5. Uses no network: rates come from the cache only. */
class CaptureService(
    private val db: PaySpyDatabase,
    private val clock: Clock,
    private val rateResolver: RateResolver,
    private val rateRepository: RateRepository,
    private val ruleDao: MerchantRuleDao,
    private val cardDao: CardDao,
    private val txDao: TransactionDao,
) {
    suspend fun onNotification(pkg: String, title: String?, text: String?, postTime: Long): CaptureOutcome {
        if (pkg !in AllowedPackages.ALL) return CaptureOutcome.IgnoredPackage
        val outcome = mutex.withLock { db.withTransaction { process(title, text, postTime) } }
        if (outcome.needsSync) rateRepository.enqueueSyncNow()
        return outcome.result
    }

    private class Processed(val result: CaptureOutcome, val needsSync: Boolean = false)

    private suspend fun process(title: String?, text: String?, postTime: Long): Processed {
        if (txDao.countRedeliveries(postTime, title, text) > 0) return Processed(CaptureOutcome.Redelivery)

        val parsed = NotificationParser.parse(title, text)
        if (parsed !is ParseResult.Parsed) {
            val id = txDao.insert(
                TransactionEntity(
                    type = TxType.UNRECOGNIZED, source = TxSource.NOTIFICATION, occurredAt = postTime,
                    receivedAt = postTime, createdAt = clock.millis(), rawTitle = title, rawText = text,
                ),
            )
            return Processed(CaptureOutcome.Saved(id, TxType.UNRECOGNIZED))
        }

        val key = merchantKey(parsed.merchant)
        if (txDao.countDuplicates(parsed.currency, parsed.amountMinor, key, postTime) > 0) {
            return Processed(CaptureOutcome.Duplicate)
        }

        val rules = ruleDao.getAll().map { Rule(it.id, it.pattern, it.categoryId) }
        val categoryId = CategoryMatcher.match(key, rules)
            ?: checkNotNull(db.categoryDao().getDefault(CategoryKind.EXPENSE)) { "Missing default category" }.id

        val sameCurrency = cardDao.getByCurrency(parsed.currency)
        val cardId = sameCurrency.singleOrNull()?.id

        val date = Instant.ofEpochMilli(postTime).atZone(clock.zone).toLocalDate()
        val found = rateResolver.resolve(date, NetworkPolicy.NONE, Fallback.NEVER) as? RateLookup.Found
        val snaps = MoneyMath.snapshots(parsed.amountMinor, parsed.currency, found?.rateX10000)

        val id = txDao.insert(
            TransactionEntity(
                type = TxType.EXPENSE, source = TxSource.NOTIFICATION, occurredAt = postTime,
                receivedAt = postTime, createdAt = clock.millis(), cardId = cardId, categoryId = categoryId,
                merchant = parsed.merchant, merchantKey = key, amountMinor = parsed.amountMinor,
                currency = parsed.currency, amountEurMinor = snaps.eurMinor, amountUahMinor = snaps.uahMinor,
                rateX10000 = found?.rateX10000, rateDate = found?.date, rateProvisional = false,
                rawTitle = title, rawText = text,
            ),
        )
        return Processed(CaptureOutcome.Saved(id, TxType.EXPENSE), needsSync = found == null)
    }

    private companion object {
        /** Process-wide (6.4): two notifications that arrive together cannot both pass the dedup check. */
        val mutex = Mutex()
    }
}

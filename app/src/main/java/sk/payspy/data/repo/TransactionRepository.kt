package sk.payspy.data.repo

import androidx.room.withTransaction
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import sk.payspy.data.db.PaySpyDatabase
import sk.payspy.data.db.dao.TransactionWithRefs
import sk.payspy.data.db.entity.TransactionEntity
import sk.payspy.data.prefs.SettingsRepository
import sk.payspy.data.rates.Fallback
import sk.payspy.data.rates.NetworkPolicy
import sk.payspy.data.rates.RateLookup
import sk.payspy.data.rates.RateRepository
import sk.payspy.data.rates.RateResolver
import sk.payspy.domain.CategoryKind
import sk.payspy.domain.CategoryMatcher
import sk.payspy.domain.Currency
import sk.payspy.domain.MoneyMath
import sk.payspy.domain.Rule
import sk.payspy.domain.TxSource
import sk.payspy.domain.TxType
import sk.payspy.domain.merchantKey

data class TxFilter(val month: YearMonth, val categoryId: Long? = null, val cardId: Long? = null)

data class TxInput(
    val type: TxType,                // EXPENSE, INCOME or TRANSFER
    val date: LocalDate,
    val amountMinor: Long, val currency: Currency,
    val cardId: Long?, val transferCardId: Long? = null, val transferAmountMinor: Long? = null,
    val categoryId: Long?,           // null for EXPENSE -> CategoryMatcher on merchant, else the default category
    val merchant: String?, val note: String?,
)

/** Validation (4.5) throws IllegalArgumentException with a Slovak message shown by the editor. */
class TransactionRepository(
    private val db: PaySpyDatabase,
    private val resolver: RateResolver,
    private val rateRepository: RateRepository,
    private val settings: SettingsRepository,
    private val clock: Clock,
) {
    private val txDao = db.transactionDao()
    private val cardDao = db.cardDao()
    private val categoryDao = db.categoryDao()
    private val ruleDao = db.merchantRuleDao()

    fun observe(filter: TxFilter): Flow<List<TransactionWithRefs>> {
        val from = filter.month.atDay(1).atStartOfDay(clock.zone).toInstant().toEpochMilli()
        val to = filter.month.plusMonths(1).atDay(1).atStartOfDay(clock.zone).toInstant().toEpochMilli()
        return txDao.observeWithRefs(from, to, filter.categoryId, filter.cardId)
    }

    fun observeById(id: Long): Flow<TransactionWithRefs?> = txDao.observeByIdWithRefs(id)

    suspend fun addManual(input: TxInput): Long {
        val v = validate(input, TxSource.MANUAL, stored = null)
        val occurredAt = noonOf(input.date)
        val rate = rateFor(input.type, input.currency, input.date, stored = null)
        val entity = build(
            input, v, id = 0, source = TxSource.MANUAL, occurredAt = occurredAt, receivedAt = null,
            createdAt = clock.millis(), rate = rate, rawTitle = null, rawText = null,
        )
        val id = db.withTransaction { txDao.insert(entity) }
        afterSave(entity)
        return id
    }

    /** Also completes UNRECOGNIZED rows (F1-07). Keeps id, source, received_at, created_at, raw_title, raw_text. */
    suspend fun update(id: Long, input: TxInput) {
        val stored = requireNotNull(txDao.getById(id)) { "Záznam neexistuje." }
        require(stored.type != TxType.ADJUSTMENT) { "Korekciu zostatku nemožno upraviť, iba vymazať." }
        val v = validate(input, stored.source, stored)
        val keepTime = localDate(stored.occurredAt) == input.date
        val occurredAt = if (keepTime) stored.occurredAt else noonOf(input.date)
        val lookedUp = if (stored.rateX10000 == null) rateFor(input.type, input.currency, input.date, stored) else null
        val saved = db.withTransaction {
            // Re-read: sync may have stored a rate while the lookup was running.
            val fresh = txDao.getById(id) ?: throw IllegalArgumentException("Záznam neexistuje.")
            val rate = when {
                input.type == TxType.TRANSFER -> null
                fresh.rateX10000 != null -> Rate(fresh.rateX10000, fresh.rateDate, fresh.rateProvisional)
                else -> lookedUp
            }
            val entity = build(
                input, v, id = id, source = fresh.source, occurredAt = occurredAt, receivedAt = fresh.receivedAt,
                createdAt = fresh.createdAt, rate = rate, rawTitle = fresh.rawTitle, rawText = fresh.rawText,
            )
            txDao.update(entity)
            entity
        }
        afterSave(saved)
    }

    suspend fun delete(id: Long) = txDao.deleteById(id)

    // ---------------------------------------------------------------- validation (4.5)

    private class Validated(val categoryId: Long?, val merchant: String?, val note: String?)

    private suspend fun validate(input: TxInput, source: TxSource, stored: TransactionEntity?): Validated {
        require(input.type == TxType.EXPENSE || input.type == TxType.INCOME || input.type == TxType.TRANSFER) {
            if (input.type == TxType.ADJUSTMENT) "Korekciu zostatku nemožno vytvoriť ručne."
            else "Tento typ záznamu sa tu nedá uložiť."
        }
        if (stored != null) {
            require(stored.type != TxType.UNRECOGNIZED || input.type != TxType.TRANSFER) {
                "Nerozpoznaný záznam možno doplniť len ako výdavok alebo príjem."
            }
        }
        val merchant = input.merchant?.trim()?.takeIf { it.isNotEmpty() }
        val note = input.note?.trim()?.takeIf { it.isNotEmpty() }
        when (input.type) {
            TxType.EXPENSE, TxType.INCOME -> {
                require(input.amountMinor >= 0) { "Suma nesmie byť záporná." }
                require(input.transferCardId == null && input.transferAmountMinor == null) {
                    "Výdavok a príjem nemajú cieľovú kartu."
                }
                if (input.cardId != null) requireNotNull(cardDao.getById(input.cardId)) { "Karta neexistuje." }
                else require(source != TxSource.MANUAL) { "Vyber kartu." }
                val kind = if (input.type == TxType.EXPENSE) CategoryKind.EXPENSE else CategoryKind.INCOME
                val categoryId = if (input.categoryId != null) {
                    val c = requireNotNull(categoryDao.getById(input.categoryId)) { "Kategória neexistuje." }
                    require(c.kind == kind) { "Kategória nezodpovedá typu záznamu." }
                    c.id
                } else if (input.type == TxType.EXPENSE) {
                    val key = merchant?.let { merchantKey(it) }
                    val rules = ruleDao.getAll().map { Rule(it.id, it.pattern, it.categoryId) }
                    (key?.let { CategoryMatcher.match(it, rules) } ?: categoryDao.getDefault(kind)?.id)
                        ?: throw IllegalArgumentException("Chýba predvolená kategória.")
                } else {
                    categoryDao.getDefault(kind)?.id ?: throw IllegalArgumentException("Chýba predvolená kategória.")
                }
                return Validated(categoryId, merchant, note)
            }
            TxType.TRANSFER -> {
                val cardId = requireNotNull(input.cardId) { "Vyber zdrojovú kartu." }
                val targetId = requireNotNull(input.transferCardId) { "Vyber cieľovú kartu." }
                require(cardId != targetId) { "Zdrojová a cieľová karta musia byť rôzne." }
                val from = requireNotNull(cardDao.getById(cardId)) { "Karta neexistuje." }
                val to = requireNotNull(cardDao.getById(targetId)) { "Cieľová karta neexistuje." }
                require(input.amountMinor > 0) { "Suma musí byť väčšia ako 0." }
                require(input.currency == from.currency) { "Mena prevodu musí byť mena zdrojovej karty." }
                val received = requireNotNull(input.transferAmountMinor) { "Zadaj prijatú sumu." }
                require(received > 0) { "Prijatá suma musí byť väčšia ako 0." }
                if (from.currency == to.currency) {
                    require(received == input.amountMinor) { "Pri rovnakej mene musí byť prijatá suma rovnaká." }
                }
                require(input.categoryId == null) { "Prevod nemá kategóriu." }
                require(merchant == null) { "Prevod nemá obchodníka." }
                return Validated(null, null, note)
            }
            else -> throw IllegalArgumentException("Tento typ záznamu sa tu nedá uložiť.")
        }
    }

    // ---------------------------------------------------------------- rates (6.2)

    private class Rate(val rateX10000: Long, val date: LocalDate?, val provisional: Boolean)

    /** Used only when the row has no stored rate. */
    private suspend fun rateFor(type: TxType, currency: Currency, date: LocalDate, stored: TransactionEntity?): Rate? {
        if (type == TxType.TRANSFER) return null
        val base = settings.baseCurrency.first()
        val found = if (currency != base) resolver.resolve(date, NetworkPolicy.FAST, Fallback.ALSO_ON_FAILURE)
        else resolver.resolve(date, NetworkPolicy.NONE, Fallback.NEVER)
        return (found as? RateLookup.Found)?.let { Rate(it.rateX10000, it.date, it.provisional) }
    }

    private fun build(
        input: TxInput, v: Validated, id: Long, source: TxSource, occurredAt: Long, receivedAt: Long?,
        createdAt: Long, rate: Rate?, rawTitle: String?, rawText: String?,
    ): TransactionEntity {
        val transfer = input.type == TxType.TRANSFER
        val snaps = if (transfer) null else MoneyMath.snapshots(input.amountMinor, input.currency, rate?.rateX10000)
        return TransactionEntity(
            id = id, type = input.type, source = source, occurredAt = occurredAt, receivedAt = receivedAt,
            createdAt = createdAt, cardId = input.cardId,
            transferCardId = if (transfer) input.transferCardId else null,
            categoryId = v.categoryId, merchant = v.merchant, merchantKey = v.merchant?.let { merchantKey(it) },
            note = v.note, amountMinor = input.amountMinor, currency = input.currency,
            transferAmountMinor = if (transfer) input.transferAmountMinor else null,
            amountEurMinor = snaps?.eurMinor, amountUahMinor = snaps?.uahMinor,
            rateX10000 = if (transfer) null else rate?.rateX10000,
            rateDate = if (transfer) null else rate?.date,
            rateProvisional = !transfer && rate != null && rate.provisional,
            rawTitle = rawTitle, rawText = rawText,
        )
    }

    private fun afterSave(e: TransactionEntity) {
        if ((e.type == TxType.EXPENSE || e.type == TxType.INCOME) && (e.rateX10000 == null || e.rateProvisional)) {
            rateRepository.enqueueSyncNow()
        }
    }

    private fun localDate(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(clock.zone).toLocalDate()
    private fun noonOf(d: LocalDate): Long = d.atTime(12, 0).atZone(clock.zone).toInstant().toEpochMilli()
}

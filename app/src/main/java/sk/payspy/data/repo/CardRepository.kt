package sk.payspy.data.repo

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import androidx.room.withTransaction
import java.time.Clock
import sk.payspy.data.db.PaySpyDatabase
import sk.payspy.data.db.dao.CardDao
import sk.payspy.data.db.dao.CardFlowRow
import sk.payspy.data.db.dao.ExchangeRateDao
import sk.payspy.data.db.dao.TransactionDao
import sk.payspy.data.db.entity.CardEntity
import sk.payspy.data.prefs.SettingsRepository
import sk.payspy.domain.BalanceCalculator
import sk.payspy.domain.CardFlows
import sk.payspy.domain.Currency
import sk.payspy.domain.MoneyMath
import sk.payspy.domain.TxSource
import sk.payspy.domain.TxType
import sk.payspy.data.db.entity.TransactionEntity

/** Balance is always in the card's own currency (D16). */
data class CardBalance(
    val card: CardEntity,
    val balanceMinor: Long,
    val rowsWithoutRate: Int,
    val convertedRows: Int,
    val provisionalRows: Int = 0,
    /** Design 1.4: MAX(occurred_at) of the card's ADJUSTMENT rows; null = never corrected (D17). */
    val lastCorrectionAt: Long? = null,
)

/** Design 1.4, 6.9. */
sealed interface CorrectionResult {
    data class Saved(val id: Long, val adjustmentMinor: Long, val currency: Currency) : CorrectionResult
    data object NoDifference : CorrectionResult
    data class RatesPending(val rowsWithoutRate: Int, val provisionalRows: Int) : CorrectionResult
}

data class FreeMoney(val totalMinor: Long, val base: Currency, val approximate: Boolean)

fun CardFlowRow.toFlows() = CardFlows(
    incomeMinor, expenseMinor, transferOutMinor, transferInMinor, rowsWithoutRate, convertedRows,
    adjustmentMinor, provisionalRows,
)

class CardRepository(
    private val cardDao: CardDao,
    private val txDao: TransactionDao,
    private val rateDao: ExchangeRateDao,
    private val settings: SettingsRepository,
    private val db: PaySpyDatabase,
    private val clock: Clock,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeWithBalances(): Flow<List<CardBalance>> =
        cardDao.observeAll().flatMapLatest { cards ->
            if (cards.isEmpty()) flowOf(emptyList())
            else combine(cards.map { card ->
                txDao.observeCardFlows(card.id).map { row ->
                    val f = row.toFlows()
                    CardBalance(card, BalanceCalculator.balance(card.initialBalanceMinor, f), f.rowsWithoutRate, f.convertedRows, f.provisionalRows, row.lastAdjustmentAt)
                }
            }) { it.toList() }
        }

    /** 6.7: sum of balances in the base currency; the other currency uses the latest cached rate (D12). */
    fun observeTotalFreeMoney(): Flow<FreeMoney> =
        combine(observeWithBalances(), settings.baseCurrency, rateDao.observeLatest()) { balances, base, latest ->
            var total = 0L
            var approximate = false
            for (b in balances) {
                if (b.rowsWithoutRate > 0 || b.convertedRows > 0) approximate = true
                if (b.card.currency == base) {
                    total += b.balanceMinor
                } else if (latest == null) {
                    approximate = true // left out: no cached rate
                } else {
                    approximate = true
                    val rate = latest.uahPerEurX10000
                    total += if (b.card.currency == Currency.UAH) MoneyMath.uahToEur(b.balanceMinor, rate)
                    else MoneyMath.eurToUah(b.balanceMinor, rate)
                }
            }
            FreeMoney(total, base, approximate)
        }

    suspend fun add(name: String, bank: String, currency: Currency, initialBalanceMinor: Long): Long {
        require(name.isNotBlank()) { "Názov karty nesmie byť prázdny." }
        return cardDao.insert(CardEntity(name = name.trim(), bank = bank.trim(), currency = currency, initialBalanceMinor = initialBalanceMinor))
    }

    /** The currency is immutable. */
    suspend fun update(id: Long, name: String, bank: String, initialBalanceMinor: Long) {
        require(name.isNotBlank()) { "Názov karty nesmie byť prázdny." }
        val c = requireNotNull(cardDao.getById(id)) { "Karta neexistuje." }
        cardDao.update(c.copy(name = name.trim(), bank = bank.trim(), initialBalanceMinor = initialBalanceMinor))
    }

    /** Design 1.4, 6.9: stores `real - calculated` as one ADJUSTMENT row in the card's own currency. */
    suspend fun correctBalance(cardId: Long, realBalanceMinor: Long): CorrectionResult = db.withTransaction {
        val card = requireNotNull(cardDao.getById(cardId)) { "Karta neexistuje." }
        val flows = txDao.cardFlows(cardId).toFlows()
        val calculated = BalanceCalculator.balance(card.initialBalanceMinor, flows)
        if (flows.rowsWithoutRate > 0 || flows.provisionalRows > 0) {
            return@withTransaction CorrectionResult.RatesPending(flows.rowsWithoutRate, flows.provisionalRows)
        }
        val adjustment = Math.subtractExact(realBalanceMinor, calculated)
        if (adjustment == 0L) return@withTransaction CorrectionResult.NoDifference
        val now = clock.millis()
        val id = txDao.insert(
            TransactionEntity(
                type = TxType.ADJUSTMENT, source = TxSource.MANUAL, occurredAt = now, createdAt = now,
                cardId = cardId, amountMinor = adjustment, currency = card.currency,
            ),
        )
        CorrectionResult.Saved(id, adjustment, card.currency)
    }
}

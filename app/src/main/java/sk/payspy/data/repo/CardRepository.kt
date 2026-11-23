package sk.payspy.data.repo

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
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

/** Balance is always in the card's own currency (D16). */
data class CardBalance(
    val card: CardEntity,
    val balanceMinor: Long,
    val rowsWithoutRate: Int,
    val convertedRows: Int,
)

data class FreeMoney(val totalMinor: Long, val base: Currency, val approximate: Boolean)

fun CardFlowRow.toFlows() = CardFlows(
    incomeMinor, expenseMinor, transferOutMinor, transferInMinor, rowsWithoutRate, convertedRows,
)

class CardRepository(
    private val cardDao: CardDao,
    private val txDao: TransactionDao,
    private val rateDao: ExchangeRateDao,
    private val settings: SettingsRepository,
) {
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeWithBalances(): Flow<List<CardBalance>> =
        cardDao.observeAll().flatMapLatest { cards ->
            if (cards.isEmpty()) flowOf(emptyList())
            else combine(cards.map { card ->
                txDao.observeCardFlows(card.id).map { row ->
                    val f = row.toFlows()
                    CardBalance(card, BalanceCalculator.balance(card.initialBalanceMinor, f), f.rowsWithoutRate, f.convertedRows)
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
                    total += convertSigned(b.balanceMinor, b.card.currency, latest.uahPerEurX10000)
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

    /** f(-x) = -f(x): MoneyMath takes non-negative values, so the sign is handled here (5.1). */
    private fun convertSigned(minor: Long, from: Currency, rate: Long): Long {
        val abs = Math.abs(minor)
        val converted = if (from == Currency.UAH) MoneyMath.uahToEur(abs, rate) else MoneyMath.eurToUah(abs, rate)
        return if (minor < 0) -converted else converted
    }
}

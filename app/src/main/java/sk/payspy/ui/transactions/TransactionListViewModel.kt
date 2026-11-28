package sk.payspy.ui.transactions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import sk.payspy.data.db.dao.TransactionWithRefs
import sk.payspy.data.db.entity.CardEntity
import sk.payspy.data.db.entity.CategoryEntity
import sk.payspy.data.prefs.SettingsRepository
import sk.payspy.data.repo.CardRepository
import sk.payspy.data.repo.CategoryRepository
import sk.payspy.data.repo.TransactionRepository
import sk.payspy.data.repo.TxFilter
import sk.payspy.domain.Currency
import sk.payspy.domain.MoneyFormatter
import sk.payspy.domain.TxType

enum class TxBadge { UNRECOGNIZED, NO_RATE, PICK_CARD, ADJUSTMENT }

/** One list row, already formatted (section 7, 4.5 display flags). */
data class TxRowUi(
    val id: Long,
    val date: LocalDate,
    val type: TxType,
    /** Merchant, else the category name, else the raw notification title. */
    val primary: String?,
    val cardName: String?,
    val transferCardName: String?,
    /** Main amount; null for UNRECOGNIZED. Base currency when a snapshot exists, otherwise the original. */
    val amountText: String?,
    /** D15: the main amount is a conversion. */
    val approximate: Boolean,
    /** Original amount, only when its currency differs from the base (or the received side of a transfer). */
    val originalText: String?,
    val badges: List<TxBadge>,
)

data class TransactionListUiState(
    val month: YearMonth,
    val categoryId: Long? = null,
    val cardId: Long? = null,
    val base: Currency = Currency.EUR,
    val rows: List<TxRowUi> = emptyList(),
    val cards: List<CardEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val loaded: Boolean = false,
)

object TxRowMapper {
    private const val MINUS = "−"

    fun map(w: TransactionWithRefs, base: Currency, zone: ZoneId): TxRowUi {
        val t = w.tx
        val date = Instant.ofEpochMilli(t.occurredAt).atZone(zone).toLocalDate()
        val badges = mutableListOf<TxBadge>()
        var amountText: String? = null
        var approximate = false
        var originalText: String? = null
        val primary: String?
        when (t.type) {
            TxType.EXPENSE, TxType.INCOME -> {
                primary = t.merchant ?: w.categoryName
                val orig = t.amountMinor!!
                val cur = t.currency!!
                val sign = if (t.type == TxType.EXPENSE) MINUS else "+"
                val snapshot = if (base == Currency.EUR) t.amountEurMinor else t.amountUahMinor
                if (snapshot == null) {
                    badges += TxBadge.NO_RATE
                    amountText = sign + MoneyFormatter.format(orig, cur)
                } else {
                    approximate = cur != base
                    amountText = sign + MoneyFormatter.format(snapshot, base)
                    if (cur != base) originalText = MoneyFormatter.format(orig, cur)
                }
                if (t.cardId == null) badges += TxBadge.PICK_CARD
            }
            TxType.TRANSFER -> {
                primary = null
                amountText = MoneyFormatter.format(t.amountMinor!!, t.currency!!)
                val received = t.transferAmountMinor
                val targetCur = if (t.currency == Currency.EUR) Currency.UAH else Currency.EUR
                if (received != null && received != t.amountMinor) originalText = MoneyFormatter.format(received, targetCur)
            }
            TxType.ADJUSTMENT -> {
                // D17: signed amount in the card's currency, no "~", no base amount.
                primary = null
                amountText = MoneyFormatter.format(t.amountMinor!!, t.currency!!, signed = true)
                badges += TxBadge.ADJUSTMENT
            }
            TxType.UNRECOGNIZED -> {
                primary = t.rawTitle
                badges += TxBadge.UNRECOGNIZED
            }
        }
        return TxRowUi(
            t.id, date, t.type, primary, w.cardName, w.transferCardName, amountText, approximate, originalText, badges,
        )
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class TransactionListViewModel(
    private val transactions: TransactionRepository,
    cards: CardRepository,
    categories: CategoryRepository,
    settings: SettingsRepository,
    private val clock: Clock,
    initial: TxFilter? = null,
) : ViewModel() {

    private val filter = MutableStateFlow(initial ?: TxFilter(YearMonth.now(clock)))

    val uiState: StateFlow<TransactionListUiState> = combine(
        // The filter travels with its own query result, so a state never mixes the two.
        filter.flatMapLatest { f -> transactions.observe(f).map { rows -> f to rows } },
        settings.baseCurrency,
        cards.observeWithBalances().map { list -> list.map { it.card } },
        categories.observe(),
    ) { (f, rows), base, cardList, categoryList ->
        TransactionListUiState(
            month = f.month, categoryId = f.categoryId, cardId = f.cardId, base = base,
            rows = rows.map { TxRowMapper.map(it, base, clock.zone) },
            cards = cardList, categories = categoryList, loaded = true,
        )
    }.stateIn(
        viewModelScope, SharingStarted.WhileSubscribed(5_000),
        TransactionListUiState(month = filter.value.month, categoryId = filter.value.categoryId, cardId = filter.value.cardId),
    )

    fun previousMonth() = filter.update { it.copy(month = it.month.minusMonths(1)) }
    fun nextMonth() = filter.update { it.copy(month = it.month.plusMonths(1)) }
    fun setMonth(month: YearMonth) = filter.update { it.copy(month = month) }
    fun setCategory(categoryId: Long?) = filter.update { it.copy(categoryId = categoryId) }
    fun setCard(cardId: Long?) = filter.update { it.copy(cardId = cardId) }

    private inline fun MutableStateFlow<TxFilter>.update(f: (TxFilter) -> TxFilter) { value = f(value) }
}

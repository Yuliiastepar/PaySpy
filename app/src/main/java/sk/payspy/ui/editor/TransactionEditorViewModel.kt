package sk.payspy.ui.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Clock
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import sk.payspy.data.db.entity.CardEntity
import sk.payspy.data.db.entity.CategoryEntity
import sk.payspy.data.repo.CardRepository
import sk.payspy.data.repo.CategoryRepository
import sk.payspy.data.repo.TransactionRepository
import sk.payspy.data.repo.TxInput
import sk.payspy.domain.AmountInput
import sk.payspy.domain.CategoryKind
import sk.payspy.domain.Currency
import sk.payspy.domain.TxSource
import sk.payspy.domain.TxType

enum class EditorMode { NEW, EDIT, COMPLETE_UNRECOGNIZED, ADJUSTMENT }

/** Read-only view of an ADJUSTMENT row (D17): only deleting is possible. */
data class AdjustmentInfo(val cardName: String?, val amountMinor: Long, val currency: Currency, val occurredAt: Long)

/** Inline validation errors; the screen maps them to Slovak strings. */
enum class EditorError { AMOUNT_INVALID, CARD_REQUIRED, TRANSFER_CARD_REQUIRED, TRANSFER_SAME_CARD, TRANSFER_AMOUNT_INVALID, SAVE_FAILED }

data class RateInfo(val rateX10000: Long, val rateDate: LocalDate?, val provisional: Boolean)

/** The editable form. Everything the user types is kept as text until [TransactionEditorViewModel.save]. */
data class EditorForm(
    val type: TxType = TxType.EXPENSE,
    val amountText: String = "",
    val currency: Currency = Currency.EUR,
    val date: LocalDate = LocalDate.now(),
    val cardId: Long? = null,
    val transferCardId: Long? = null,
    val transferAmountText: String = "",
    val categoryId: Long? = null,
    val merchant: String = "",
    val note: String = "",
)

data class EditorUiState(
    val loading: Boolean = true,
    val notFound: Boolean = false,
    val mode: EditorMode = EditorMode.NEW,
    val id: Long? = null,
    val form: EditorForm = EditorForm(),
    val errors: Set<EditorError> = emptySet(),
    /** Message of the repository validation (4.5), already Slovak. */
    val generalError: String? = null,
    val rawTitle: String? = null,
    val rawText: String? = null,
    /** Stored rate of an existing EXPENSE/INCOME row; null = show "bez kurzu" (only when [showRate]). */
    val rate: RateInfo? = null,
    val showRate: Boolean = false,
    val adjustment: AdjustmentInfo? = null,
    val cards: List<CardEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val saving: Boolean = false,
    /** True after a successful save or delete: the screen closes. */
    val finished: Boolean = false,
) {
    val targetCard: CardEntity? get() = cards.firstOrNull { it.id == form.transferCardId }
    val sourceCard: CardEntity? get() = cards.firstOrNull { it.id == form.cardId }

    /** Section 7: "Prijatá suma" only for a transfer between cards of different currencies. */
    val needsReceivedAmount: Boolean
        get() = form.type == TxType.TRANSFER && sourceCard != null && targetCard != null &&
            sourceCard!!.currency != targetCard!!.currency

    /** Categories of the kind that matches the chosen type. */
    val categoriesForType: List<CategoryEntity>
        get() = when (form.type) {
            TxType.EXPENSE -> categories.filter { it.kind == CategoryKind.EXPENSE }
            TxType.INCOME -> categories.filter { it.kind == CategoryKind.INCOME }
            else -> emptyList()
        }
}

class TransactionEditorViewModel(
    private val transactions: TransactionRepository,
    cards: CardRepository,
    categories: CategoryRepository,
    private val clock: Clock,
    private val id: Long?,
    initialType: TxType? = null,
) : ViewModel() {

    private val state = MutableStateFlow(
        EditorUiState(
            loading = id != null, id = id,
            form = EditorForm(
                type = initialType?.takeIf { it == TxType.EXPENSE || it == TxType.INCOME || it == TxType.TRANSFER }
                    ?: TxType.EXPENSE,
                date = LocalDate.now(clock),
            ),
        ),
    )
    private var source: TxSource = TxSource.MANUAL

    /** Form state plus the live card and category lists; collection stops 5 s after the last subscriber. */
    val uiState: StateFlow<EditorUiState> = combine(
        state,
        cards.observeWithBalances().map { list -> list.map { it.card } },
        categories.observe(),
    ) { s, cardList, categoryList -> s.copy(cards = cardList, categories = categoryList) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), state.value)

    init {
        if (id != null) viewModelScope.launch { load(id) }
    }

    private suspend fun load(id: Long) {
        val w = transactions.observeById(id).first()
        if (w == null) {
            state.value = state.value.copy(loading = false, notFound = true)
            return
        }
        val t = w.tx
        source = t.source
        if (t.type == TxType.ADJUSTMENT) {
            state.value = state.value.copy(
                loading = false, mode = EditorMode.ADJUSTMENT,
                adjustment = AdjustmentInfo(w.cardName, t.amountMinor!!, t.currency!!, t.occurredAt),
            )
            return
        }
        val unrecognized = t.type == TxType.UNRECOGNIZED
        val date = java.time.Instant.ofEpochMilli(t.occurredAt).atZone(clock.zone).toLocalDate()
        val type = if (unrecognized) TxType.EXPENSE else t.type
        val form = EditorForm(
            type = type,
            amountText = t.amountMinor?.let { plain(it) } ?: "",
            currency = t.currency ?: Currency.EUR,
            date = date,
            cardId = t.cardId,
            transferCardId = t.transferCardId,
            transferAmountText = t.transferAmountMinor?.let { plain(it) } ?: "",
            categoryId = t.categoryId,
            merchant = t.merchant ?: "",
            note = t.note ?: "",
        )
        val hasRateColumns = t.type == TxType.EXPENSE || t.type == TxType.INCOME
        state.value = state.value.copy(
            loading = false,
            mode = if (unrecognized) EditorMode.COMPLETE_UNRECOGNIZED else EditorMode.EDIT,
            form = form,
            rawTitle = if (unrecognized) t.rawTitle else null,
            rawText = if (unrecognized) t.rawText else null,
            showRate = hasRateColumns,
            rate = t.rateX10000?.let { RateInfo(it, t.rateDate, t.rateProvisional) },
        )
    }

    // ------------------------------------------------------------ edits

    private fun edit(f: (EditorForm) -> EditorForm) {
        state.value = state.value.copy(form = f(state.value.form), generalError = null)
    }

    fun setType(type: TxType) {
        val cardsNow = uiState.value.cards
        edit { form ->
            var next = form.copy(type = type)
            // A category of the other kind no longer fits.
            val kind = when (type) { TxType.EXPENSE -> CategoryKind.EXPENSE; TxType.INCOME -> CategoryKind.INCOME; else -> null }
            val cat = uiState.value.categories.firstOrNull { it.id == form.categoryId }
            if (kind == null || cat?.kind != kind) next = next.copy(categoryId = null)
            if (type == TxType.TRANSFER) {
                cardsNow.firstOrNull { it.id == next.cardId }?.let { next = next.copy(currency = it.currency) }
            }
            next
        }
    }

    fun setAmount(text: String) = edit { it.copy(amountText = text) }.also { clearErrors(EditorError.AMOUNT_INVALID) }
    fun setCurrency(c: Currency) = edit { if (it.type == TxType.TRANSFER) it else it.copy(currency = c) }
    fun setDate(date: LocalDate) = edit { it.copy(date = date) }
    fun setCategory(categoryId: Long?) = edit { it.copy(categoryId = categoryId) }
    fun setMerchant(text: String) = edit { it.copy(merchant = text) }
    fun setNote(text: String) = edit { it.copy(note = text) }
    fun setTransferAmount(text: String) =
        edit { it.copy(transferAmountText = text) }.also { clearErrors(EditorError.TRANSFER_AMOUNT_INVALID) }

    fun setCard(cardId: Long?) {
        val card = uiState.value.cards.firstOrNull { it.id == cardId }
        edit { f ->
            // The currency of a transfer is always the currency of the source card (4.5).
            if (f.type == TxType.TRANSFER && card != null) f.copy(cardId = cardId, currency = card.currency)
            else f.copy(cardId = cardId)
        }
        clearErrors(EditorError.CARD_REQUIRED, EditorError.TRANSFER_SAME_CARD)
    }

    fun setTransferCard(cardId: Long?) {
        edit { it.copy(transferCardId = cardId) }
        clearErrors(EditorError.TRANSFER_CARD_REQUIRED, EditorError.TRANSFER_SAME_CARD)
    }

    private fun clearErrors(vararg e: EditorError) {
        state.value = state.value.copy(errors = state.value.errors - e.toSet())
    }

    // ------------------------------------------------------------ save / delete

    /** Validates the form; on success saves and sets `finished`, otherwise sets `errors` / `generalError`. */
    fun save() {
        if (state.value.saving) return
        val s = uiState.value
        val f = s.form
        val errors = mutableSetOf<EditorError>()
        val amount = AmountInput.parse(f.amountText)
        if (amount == null) errors += EditorError.AMOUNT_INVALID

        var transferAmount: Long? = null
        if (f.type == TxType.TRANSFER) {
            if (f.cardId == null) errors += EditorError.CARD_REQUIRED
            if (f.transferCardId == null) errors += EditorError.TRANSFER_CARD_REQUIRED
            else if (f.transferCardId == f.cardId) errors += EditorError.TRANSFER_SAME_CARD
            if (s.needsReceivedAmount) {
                transferAmount = AmountInput.parse(f.transferAmountText)
                if (transferAmount == null) errors += EditorError.TRANSFER_AMOUNT_INVALID
            } else {
                transferAmount = amount
            }
        } else if (f.cardId == null && source == TxSource.MANUAL) {
            errors += EditorError.CARD_REQUIRED
        }
        if (errors.isNotEmpty()) {
            state.value = state.value.copy(errors = errors, generalError = null)
            return
        }

        val transfer = f.type == TxType.TRANSFER
        val input = TxInput(
            type = f.type, date = f.date, amountMinor = amount!!, currency = f.currency,
            cardId = f.cardId,
            transferCardId = if (transfer) f.transferCardId else null,
            transferAmountMinor = if (transfer) transferAmount else null,
            categoryId = if (transfer) null else f.categoryId,
            merchant = if (transfer) null else f.merchant,
            note = f.note,
        )
        state.value = state.value.copy(saving = true, errors = emptySet(), generalError = null)
        viewModelScope.launch {
            try {
                if (id == null) transactions.addManual(input) else transactions.update(id, input)
                state.value = state.value.copy(saving = false, finished = true)
            } catch (e: IllegalArgumentException) {
                state.value = if (e.message != null) state.value.copy(saving = false, generalError = e.message)
                else state.value.copy(saving = false, errors = setOf(EditorError.SAVE_FAILED))
            }
        }
    }

    fun delete() {
        val target = id ?: return
        viewModelScope.launch {
            transactions.delete(target)
            state.value = state.value.copy(finished = true)
        }
    }

    /** Minor units back to editable text: 1240 -> "12,40". */
    private fun plain(minor: Long): String {
        val abs = Math.abs(minor)
        return (if (minor < 0) "-" else "") + "${abs / 100},${(abs % 100).toString().padStart(2, '0')}"
    }
}

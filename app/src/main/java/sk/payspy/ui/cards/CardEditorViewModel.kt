package sk.payspy.ui.cards

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import sk.payspy.data.repo.CardRepository
import sk.payspy.domain.AmountInput
import sk.payspy.domain.Currency

enum class CardEditorError { NAME_REQUIRED, BALANCE_INVALID, SAVE_FAILED }

data class CardEditorUiState(
    val loading: Boolean = true,
    val notFound: Boolean = false,
    /** True when editing an existing card: the currency is then read-only. */
    val editing: Boolean = false,
    val name: String = "",
    val bank: String = "",
    val currency: Currency = Currency.EUR,
    val initialBalanceText: String = "",
    val errors: Set<CardEditorError> = emptySet(),
    val saving: Boolean = false,
    val finished: Boolean = false,
)

class CardEditorViewModel(private val cards: CardRepository, private val id: Long?) : ViewModel() {
    private val _uiState = MutableStateFlow(CardEditorUiState(loading = id != null, editing = id != null))
    val uiState: StateFlow<CardEditorUiState> = _uiState.asStateFlow()

    init {
        if (id != null) {
            viewModelScope.launch {
                val card = cards.observeWithBalances().first().firstOrNull { it.card.id == id }?.card
                _uiState.update {
                    if (card == null) it.copy(loading = false, notFound = true)
                    else it.copy(
                        loading = false, name = card.name, bank = card.bank, currency = card.currency,
                        initialBalanceText = plain(card.initialBalanceMinor),
                    )
                }
            }
        }
    }

    fun setName(v: String) = _uiState.update { it.copy(name = v, errors = it.errors - CardEditorError.NAME_REQUIRED) }
    fun setBank(v: String) = _uiState.update { it.copy(bank = v) }
    fun setCurrency(c: Currency) = _uiState.update { if (it.editing) it else it.copy(currency = c) }
    fun setInitialBalance(v: String) =
        _uiState.update { it.copy(initialBalanceText = v, errors = it.errors - CardEditorError.BALANCE_INVALID) }

    fun save() {
        if (_uiState.value.saving || _uiState.value.finished) return
        val s = _uiState.value
        val errors = mutableSetOf<CardEditorError>()
        if (s.name.isBlank()) errors += CardEditorError.NAME_REQUIRED
        // Empty means 0; the initial balance may be negative (4.2).
        val initial = if (s.initialBalanceText.isBlank()) 0L else parseBalance(s.initialBalanceText)
        if (initial == null) errors += CardEditorError.BALANCE_INVALID
        if (errors.isNotEmpty()) {
            _uiState.update { it.copy(errors = errors) }
            return
        }
        _uiState.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                if (id == null) cards.add(s.name, s.bank, s.currency, initial!!)
                else cards.update(id, s.name, s.bank, initial!!)
                _uiState.update { it.copy(errors = emptySet(), saving = false, finished = true) }
            } catch (e: IllegalArgumentException) {
                _uiState.update { it.copy(errors = setOf(CardEditorError.SAVE_FAILED), saving = false) }
            }
        }
    }

    /** [AmountInput.parse] rejects negatives, so an optional leading minus is handled here. */
    private fun parseBalance(text: String): Long? {
        val t = text.trim()
        val negative = t.startsWith("-") || t.startsWith("−")
        val magnitude = AmountInput.parse(if (negative) t.substring(1) else t) ?: return null
        return if (negative) -magnitude else magnitude
    }

    /** Editable plain text such as "-12,40" (no currency symbol, no grouping). */
    private fun plain(minor: Long): String {
        val abs = Math.abs(minor)
        return (if (minor < 0) "-" else "") + "${abs / 100},${(abs % 100).toString().padStart(2, '0')}"
    }
}

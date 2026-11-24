package sk.payspy.ui.cards

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import sk.payspy.data.repo.CardRepository
import sk.payspy.domain.Currency

/** One card row (section 7, 6.7). The balance is in the card's own currency (D16). */
data class CardRowUi(
    val id: Long,
    val name: String,
    val bank: String,
    val currency: Currency,
    val balanceMinor: Long,
    /** D15: the balance includes at least one converted row ("~"). */
    val approximate: Boolean,
    /** D13: the balance includes rows without a rate ("vrátane záznamov bez kurzu"). */
    val hasRowsWithoutRate: Boolean,
)

/** Header "Voľné peniaze": total in the base currency; [approximate] shows the "~" prefix. */
data class FreeMoneyUi(val totalMinor: Long, val base: Currency, val approximate: Boolean)

data class CardsUiState(
    val loaded: Boolean = false,
    val freeMoney: FreeMoneyUi = FreeMoneyUi(0, Currency.EUR, false),
    val cards: List<CardRowUi> = emptyList(),
)

class CardsViewModel(cards: CardRepository) : ViewModel() {
    val uiState: StateFlow<CardsUiState> = combine(
        cards.observeWithBalances(), cards.observeTotalFreeMoney(),
    ) { balances, free ->
        CardsUiState(
            loaded = true,
            freeMoney = FreeMoneyUi(free.totalMinor, free.base, free.approximate),
            cards = balances.map {
                CardRowUi(
                    it.card.id, it.card.name, it.card.bank, it.card.currency, it.balanceMinor,
                    approximate = it.convertedRows > 0, hasRowsWithoutRate = it.rowsWithoutRate > 0,
                )
            },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CardsUiState())
}

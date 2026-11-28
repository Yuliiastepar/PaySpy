package sk.payspy.ui.cards

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import sk.payspy.data.repo.CorrectionResult
import sk.payspy.domain.AmountInput
import sk.payspy.domain.MoneyFormatter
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
    /** Design 1.4: date (in clock.zone) of the latest ADJUSTMENT; null = never corrected. */
    val lastCorrectionDate: LocalDate? = null,
)

/** Header "Voľné peniaze": total in the base currency; [approximate] shows the "~" prefix. */
data class FreeMoneyUi(val totalMinor: Long, val base: Currency, val approximate: Boolean)

/** Result message of a correction (6.9, section 7); shown once as a snackbar. */
sealed interface CorrectionMessage {
    data class Saved(val adjustmentMinor: Long, val currency: Currency) : CorrectionMessage
    data object NoDifference : CorrectionMessage
    data class RatesPending(val rowsWithoutRate: Int, val provisionalRows: Int) : CorrectionMessage
}

/** Balance correction dialog (design 1.4). [differenceMinor] is null while the input is empty or invalid. */
data class CorrectionDialogUi(
    val cardId: Long,
    val cardName: String,
    val currency: Currency,
    val calculatedMinor: Long,
    /** The calculated balance includes converted amounts, so it is shown with "~" (D15). */
    val approximate: Boolean = false,
    val input: String = "",
    val realMinor: Long? = null,
    val differenceMinor: Long? = null,
    val invalid: Boolean = false,
    val saving: Boolean = false,
) {
    val canSave: Boolean get() = realMinor != null && !saving

    /** "Vypočítaný zostatok" value, with "~" when [approximate]. */
    val calculatedText: String
        get() = (if (approximate) "~" else "") + MoneyFormatter.format(calculatedMinor, currency)
}

data class CardsUiState(
    val loaded: Boolean = false,
    val freeMoney: FreeMoneyUi = FreeMoneyUi(0, Currency.EUR, false),
    val cards: List<CardRowUi> = emptyList(),
    val dialog: CorrectionDialogUi? = null,
    val message: CorrectionMessage? = null,
)

class CardsViewModel(
    private val cards: CardRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
) : ViewModel() {
    private val dialog = MutableStateFlow<CorrectionDialogUi?>(null)
    private val message = MutableStateFlow<CorrectionMessage?>(null)

    val uiState: StateFlow<CardsUiState> = combine(
        cards.observeWithBalances(), cards.observeTotalFreeMoney(), dialog, message,
    ) { balances, free, dlg, msg ->
        CardsUiState(
            loaded = true,
            freeMoney = FreeMoneyUi(free.totalMinor, free.base, free.approximate),
            cards = balances.map {
                CardRowUi(
                    it.card.id, it.card.name, it.card.bank, it.card.currency, it.balanceMinor,
                    approximate = it.convertedRows > 0, hasRowsWithoutRate = it.rowsWithoutRate > 0,
                    lastCorrectionDate = it.lastCorrectionAt?.let { ms -> Instant.ofEpochMilli(ms).atZone(clock.zone).toLocalDate() },
                )
            },
            dialog = dlg, message = msg,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CardsUiState())

    /** Opens the dialog with the card's current calculated balance. */
    fun openCorrection(cardId: Long) {
        val row = uiState.value.cards.firstOrNull { it.id == cardId } ?: return
        dialog.value = CorrectionDialogUi(row.id, row.name, row.currency, row.balanceMinor, approximate = row.approximate)
    }

    fun dismissCorrection() { dialog.value = null }
    fun messageShown() { message.value = null }

    fun setCorrectionInput(text: String) {
        val d = dialog.value ?: return
        val parsed = AmountInput.parseSigned(text)
        // A value whose difference overflows Long is treated as invalid input, never as a crash.
        val difference = parsed?.let { exactDifference(it, d.calculatedMinor) }
        val real = if (difference == null) null else parsed
        dialog.value = d.copy(
            input = text, realMinor = real,
            differenceMinor = difference,
            invalid = text.isNotBlank() && real == null,
        )
    }

    fun saveCorrection() {
        val d = dialog.value ?: return
        val real = d.realMinor ?: return
        if (d.saving) return
        dialog.value = d.copy(saving = true)
        viewModelScope.launch {
            val result = try {
                cards.correctBalance(d.cardId, real)
            } catch (e: IllegalArgumentException) {
                dialog.value = d.copy(saving = false)
                return@launch
            } catch (e: ArithmeticException) {
                // The stored balance changed since the preview and the difference no longer fits in Long.
                dialog.value = d.copy(saving = false, realMinor = null, differenceMinor = null, invalid = true)
                return@launch
            }
            message.value = when (result) {
                is CorrectionResult.Saved -> CorrectionMessage.Saved(result.adjustmentMinor, result.currency)
                CorrectionResult.NoDifference -> CorrectionMessage.NoDifference
                is CorrectionResult.RatesPending ->
                    CorrectionMessage.RatesPending(result.rowsWithoutRate, result.provisionalRows)
            }
            dialog.value = null
        }
    }
}

private fun exactDifference(real: Long, calculated: Long): Long? =
    try { Math.subtractExact(real, calculated) } catch (e: ArithmeticException) { null }

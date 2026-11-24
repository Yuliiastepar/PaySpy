package sk.payspy.testutil

import java.time.LocalDate
import sk.payspy.data.repo.TxInput
import sk.payspy.domain.Currency
import sk.payspy.domain.TxType

/** Test set T6 (design section 8, F6): all EUR, plus the cards Tatra (EUR) and monobank (UAH). */
class T6Fixture(private val f: RepoFixture) {
    var tatra = 0L; private set
    var monobank = 0L; private set
    /** Id of the 10.9. expense of 45,00 (Doprava), used by F6-07. */
    var doprava = 0L; private set

    suspend fun insert(): T6Fixture {
        tatra = f.card("Tatra", Currency.EUR)
        monobank = f.card("monobank", Currency.UAH)
        income(LocalDate.of(2026, 9, 1), 30_000, "Štipendium")
        income(LocalDate.of(2026, 9, 15), 15_050, "Brigáda")
        expense(LocalDate.of(2026, 9, 3), 1_240, "Potraviny")
        expense(LocalDate.of(2026, 9, 5), 860, "Potraviny")
        doprava = expense(LocalDate.of(2026, 9, 10), 4_500, "Doprava")
        expense(LocalDate.of(2026, 9, 12), 12_000, "Bývanie a účty")
        f.tx.addManual(
            TxInput(
                TxType.TRANSFER, LocalDate.of(2026, 9, 8), 20_000, Currency.EUR, tatra,
                transferCardId = monobank, transferAmountMinor = 1_000_000, categoryId = null,
                merchant = null, note = null,
            ),
        )
        income(LocalDate.of(2026, 8, 28), 100_000, "Iný príjem")
        expense(LocalDate.of(2026, 10, 2), 5_000, "Nezaradené")
        return this
    }

    suspend fun income(date: LocalDate, minor: Long, category: String, cur: Currency = Currency.EUR, card: Long = tatra) =
        f.tx.addManual(TxInput(TxType.INCOME, date, minor, cur, card, categoryId = f.cat(category), merchant = null, note = null))

    suspend fun expense(date: LocalDate, minor: Long, category: String, cur: Currency = Currency.EUR, card: Long = tatra) =
        f.tx.addManual(TxInput(TxType.EXPENSE, date, minor, cur, card, categoryId = f.cat(category), merchant = null, note = null))
}

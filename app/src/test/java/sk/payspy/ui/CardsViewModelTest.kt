package sk.payspy.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import sk.payspy.data.repo.TxInput
import sk.payspy.domain.Currency
import sk.payspy.domain.TxType
import sk.payspy.testutil.RepoFixture
import sk.payspy.ui.cards.CardEditorError
import sk.payspy.ui.cards.CardEditorViewModel
import sk.payspy.ui.cards.CardsViewModel
import sk.payspy.ui.cards.CorrectionMessage
import sk.payspy.ui.cards.FreeMoneyUi

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class CardsViewModelTest {
    private lateinit var f: RepoFixture
    private val viewModels = mutableListOf<ViewModel>()

    @Before fun setUp() { Dispatchers.setMain(UnconfinedTestDispatcher()); f = RepoFixture() }
    @After fun tearDown() {
        // Cancel and join every ViewModel coroutine before the DB is closed and Main is reset.
        runBlocking { viewModels.forEach { it.viewModelScope.coroutineContext[Job]?.cancelAndJoin() } }
        viewModels.clear()
        f.close(); Dispatchers.resetMain()
    }

    private fun cardsVm() = CardsViewModel(f.cards).also { viewModels += it }
    private fun editorVm(id: Long? = null) = CardEditorViewModel(f.cards, id).also { viewModels += it }
    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    @Test fun `S3-3 free money in EUR base converts the UAH card and is approximate`() = await {
        f.card("Tatra", Currency.EUR, 10_000)
        f.card("monobank", Currency.UAH, 100_000)
        f.cache(f.d, 500_000)
        f.settings.setBaseCurrency(Currency.EUR)
        val s = cardsVm().uiState.first { it.loaded && it.cards.size == 2 && it.freeMoney.base == Currency.EUR }
        assertEquals(FreeMoneyUi(12_000, Currency.EUR, true), s.freeMoney)
        // Balances stay in each card's own currency (D16).
        assertEquals(10_000L, s.cards.first { it.name == "Tatra" }.balanceMinor)
        assertEquals(Currency.UAH, s.cards.first { it.name == "monobank" }.currency)
        assertEquals(100_000L, s.cards.first { it.name == "monobank" }.balanceMinor)
    }

    @Test fun `S3-3 free money in UAH base converts the EUR card and follows a base switch`() = await {
        f.card("Tatra", Currency.EUR, 10_000)
        f.card("monobank", Currency.UAH, 100_000)
        f.cache(f.d, 500_000)
        val vm = cardsVm()
        vm.uiState.first { it.loaded && it.cards.size == 2 && it.freeMoney.totalMinor == 12_000L }
        f.settings.setBaseCurrency(Currency.UAH)
        val s = vm.uiState.first { it.freeMoney.base == Currency.UAH }
        assertEquals(FreeMoneyUi(600_000, Currency.UAH, true), s.freeMoney)
    }

    @Test fun `S3-3 free money without a cached rate leaves the other currency out and is approximate`() = await {
        f.card("Tatra", Currency.EUR, 10_000)
        f.card("monobank", Currency.UAH, 100_000)
        val s = cardsVm().uiState.first { it.loaded && it.cards.size == 2 }
        assertEquals(FreeMoneyUi(10_000, Currency.EUR, true), s.freeMoney)
    }

    @Test fun `S3-3 single base-currency card gives an exact total and an empty list is loaded`() = await {
        val vm = cardsVm()
        assertTrue(vm.uiState.first { it.loaded }.cards.isEmpty())
        f.card("Tatra", Currency.EUR, 10_005)
        // cards and free money come from two flows: wait until both reflect the new card
        val s = vm.uiState.first { it.cards.size == 1 && it.freeMoney.totalMinor == 10_005L }
        assertEquals(FreeMoneyUi(10_005, Currency.EUR, false), s.freeMoney)
        assertFalse(s.cards[0].approximate)
    }

    @Test fun `S3-3 a converted row marks the card and a row without a rate shows the note flag`() = await {
        val tatra = f.card("Tatra", Currency.EUR, 10_000)
        f.cache(f.d, 500_000)
        f.tx.addManual(
            TxInput(TxType.EXPENSE, f.d, 100_000, Currency.UAH, tatra, categoryId = null, merchant = "Tesco", note = null),
        )
        val s = cardsVm().uiState.first { it.loaded && it.cards.size == 1 && it.cards[0].balanceMinor == 8_000L }
        assertTrue(s.cards[0].approximate)
        assertFalse(s.cards[0].hasRowsWithoutRate)
    }

    @Test fun `S3-1 card editor creates a card with a negative initial balance`() = await {
        val vm = editorVm()
        vm.setName("  "); vm.save()
        assertTrue(CardEditorError.NAME_REQUIRED in vm.uiState.value.errors)
        vm.setName("Tatra"); vm.setBank("Tatra banka"); vm.setCurrency(Currency.UAH); vm.setInitialBalance("abc"); vm.save()
        assertTrue(CardEditorError.BALANCE_INVALID in vm.uiState.value.errors)
        vm.setInitialBalance("-12,40"); vm.save()
        vm.uiState.first { it.finished }
        val card = f.db.cardDao().observeAll().first().single()
        assertEquals(Triple("Tatra", Currency.UAH, -1_240L), Triple(card.name, card.currency, card.initialBalanceMinor))
    }

    @Test fun `S3-1 card editor edits a card but keeps its currency`() = await {
        val id = f.card("Tatra", Currency.EUR, 10_000)
        val vm = editorVm(id)
        val loaded = vm.uiState.first { !it.loading }
        assertEquals("100,00", loaded.initialBalanceText)
        vm.setCurrency(Currency.UAH); vm.setName("Tatra 2"); vm.setInitialBalance("5"); vm.save()
        vm.uiState.first { it.finished }
        val card = f.db.cardDao().getById(id)!!
        assertEquals(Triple("Tatra 2", Currency.EUR, 500L), Triple(card.name, card.currency, card.initialBalanceMinor))
        assertTrue(editorVm(9_999).uiState.first { !it.loading }.notFound)
    }

    @Test fun `S3-1 a second save while saving inserts nothing`() {
        // A queued Main dispatcher keeps the first insert from starting, so the second tap
        // arrives while the first save is still in flight, as on a real double tap.
        val main = StandardTestDispatcher()
        Dispatchers.setMain(main)
        val vm = editorVm()
        vm.setName("Tatra"); vm.setInitialBalance("100")
        vm.save()
        assertTrue(vm.uiState.value.saving)
        vm.save(); vm.save()
        await {
            while (!vm.uiState.value.finished) { main.scheduler.advanceUntilIdle(); delay(10) }
        }
        vm.save()
        main.scheduler.advanceUntilIdle()
        assertEquals(1, await { f.db.cardDao().observeAll().first().size })
    }

    // ------------------------------------------------------------ design 1.4 correction dialog

    private val nov23 = java.time.LocalDate.of(2026, 11, 23).atTime(10, 0).atZone(java.time.ZoneId.of("Europe/Bratislava")).toInstant()

    private fun cardsVmClock() = CardsViewModel(f.cards, f.clock).also { viewModels += it }

    @Test fun `F10-12 dialog preview shows the signed difference and saving updates balance and last correction`() = await {
        f.clock.set(nov23)
        val tatra = f.card("Tatra", Currency.EUR, 10_000)
        val vm = cardsVmClock()
        vm.uiState.first { it.loaded && it.cards.size == 1 }
        vm.openCorrection(tatra)
        var d = vm.uiState.first { it.dialog != null }.dialog!!
        assertEquals(10_000L, d.calculatedMinor)
        assertFalse(d.canSave)
        vm.setCorrectionInput("90,00")
        d = vm.uiState.first { it.dialog?.input == "90,00" }.dialog!!
        assertEquals(-1000L, d.differenceMinor)
        assertEquals("−10,00 €", sk.payspy.domain.MoneyFormatter.format(d.differenceMinor!!, d.currency, signed = true))
        assertTrue(d.canSave)
        vm.saveCorrection()
        val s = vm.uiState.first { it.dialog == null && it.message != null && it.cards[0].balanceMinor == 9_000L }
        assertEquals(CorrectionMessage.Saved(-1000, Currency.EUR), s.message)
        assertEquals(java.time.LocalDate.of(2026, 11, 23), s.cards[0].lastCorrectionDate)
        vm.messageShown()
        assertEquals(null, vm.uiState.first { it.message == null }.message)
    }

    @Test fun `F10-12 invalid input gives an inline error and disables saving, a negative real balance is accepted`() = await {
        f.clock.set(nov23)
        val tatra = f.card("Tatra", Currency.EUR, 10_000)
        val vm = cardsVmClock()
        vm.uiState.first { it.loaded && it.cards.size == 1 }
        vm.openCorrection(tatra)
        vm.uiState.first { it.dialog != null }
        vm.setCorrectionInput("abc")
        var d = vm.uiState.first { it.dialog?.input == "abc" }.dialog!!
        assertTrue(d.invalid); assertFalse(d.canSave); assertEquals(null, d.differenceMinor)
        vm.saveCorrection()
        assertEquals(0, f.db.transactionDao().count())
        vm.setCorrectionInput("-50,00")
        d = vm.uiState.first { it.dialog?.input == "-50,00" }.dialog!!
        assertFalse(d.invalid)
        assertEquals(-15_000L, d.differenceMinor)
        vm.dismissCorrection()
        assertEquals(null, vm.uiState.first { it.dialog == null }.dialog)
    }

    @Test fun `F10-06 an equal balance shows Zostatok sedi and writes nothing`() = await {
        f.clock.set(nov23)
        val tatra = f.card("Tatra", Currency.EUR, 10_000)
        val vm = cardsVmClock()
        vm.uiState.first { it.loaded && it.cards.size == 1 }
        vm.openCorrection(tatra)
        vm.uiState.first { it.dialog != null }
        vm.setCorrectionInput("100")
        vm.uiState.first { it.dialog?.canSave == true }
        vm.saveCorrection()
        val s = vm.uiState.first { it.message != null }
        assertEquals(CorrectionMessage.NoDifference, s.message)
        assertEquals(null, s.dialog)
        assertEquals(0, f.db.transactionDao().count())
        assertEquals(null, s.cards[0].lastCorrectionDate)
    }

    @Test fun `F10-09 a row without a rate gives the rates pending message and writes nothing`() = await {
        f.clock.set(nov23)
        val tatra = f.card("Tatra", Currency.EUR, 10_000)
        f.source.online = false
        f.tx.addManual(
            TxInput(TxType.EXPENSE, f.d, 100_000, Currency.UAH, tatra, categoryId = null, merchant = "Tesco", note = null),
        )
        val vm = cardsVmClock()
        vm.uiState.first { it.loaded && it.cards.size == 1 && it.cards[0].hasRowsWithoutRate }
        vm.openCorrection(tatra)
        vm.uiState.first { it.dialog != null }
        vm.setCorrectionInput("70")
        vm.uiState.first { it.dialog?.canSave == true }
        vm.saveCorrection()
        val s = vm.uiState.first { it.message != null }
        assertEquals(CorrectionMessage.RatesPending(1, 0), s.message)
        assertEquals(1, f.db.transactionDao().count())
    }

    @Test fun `F10-12 the calculated balance in the dialog carries the approximate marker for a converted row`() = await {
        f.clock.set(nov23)
        val tatra = f.card("Tatra", Currency.EUR, 10_000)
        f.cache(f.d, 500_000)
        f.tx.addManual(
            TxInput(TxType.EXPENSE, f.d, 100_000, Currency.UAH, tatra, categoryId = null, merchant = "Silpo", note = null),
        )
        val vm = cardsVmClock()
        vm.uiState.first { it.loaded && it.cards.size == 1 && it.cards[0].approximate }
        vm.openCorrection(tatra)
        val d = vm.uiState.first { it.dialog != null }.dialog!!
        assertTrue(d.approximate)
        assertEquals("~" + sk.payspy.domain.MoneyFormatter.format(d.calculatedMinor, Currency.EUR), d.calculatedText)
    }

    @Test fun `F10-12 the calculated balance in the dialog has no marker when the card has no converted rows`() = await {
        f.clock.set(nov23)
        val tatra = f.card("Tatra", Currency.EUR, 10_000)
        val vm = cardsVmClock()
        vm.uiState.first { it.loaded && it.cards.size == 1 }
        vm.openCorrection(tatra)
        val d = vm.uiState.first { it.dialog != null }.dialog!!
        assertFalse(d.approximate)
        assertEquals(sk.payspy.domain.MoneyFormatter.format(10_000, Currency.EUR), d.calculatedText)
    }

    @Test fun `F10-12 a real balance whose difference overflows is invalid input, not a crash`() = await {
        f.clock.set(nov23)
        val tatra = f.card("Tatra", Currency.EUR, -10_000)
        val vm = cardsVmClock()
        vm.uiState.first { it.loaded && it.cards.size == 1 }
        vm.openCorrection(tatra)
        vm.uiState.first { it.dialog != null }
        vm.setCorrectionInput("92233720368547758,07") // Long.MAX_VALUE minor units; minus −100,00 overflows
        val d = vm.uiState.first { it.dialog?.input == "92233720368547758,07" }.dialog!!
        assertTrue(d.invalid); assertFalse(d.canSave); assertEquals(null, d.differenceMinor)
        vm.saveCorrection()
        assertEquals(0, f.db.transactionDao().count())
    }

    @Test fun `F10-12 an overflow at save time keeps the dialog open with an error instead of crashing`() = await {
        f.clock.set(nov23)
        val tatra = f.card("Tatra", Currency.EUR, 10_000)
        val vm = cardsVmClock()
        vm.uiState.first { it.loaded && it.cards.size == 1 }
        vm.openCorrection(tatra)
        vm.uiState.first { it.dialog != null }
        vm.setCorrectionInput("92233720368547758,07") // fits while the calculated balance is +100,00
        vm.uiState.first { it.dialog?.canSave == true }
        // The balance turns negative before saving, so the repository's subtractExact overflows.
        f.tx.addManual(
            TxInput(TxType.EXPENSE, f.d, 20_000, Currency.EUR, tatra, categoryId = null, merchant = "Tesco", note = null),
        )
        vm.saveCorrection()
        val d = vm.uiState.first { it.dialog?.saving == false && it.dialog?.invalid == true }.dialog!!
        assertFalse(d.canSave)
        assertEquals(null, vm.uiState.value.message)
        assertEquals(1, f.db.transactionDao().count()) // only the expense, no adjustment
    }
}

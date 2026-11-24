package sk.payspy.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import sk.payspy.data.db.entity.TransactionEntity
import sk.payspy.data.repo.TxFilter
import sk.payspy.data.repo.TxInput
import sk.payspy.domain.Currency
import sk.payspy.domain.TxSource
import sk.payspy.domain.TxType
import sk.payspy.testutil.RepoFixture
import sk.payspy.ui.editor.EditorError
import sk.payspy.ui.editor.EditorMode
import sk.payspy.ui.editor.TransactionEditorViewModel
import sk.payspy.ui.transactions.TransactionListViewModel
import sk.payspy.ui.transactions.TxBadge

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class TransactionViewModelsTest {
    private lateinit var f: RepoFixture

    @Before fun setUp() { Dispatchers.setMain(UnconfinedTestDispatcher()); f = RepoFixture() }
    @After fun tearDown() {
        // Stop every ViewModel coroutine before the database and Dispatchers.Main go away.
        runBlocking { viewModels.forEach { it.viewModelScope.coroutineContext[Job]?.cancelAndJoin() } }
        viewModels.clear()
        f.close(); Dispatchers.resetMain()
    }

    private val viewModels = mutableListOf<ViewModel>()

    private fun listVm(initial: TxFilter? = null) =
        TransactionListViewModel(f.tx, f.cards, f.categories, f.settings, f.clock, initial).also { viewModels += it }

    private fun editorVm(id: Long? = null, type: TxType? = null) =
        TransactionEditorViewModel(f.tx, f.cards, f.categories, f.clock, id, type).also { viewModels += it }

    private fun <T> await(block: suspend () -> T): T = runBlocking { withTimeout(10_000) { block() } }

    private fun expense(date: LocalDate, minor: Long, card: Long, cur: Currency = Currency.EUR, category: Long? = null) =
        TxInput(TxType.EXPENSE, date, minor, cur, card, categoryId = category, merchant = "Tesco", note = null)

    @Test fun `list starts in the current month and filter changes narrow the rows`() = await {
        val tatra = f.card("Tatra", Currency.EUR)
        val mono = f.card("monobank", Currency.UAH)
        f.cache(f.d, 500_000)
        f.tx.addManual(expense(f.d, 1_240, tatra, category = f.cat("Potraviny")))
        f.tx.addManual(expense(f.d, 100_000, mono, Currency.UAH, category = f.cat("Doprava")))
        f.tx.addManual(expense(LocalDate.of(2026, 8, 3), 500, tatra))

        val vm = listVm()
        assertEquals(YearMonth.of(2026, 9), vm.uiState.first { it.loaded }.month)
        assertEquals(2, vm.uiState.first { it.loaded }.rows.size)

        vm.setCard(tatra)
        assertEquals(1, vm.uiState.first { it.cardId == tatra && it.rows.size == 1 }.rows.size)
        vm.setCard(null)
        vm.setCategory(f.cat("Doprava"))
        val byCategory = vm.uiState.first { it.categoryId != null && it.rows.size == 1 }
        assertEquals("−20,00 €", byCategory.rows[0].amountText)
        assertTrue(byCategory.rows[0].approximate)
        vm.setCategory(null)
        vm.previousMonth()
        assertEquals(1, vm.uiState.first { it.month == YearMonth.of(2026, 8) && it.rows.size == 1 }.rows.size)
    }

    @Test fun `list rows show base amount, approximate flag, original amount and badges`() = await {
        val mono = f.card("monobank", Currency.UAH)
        f.cache(f.d, 500_000)
        f.tx.addManual(expense(f.d, 100_000, mono, Currency.UAH))                       // converted
        f.db.transactionDao().insert(                                                   // no rate -> bez kurzu
            TransactionEntity(
                type = TxType.EXPENSE, source = TxSource.MANUAL, occurredAt = f.ms(f.d.plusDays(1)),
                createdAt = f.ms(f.d.plusDays(1)), cardId = mono, categoryId = f.cat("Nezaradené"),
                amountMinor = 100_000, currency = Currency.UAH, amountUahMinor = 100_000,
            ),
        )
        f.db.transactionDao().insert(
            TransactionEntity(
                type = TxType.UNRECOGNIZED, source = TxSource.NOTIFICATION, occurredAt = f.ms(f.d),
                receivedAt = f.ms(f.d), createdAt = f.ms(f.d), rawTitle = "Google Wallet", rawText = "Platba bola spracovaná",
            ),
        )
        val rows = listVm().uiState.first { it.loaded && it.rows.size == 3 }.rows
        val converted = rows.first { it.amountText == "−20,00 €" }
        assertTrue(converted.approximate)
        assertEquals("1\u00A0000,00 UAH", converted.originalText)
        val noRate = rows.first { TxBadge.NO_RATE in it.badges }
        assertEquals("−1\u00A0000,00 UAH", noRate.amountText)
        assertFalse(noRate.approximate)
        val unrec = rows.first { it.type == TxType.UNRECOGNIZED }
        assertNull(unrec.amountText)
        assertEquals(listOf(TxBadge.UNRECOGNIZED), unrec.badges)
    }

    @Test fun `editor saves a valid input and finishes`() = await {
        val tatra = f.card("Tatra", Currency.EUR)
        val vm = editorVm()
        vm.uiState.first { it.cards.isNotEmpty() }
        vm.setAmount("12,40"); vm.setCard(tatra); vm.setMerchant("Tesco"); vm.setDate(f.d)
        vm.save()
        assertTrue(vm.uiState.first { it.finished }.errors.isEmpty())
        val row = f.db.transactionDao().getAll().single()
        assertEquals(1_240L, row.amountMinor); assertEquals(tatra, row.cardId); assertEquals(TxSource.MANUAL, row.source)
    }

    @Test fun `editor gives an error state for an invalid amount and saves nothing`() = await {
        val tatra = f.card("Tatra", Currency.EUR)
        val vm = editorVm()
        vm.uiState.first { it.cards.isNotEmpty() }
        vm.setCard(tatra)
        for (bad in listOf("", "abc", "1,234", "-5")) {
            vm.setAmount(bad); vm.save()
            val s = vm.uiState.value
            assertTrue(bad, EditorError.AMOUNT_INVALID in s.errors)
            assertFalse(s.finished)
        }
        assertEquals(0, f.db.transactionDao().count())
    }

    @Test fun `editor requires a card for a manual expense and different cards for a transfer`() = await {
        val tatra = f.card("Tatra", Currency.EUR)
        val mono = f.card("monobank", Currency.UAH)
        val vm = editorVm()
        vm.uiState.first { it.cards.size == 2 }
        vm.setAmount("5"); vm.save()
        assertTrue(EditorError.CARD_REQUIRED in vm.uiState.value.errors)

        vm.setType(TxType.TRANSFER); vm.setCard(tatra); vm.setTransferCard(tatra); vm.save()
        assertTrue(EditorError.TRANSFER_SAME_CARD in vm.uiState.value.errors)

        vm.setTransferCard(mono)
        assertTrue(vm.uiState.value.needsReceivedAmount)
        vm.save()
        assertTrue(EditorError.TRANSFER_AMOUNT_INVALID in vm.uiState.value.errors)
        vm.setTransferAmount("250,00"); vm.save()
        assertTrue(vm.uiState.first { it.finished }.errors.isEmpty())
        val row = f.db.transactionDao().getAll().single()
        assertEquals(TxType.TRANSFER, row.type); assertEquals(25_000L, row.transferAmountMinor)
    }

    @Test fun `F1-07 editor completes an UNRECOGNIZED row and keeps the raw text`() = await {
        val tatra = f.card("Tatra", Currency.EUR)
        val id = f.db.transactionDao().insert(
            TransactionEntity(
                type = TxType.UNRECOGNIZED, source = TxSource.NOTIFICATION, occurredAt = f.ms(f.d),
                receivedAt = f.ms(f.d), createdAt = f.ms(f.d), rawTitle = "Google Wallet", rawText = "Platba bola spracovaná",
            ),
        )
        val vm = editorVm(id)
        val loaded = vm.uiState.first { !it.loading }
        assertEquals(EditorMode.COMPLETE_UNRECOGNIZED, loaded.mode)
        assertEquals("Platba bola spracovaná", loaded.rawText)
        vm.uiState.first { it.cards.isNotEmpty() }
        vm.setAmount("12,40"); vm.setMerchant("Tesco"); vm.setCard(tatra)
        vm.save()
        vm.uiState.first { it.finished }
        val row = f.db.transactionDao().getById(id)!!
        assertEquals(TxType.EXPENSE, row.type)
        assertEquals(1_240L, row.amountMinor); assertEquals("Tesco", row.merchant)
        assertEquals("Platba bola spracovaná", row.rawText)
    }

    @Test fun `editor loads an existing row, shows its stored rate and deletes it`() = await {
        val mono = f.card("monobank", Currency.UAH)
        f.cache(f.d, 500_000)
        val id = f.tx.addManual(expense(f.d, 100_000, mono, Currency.UAH))
        val vm = editorVm(id)
        val s = vm.uiState.first { !it.loading }
        assertEquals(EditorMode.EDIT, s.mode)
        assertEquals("1000,00", s.form.amountText)
        assertTrue(s.showRate); assertEquals(500_000L, s.rate!!.rateX10000); assertEquals(f.d, s.rate!!.rateDate)
        vm.delete()
        vm.uiState.first { it.finished }
        assertEquals(0, f.db.transactionDao().count())
    }

    @Test fun `editor shows bez kurzu for a row without a stored rate and a missing row as not found`() = await {
        val mono = f.card("monobank", Currency.UAH)
        f.source.online = false
        val id = f.tx.addManual(expense(f.d, 100_000, mono, Currency.UAH))
        val s = editorVm(id).uiState.first { !it.loading }
        assertTrue(s.showRate); assertNull(s.rate)
        assertTrue(editorVm(9_999).uiState.first { !it.loading }.notFound)
        assertNotNull(s.form.date)
    }
}

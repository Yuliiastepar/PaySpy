package sk.payspy.data.repo

import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import sk.payspy.domain.CategoryKind
import sk.payspy.domain.Currency
import sk.payspy.domain.TxType
import sk.payspy.testutil.RepoFixture

@RunWith(RobolectricTestRunner::class)
class CategoryAndRuleRepositoryTest {
    private lateinit var f: RepoFixture

    @Before fun setUp() { f = RepoFixture() }
    @After fun tearDown() { f.close() }

    private suspend fun bad(block: suspend () -> Unit) {
        try { block(); fail("expected IllegalArgumentException") } catch (e: IllegalArgumentException) { }
    }

    @Test fun `deleting a category reassigns its transactions to the default and deletes its rules`() = runBlocking {
        val card = f.card("Tatra", Currency.EUR)
        val zabava = f.cat("Zábava")
        val brigada = f.cat("Brigáda")
        f.rules.add("kino", zabava)
        val e = f.tx.addManual(TxInput(TxType.EXPENSE, LocalDate.of(2026, 9, 1), 500, Currency.EUR, card, null, null, zabava, "Kino", null))
        val i = f.tx.addManual(TxInput(TxType.INCOME, LocalDate.of(2026, 9, 1), 500, Currency.EUR, card, null, null, brigada, null, null))
        f.categories.delete(zabava)
        f.categories.delete(brigada)
        assertEquals(f.cat("Nezaradené"), f.db.transactionDao().getById(e)!!.categoryId)
        assertEquals(f.cat("Iný príjem"), f.db.transactionDao().getById(i)!!.categoryId)
        assertNull(f.db.categoryDao().getById(zabava))
        assertTrue(f.db.merchantRuleDao().getAll().isEmpty())
    }

    @Test fun `default categories cannot be deleted and unknown ids are rejected`() = runBlocking {
        bad { f.categories.delete(f.cat("Nezaradené")) }
        bad { f.categories.delete(f.cat("Iný príjem")) }
        bad { f.categories.delete(9999) }
        assertEquals(11, f.db.categoryDao().getAll().size)
    }

    @Test fun `add rename and observe categories`() = runBlocking {
        val id = f.categories.add(" Šport ", CategoryKind.EXPENSE)
        assertEquals("Šport", f.db.categoryDao().getById(id)!!.name)
        f.categories.rename(id, "Šport a voľný čas")
        assertEquals("Šport a voľný čas", f.db.categoryDao().getById(id)!!.name)
        bad { f.categories.add("Potraviny", CategoryKind.EXPENSE) }
        bad { f.categories.add(" ", CategoryKind.EXPENSE) }
        bad { f.categories.rename(id, "Potraviny") }
        f.categories.add("Potraviny", CategoryKind.INCOME) // unique per kind only
        assertEquals(3 + 1, f.categories.observe(CategoryKind.INCOME).first().size)
        assertEquals(8 + 1, f.categories.observe(CategoryKind.EXPENSE).first().size)
        assertEquals(13, f.categories.observe().first().size)
    }

    @Test fun `rules store the normalised pattern and need an expense category`() = runBlocking {
        val id = f.rules.add("  TeScO ", f.cat("Potraviny"))
        assertEquals("tesco", f.db.merchantRuleDao().getAll().single().pattern)
        bad { f.rules.add("tesco", f.cat("Doprava")) }              // duplicate pattern
        bad { f.rules.add("billa", f.cat("Brigáda")) }              // income category
        bad { f.rules.add("   ", f.cat("Doprava")) }
        bad { f.rules.add("x", 9999) }
        f.rules.update(id, "BILLA", f.cat("Doprava"))
        val r = f.rules.observe().first().single()
        assertEquals("billa", r.pattern)
        assertEquals(f.cat("Doprava"), r.categoryId)
        f.rules.update(id, "billa", f.cat("Zdravie")) // same pattern on itself is fine
        bad { f.rules.update(999, "x", f.cat("Doprava")) }
        f.rules.delete(id)
        assertTrue(f.rules.observe().first().isEmpty())
    }
}

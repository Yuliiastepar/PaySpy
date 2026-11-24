package sk.payspy.data

import androidx.room.Room
import java.io.File
import java.time.Duration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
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
import sk.payspy.capture.AllowedPackages
import sk.payspy.capture.CaptureOutcome
import sk.payspy.capture.CaptureService
import sk.payspy.data.db.PaySpyDatabase
import sk.payspy.data.db.SeedCallback
import sk.payspy.data.rates.RateResolver
import sk.payspy.data.repo.TxInput
import sk.payspy.domain.Currency
import sk.payspy.domain.TxSource
import sk.payspy.domain.TxType
import sk.payspy.testutil.RepoFixture

@RunWith(RobolectricTestRunner::class)
class CaptureServiceTest {
    private lateinit var f: RepoFixture
    private lateinit var svc: CaptureService
    private val wallet = AllowedPackages.GOOGLE_WALLET
    private val t = 1_800_000_000_000L

    private fun service(db: PaySpyDatabase, resolver: RateResolver = RateResolver(db.exchangeRateDao(), f.source, f.clock)) =
        CaptureService(
            db, f.clock, resolver, f.rateRepository,
            db.merchantRuleDao(), db.cardDao(), db.transactionDao(),
        )

    @Before fun setUp() {
        f = RepoFixture()
        svc = service(f.db)
    }

    @After fun tearDown() { f.close() }

    private suspend fun notify(title: String?, text: String?, at: Long, s: CaptureService = svc) =
        s.onNotification(wallet, title, text, at)

    private suspend fun tesco(at: Long) = notify("Tesco", "12,40 € · Visa •••• 0000", at)
    private suspend fun rows() = f.db.transactionDao().getAll()

    @Test fun `F1-01 captured payment has all fields within 5 s`() = runBlocking {
        val tatra = f.card("Tatra", Currency.EUR, 10_000)
        f.clock.set(java.time.Instant.ofEpochMilli(t + 1000))
        val out = tesco(t)
        assertTrue(out is CaptureOutcome.Saved)
        val r = rows().single()
        assertEquals(TxType.EXPENSE, r.type)
        assertEquals(TxSource.NOTIFICATION, r.source)
        assertEquals(1240L, r.amountMinor)
        assertEquals(Currency.EUR, r.currency)
        assertEquals("Tesco", r.merchant)
        assertEquals("tesco", r.merchantKey)
        assertEquals(tatra, r.cardId)
        assertEquals(f.cat("Nezaradené"), r.categoryId)
        assertEquals(t, r.occurredAt)
        assertEquals(t, r.receivedAt)
        assertEquals("Tesco", r.rawTitle)
        assertEquals("12,40 € · Visa •••• 0000", r.rawText)
        assertTrue(r.createdAt - r.receivedAt!! <= 5000)
        assertEquals(1000L, r.createdAt - r.receivedAt!!)
        assertNull(r.rateX10000)
    }

    @Test fun `F1-01 merchant rule picks the category`() = runBlocking {
        f.card("Tatra", Currency.EUR)
        f.rules.add("tes", f.cat("Potraviny"))
        tesco(t)
        assertEquals(f.cat("Potraviny"), rows().single().categoryId)
    }

    @Test fun `F1-01 card auto-pick one EUR card is picked`() = runBlocking {
        f.card("Mono", Currency.UAH)
        val tatra = f.card("Tatra", Currency.EUR)
        tesco(t)
        assertEquals(tatra, rows().single().cardId)
    }

    @Test fun `F1-01 card auto-pick two UAH cards gives NULL`() = runBlocking {
        f.card("A", Currency.UAH)
        f.card("B", Currency.UAH)
        notify("Silpo", "250,00 грн", t)
        val r = rows().single()
        assertEquals(Currency.UAH, r.currency)
        assertNull(r.cardId)
    }

    @Test fun `F1-01 card auto-pick no card of that currency gives NULL`() = runBlocking {
        f.card("Tatra", Currency.EUR)
        notify("Silpo", "250,00 грн", t)
        assertNull(rows().single().cardId)
    }

    @Test fun `F1-01 cached exact-date rate fills snapshots`() = runBlocking {
        val date = java.time.Instant.ofEpochMilli(t).atZone(f.zone).toLocalDate()
        f.cache(date, 500_000)
        notify("Silpo", "1 000,00 ₴", t)
        val r = rows().single()
        assertEquals(500_000L, r.rateX10000)
        assertEquals(date, r.rateDate)
        assertEquals(2000L, r.amountEurMinor)
        assertEquals(100_000L, r.amountUahMinor)
        assertFalse(r.rateProvisional)
    }

    @Test fun `F1-04 other package leaves no row`() = runBlocking {
        val out = svc.onNotification("com.facebook.orca", "Jan", "zaplatil som 15 EUR", t)
        assertEquals(CaptureOutcome.IgnoredPackage, out)
        assertEquals(0, f.db.transactionDao().count())
        assertEquals(0, f.source.calls)
    }

    @Test fun `F1-05 unparsable text is stored raw and the next payment works`() = runBlocking {
        val raw = "Platba bola spracovaná  ďalší riadok "
        val out = notify("Google Wallet", raw, t)
        assertTrue(out is CaptureOutcome.Saved && out.type == TxType.UNRECOGNIZED)
        val r = rows().single()
        assertEquals(TxType.UNRECOGNIZED, r.type)
        assertEquals(TxSource.NOTIFICATION, r.source)
        assertEquals(raw, r.rawText)
        assertEquals("Google Wallet", r.rawTitle)
        assertEquals(t, r.receivedAt)
        assertEquals(t, r.occurredAt)
        assertNull(r.amountMinor)
        assertNull(r.currency)
        assertNull(r.categoryId)
        assertNull(r.cardId)
        assertNull(r.rateX10000)
        tesco(t + 5_000)
        val all = rows()
        assertEquals(2, all.size)
        assertEquals(1, all.count { it.type == TxType.EXPENSE && it.amountMinor == 1240L })
    }

    @Test fun `F1-05 null text is stored as UNRECOGNIZED`() = runBlocking {
        notify("Google Wallet", null, t)
        val r = rows().single()
        assertEquals(TxType.UNRECOGNIZED, r.type)
        assertNull(r.rawText)
    }

    @Test fun `re-delivery of the same notification is skipped`() = runBlocking {
        assertTrue(tesco(t) is CaptureOutcome.Saved)
        assertEquals(CaptureOutcome.Redelivery, tesco(t))
        assertEquals(1, rows().size)
    }

    @Test fun `re-delivery of an unrecognised notification is skipped`() = runBlocking {
        notify("Google Wallet", "Platba bola spracovaná", t)
        assertEquals(CaptureOutcome.Redelivery, notify("Google Wallet", "Platba bola spracovaná", t))
        notify("Google Wallet", "Platba bola spracovaná", t + 1)
        assertEquals(2, rows().size)
    }

    @Test fun `re-delivery with null title and text is skipped`() = runBlocking {
        notify(null, null, t)
        assertEquals(CaptureOutcome.Redelivery, notify(null, null, t))
        assertEquals(1, rows().size)
    }

    @Test fun `F9-01 same notification 10 s apart gives one row`() = runBlocking {
        f.card("Tatra", Currency.EUR, 10_000)
        assertTrue(tesco(t) is CaptureOutcome.Saved)
        assertEquals(CaptureOutcome.Duplicate, tesco(t + 10_000))
        assertEquals(1, rows().size)
    }

    @Test fun `F9-02 a boundary 120 s is inclusive`() = runBlocking {
        tesco(t)
        assertEquals(CaptureOutcome.Duplicate, tesco(t + 120_000))
        assertEquals(1, rows().size)
    }

    @Test fun `F9-02 b 121 s gives two rows`() = runBlocking {
        tesco(t)
        assertTrue(tesco(t + 121_000) is CaptureOutcome.Saved)
        assertEquals(2, rows().size)
    }

    @Test fun `F9-03 different amount gives two rows`() = runBlocking {
        tesco(t)
        notify("Tesco", "12,41 €", t + 10_000)
        assertEquals(2, rows().size)
    }

    @Test fun `F9-04 different currency gives two rows`() = runBlocking {
        tesco(t)
        notify("Tesco", "12,40 UAH", t + 10_000)
        assertEquals(2, rows().size)
    }

    @Test fun `F9-05 different merchant gives two rows`() = runBlocking {
        tesco(t)
        notify("Billa", "12,40 €", t + 10_000)
        assertEquals(2, rows().size)
    }

    @Test fun `F9-06 merchant case and edge whitespace are ignored`() = runBlocking {
        notify("TESCO ", "12,40 €", t)
        assertEquals(CaptureOutcome.Duplicate, notify("Tesco", "12,40 €", t + 10_000))
        assertEquals(1, rows().size)
    }

    @Test fun `F9-07 dropped duplicate is not a reference point`() = runBlocking {
        tesco(t)
        assertEquals(CaptureOutcome.Duplicate, tesco(t + 100_000))
        assertTrue(tesco(t + 200_000) is CaptureOutcome.Saved)
        assertEquals(listOf(t, t + 200_000), rows().mapNotNull { it.receivedAt }.sorted())
    }

    @Test fun `F9-08 duplicate check survives closing and reopening a file-backed DB`() = runBlocking {
        val file = File(f.ctx.cacheDir, "f9-08-${System.nanoTime()}.db")
        fun open() = Room.databaseBuilder(f.ctx, PaySpyDatabase::class.java, file.absolutePath)
            .allowMainThreadQueries().addCallback(SeedCallback()).build()
        val db1 = open()
        assertTrue(tesco0(service(db1), t) is CaptureOutcome.Saved)
        db1.close()
        val db2 = open()
        try {
            assertEquals(CaptureOutcome.Duplicate, tesco0(service(db2), t + 30_000))
            assertEquals(1, db2.transactionDao().count())
        } finally {
            db2.close()
            file.delete()
        }
    }

    private suspend fun tesco0(s: CaptureService, at: Long) = notify("Tesco", "12,40 € · Visa •••• 0000", at, s)

    @Test fun `F9-09 manual add after a captured one is not a duplicate`() = runBlocking {
        val tatra = f.card("Tatra", Currency.EUR, 10_000)
        tesco(t)
        val day = java.time.Instant.ofEpochMilli(t).atZone(f.zone).toLocalDate()
        f.tx.addManual(TxInput(TxType.EXPENSE, day, 1240, Currency.EUR, tatra, null, null, null, "Tesco", null))
        assertEquals(2, rows().size)
    }

    @Test fun `F9-10 duplicate does not change the card balance`() = runBlocking {
        val tatra = f.card("Tatra", Currency.EUR, 10_000)
        val date = java.time.Instant.ofEpochMilli(t).atZone(f.zone).toLocalDate()
        f.cache(date, 500_000)
        tesco(t)
        tesco(t + 10_000)
        val b = f.cards.observeWithBalances().first().first { it.card.id == tatra }
        assertEquals(8760L, b.balanceMinor)
    }

    @Test fun `F1-07 continued unrecognised capture is completed by update`() = runBlocking {
        val tatra = f.card("Tatra", Currency.EUR, 10_000)
        notify("Google Wallet", "Platba bola spracovaná", t)
        val stored = rows().single()
        val day = java.time.Instant.ofEpochMilli(t).atZone(f.zone).toLocalDate()
        f.tx.update(stored.id, TxInput(TxType.EXPENSE, day, 1240, Currency.EUR, tatra, null, null, null, "Tesco", null))
        val r = f.db.transactionDao().getById(stored.id)!!
        assertEquals(TxType.EXPENSE, r.type)
        assertEquals(1240L, r.amountMinor)
        assertEquals("Tesco", r.merchant)
        assertEquals(tatra, r.cardId)
        assertEquals("Platba bola spracovaná", r.rawText)
        assertEquals(TxSource.NOTIFICATION, r.source)
        assertEquals(t, r.receivedAt)
        assertNotNull(r.categoryId)
        // it now takes part in dedup (6.5)
        assertEquals(CaptureOutcome.Redelivery, notify("Google Wallet", "Platba bola spracovaná", t))
        assertEquals(CaptureOutcome.Duplicate, notify("Tesco", "12,40 €", t + 1000))
    }

    @Test fun `rate sync enqueued when the captured expense has no cached rate`() = runBlocking {
        assertFalse(f.syncEnqueued())
        tesco(t)
        assertTrue(f.syncEnqueued())
    }

    @Test fun `rate sync not enqueued when an exact-date rate is cached`() = runBlocking {
        f.cache(java.time.Instant.ofEpochMilli(t).atZone(f.zone).toLocalDate(), 500_000)
        tesco(t)
        assertFalse(f.syncEnqueued())
    }

    @Test fun `rate sync not enqueued for ignored packages and unrecognised rows`() = runBlocking {
        svc.onNotification("com.facebook.orca", "Jan", "15 EUR", t)
        notify("Google Wallet", "Platba bola spracovaná", t)
        assertFalse(f.syncEnqueued())
    }

    @Test fun `capture never uses the network`() = runBlocking {
        tesco(t)
        notify("Silpo", "250,00 грн", t + 200_000)
        assertEquals(0, f.source.calls)
    }

    @Test fun `debug build also accepts com_android_shell`() = runBlocking {
        assertTrue("com.android.shell" in AllowedPackages.ALL)
        assertTrue(svc.onNotification("com.android.shell", "Tesco", "12,40 €", t) is CaptureOutcome.Saved)
    }
}

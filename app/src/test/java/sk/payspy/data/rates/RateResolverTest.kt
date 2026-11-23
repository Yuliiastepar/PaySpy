package sk.payspy.data.rates

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import sk.payspy.data.db.PaySpyDatabase
import sk.payspy.data.db.entity.ExchangeRateEntity
import sk.payspy.testutil.FakeRateSource
import sk.payspy.testutil.TestDb

@RunWith(RobolectricTestRunner::class)
class RateResolverTest {
    private lateinit var db: PaySpyDatabase
    private val d = LocalDate.of(2026, 9, 20)

    @Before fun setUp() { db = TestDb.create() }
    @After fun tearDown() { db.close() }

    private fun resolver(src: RateSource) = RateResolver(db.exchangeRateDao(), src)
    private suspend fun cached(date: LocalDate) = db.exchangeRateDao().getByDate(date)?.uahPerEurX10000

    @Test fun `exact hit in cache does not call the source`() = runBlocking {
        db.exchangeRateDao().upsert(ExchangeRateEntity(d, 500000))
        val src = FakeRateSource()
        val r = resolver(src).resolve(d, NetworkPolicy.FULL, Fallback.ALSO_ON_FAILURE)
        assertEquals(RateLookup.Found(d, 500000, false), r)
        assertEquals(0, src.calls)
    }

    @Test fun `exact hit in cache works with NONE policy`() = runBlocking {
        db.exchangeRateDao().upsert(ExchangeRateEntity(d, 500000))
        val r = resolver(FakeRateSource()).resolve(d, NetworkPolicy.NONE, Fallback.NEVER)
        assertEquals(RateLookup.Found(d, 500000, false), r)
    }

    @Test fun `fetch and cache`() = runBlocking {
        val src = FakeRateSource(mutableMapOf(d to 481234L))
        val resolver = resolver(src)
        assertEquals(RateLookup.Found(d, 481234, false), resolver.resolve(d, NetworkPolicy.FULL, Fallback.NEVER))
        assertEquals(481234L, cached(d))
        resolver.resolve(d, NetworkPolicy.FULL, Fallback.NEVER)
        assertEquals(1, src.calls)
    }

    @Test fun `F3-06a NoRateForDate with IF_NO_RATE walks back to a cached day and the rate is final`() = runBlocking {
        db.exchangeRateDao().upsert(ExchangeRateEntity(d.plusDays(1), 510000))
        val src = FakeRateSource()
        val r = resolver(src).resolve(d.plusDays(2), NetworkPolicy.FULL, Fallback.IF_NO_RATE)
        assertEquals(RateLookup.Found(d.plusDays(1), 510000, false), r)
        assertEquals(1, src.calls)
    }

    @Test fun `F3-06b walk-back fetches earlier days and caches the found one`() = runBlocking {
        val src = FakeRateSource(mutableMapOf(d to 490000L))
        // d+2 (Sunday-like) and d+1 have no rate; d has one
        val r = resolver(src).resolve(d.plusDays(2), NetworkPolicy.FULL, Fallback.IF_NO_RATE)
        assertEquals(RateLookup.Found(d, 490000, false), r)
        assertEquals(listOf(d.plusDays(2), d.plusDays(1), d), src.fetchedDates)
        assertEquals(490000L, cached(d))
        assertNull(cached(d.plusDays(2)))
    }

    @Test fun `NoRateForDate with NEVER gives None without walking back`() = runBlocking {
        db.exchangeRateDao().upsert(ExchangeRateEntity(d, 500000))
        val src = FakeRateSource()
        assertEquals(RateLookup.None, resolver(src).resolve(d.plusDays(1), NetworkPolicy.FULL, Fallback.NEVER))
        assertEquals(1, src.calls)
    }

    @Test fun `walk-back stops after 7 days and ends in not reached`() = runBlocking {
        val src = FakeRateSource()
        val r = resolver(src).resolve(d, NetworkPolicy.FULL, Fallback.IF_NO_RATE)
        assertEquals(RateLookup.None, r)
        assertEquals(8, src.calls) // the date itself + 7 earlier days
    }

    @Test fun `nothing within 7 days with ALSO_ON_FAILURE falls to a provisional cached rate`() = runBlocking {
        db.exchangeRateDao().upsert(ExchangeRateEntity(d.minusDays(30), 470000))
        val r = resolver(FakeRateSource()).resolve(d, NetworkPolicy.FULL, Fallback.ALSO_ON_FAILURE)
        assertEquals(RateLookup.Found(d.minusDays(30), 470000, true), r)
    }

    @Test fun `Failed with IF_NO_RATE and NEVER gives None even when an earlier rate is cached`() = runBlocking {
        db.exchangeRateDao().upsert(ExchangeRateEntity(d.minusDays(1), 490000))
        val src = FakeRateSource(online = false)
        assertEquals(RateLookup.None, resolver(src).resolve(d, NetworkPolicy.FULL, Fallback.IF_NO_RATE))
        assertEquals(RateLookup.None, resolver(src).resolve(d, NetworkPolicy.FULL, Fallback.NEVER))
    }

    @Test fun `Failed with ALSO_ON_FAILURE gives a provisional earlier cached rate`() = runBlocking {
        db.exchangeRateDao().upsert(ExchangeRateEntity(d.minusDays(1), 490000))
        db.exchangeRateDao().upsert(ExchangeRateEntity(d.plusDays(3), 520000)) // later: never used
        val r = resolver(FakeRateSource(online = false)).resolve(d, NetworkPolicy.FULL, Fallback.ALSO_ON_FAILURE)
        assertEquals(RateLookup.Found(d.minusDays(1), 490000, true), r)
    }

    @Test fun `Failed during walk-back goes to not reached`() = runBlocking {
        db.exchangeRateDao().upsert(ExchangeRateEntity(d.minusDays(20), 470000))
        val src = FakeRateSource()
        src.failingDates += d.minusDays(1)
        assertEquals(RateLookup.None, resolver(src).resolve(d, NetworkPolicy.FULL, Fallback.IF_NO_RATE))
        val r = resolver(src).resolve(d, NetworkPolicy.FULL, Fallback.ALSO_ON_FAILURE)
        assertEquals(RateLookup.Found(d.minusDays(20), 470000, true), r)
    }

    @Test fun `Failed and nothing cached gives None`() = runBlocking {
        val r = resolver(FakeRateSource(online = false)).resolve(d, NetworkPolicy.FULL, Fallback.ALSO_ON_FAILURE)
        assertEquals(RateLookup.None, r)
    }

    @Test fun `NONE policy never calls the source and counts as not reached`() = runBlocking {
        val src = FakeRateSource(mutableMapOf(d to 500000L))
        assertEquals(RateLookup.None, resolver(src).resolve(d, NetworkPolicy.NONE, Fallback.NEVER))
        db.exchangeRateDao().upsert(ExchangeRateEntity(d.minusDays(2), 480000))
        assertEquals(RateLookup.None, resolver(src).resolve(d, NetworkPolicy.NONE, Fallback.IF_NO_RATE))
        assertEquals(
            RateLookup.Found(d.minusDays(2), 480000, true),
            resolver(src).resolve(d, NetworkPolicy.NONE, Fallback.ALSO_ON_FAILURE),
        )
        assertEquals(0, src.calls)
    }

    @Test fun `FAST policy gives up after 2 seconds, counts as Failed and gives a provisional rate`() = runBlocking {
        db.exchangeRateDao().upsert(ExchangeRateEntity(d.minusDays(1), 490000))
        val slow = object : RateSource {
            override suspend fun fetch(date: LocalDate): FetchResult { delay(10_000); return FetchResult.Rate(500000) }
        }
        val r = resolver(slow).resolve(d, NetworkPolicy.FAST, Fallback.ALSO_ON_FAILURE)
        assertEquals(RateLookup.Found(d.minusDays(1), 490000, true), r)
        assertNull(cached(d))
    }
}

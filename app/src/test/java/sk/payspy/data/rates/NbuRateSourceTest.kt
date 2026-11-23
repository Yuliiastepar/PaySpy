package sk.payspy.data.rates

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class NbuRateSourceTest {
    @Test fun `F3-09 parses recorded NBU response to x10000`() {
        val body = """[{"r030":978,"txt":"Євро","rate":48.1234,"cc":"EUR","exchangedate":"20.09.2026"}]"""
        assertEquals(FetchResult.Rate(481234L), NbuRateSource.parse(body))
    }

    @Test fun `rate with fewer decimals and unknown keys`() {
        val body = """[ { "r030":978,"txt":"Євро","rate":48.785,"cc":"EUR","exchangedate":"20.09.2025","special":null } ]"""
        assertEquals(FetchResult.Rate(487850L), NbuRateSource.parse(body))
    }

    @Test fun `rate with more than 4 decimals is rounded half up`() {
        assertEquals(FetchResult.Rate(481235L), NbuRateSource.parse("""[{"rate":48.12345,"cc":"EUR"}]"""))
    }

    @Test fun `empty array gives NoRateForDate`() { assertEquals(FetchResult.NoRateForDate, NbuRateSource.parse("[]")) }

    @Test fun `malformed gives null`() {
        assertEquals(FetchResult.Failed, NbuRateSource.parse("not json"))
        assertEquals(FetchResult.Failed, NbuRateSource.parse("""{"rate":1}"""))
        assertEquals(FetchResult.Failed, NbuRateSource.parse("""[{"cc":"EUR"}]"""))
        assertEquals(FetchResult.Failed, NbuRateSource.parse("""[{"rate":0,"cc":"EUR"}]"""))
        assertEquals(FetchResult.Failed, NbuRateSource.parse("""[{"rate":-1.5,"cc":"EUR"}]"""))
    }

    @Test fun `fetch maps API answer, empty list and exceptions`() = runBlocking {
        val ok = NbuRateSource(object : NbuApi {
            override suspend fun rate(valcode: String, date: String): List<NbuRateDto> {
                assertEquals("EUR", valcode)
                assertEquals("20260920", date)
                return listOf(NbuRateDto(rate = 50.0, cc = "EUR"))
            }
        })
        assertEquals(FetchResult.Rate(500000L), ok.fetch(LocalDate.of(2026, 9, 20)))
        val empty = NbuRateSource(object : NbuApi {
            override suspend fun rate(valcode: String, date: String) = emptyList<NbuRateDto>()
        })
        assertEquals(FetchResult.NoRateForDate, empty.fetch(LocalDate.of(2026, 9, 20)))
        val failing = NbuRateSource(object : NbuApi {
            override suspend fun rate(valcode: String, date: String): List<NbuRateDto> = throw java.io.IOException("offline")
        })
        assertEquals(FetchResult.Failed, failing.fetch(LocalDate.of(2026, 9, 20)))
    }
}

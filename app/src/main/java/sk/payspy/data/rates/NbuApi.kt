package sk.payspy.data.rates

import kotlinx.serialization.Serializable
import retrofit2.http.GET
import retrofit2.http.Query

/**
 * NBU statdirectory API, base URL https://bank.gov.ua/.
 * The URL and the response shape were confirmed by a live request in the step-4 verification (23 November 2026):
 * /NBUStatService/v1/statdirectory/exchange?valcode=EUR&date=20250920&json
 */
interface NbuApi {
    @GET("NBUStatService/v1/statdirectory/exchange?json")
    suspend fun rate(@Query("valcode") valcode: String, @Query("date") date: String /* yyyyMMdd */): List<NbuRateDto>
}

@Serializable
data class NbuRateDto(val rate: Double? = null, val exchangedate: String? = null, val cc: String? = null)

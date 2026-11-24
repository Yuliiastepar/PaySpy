package sk.payspy.data.rates

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class NbuRateSource(private val api: NbuApi) : RateSource {

    override suspend fun fetch(date: LocalDate): FetchResult =
        try {
            toResult(api.rate("EUR", date.format(DateTimeFormatter.BASIC_ISO_DATE)), date)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FetchResult.Failed
        }

    companion object {
        const val BASE_URL = "https://bank.gov.ua/"

        private val EXCHANGE_DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")

        val json = Json { ignoreUnknownKeys = true }

        /**
         * Empty list -> NoRateForDate. Otherwise the first EUR entry: positive rate -> Rate (x10000, the Double is
         * only used through its string form); missing or non-positive rate -> Failed.
         * If [requested] is given, the answer's `exchangedate` (dd.MM.yyyy) must equal it, else Failed.
         */
        fun toResult(list: List<NbuRateDto>, requested: LocalDate? = null): FetchResult {
            if (list.isEmpty()) return FetchResult.NoRateForDate
            val dto = list.firstOrNull { it.cc == null || it.cc == "EUR" } ?: return FetchResult.Failed
            if (requested != null) {
                val published = try {
                    LocalDate.parse(dto.exchangedate ?: return FetchResult.Failed, EXCHANGE_DATE_FORMAT)
                } catch (e: DateTimeParseException) {
                    return FetchResult.Failed
                }
                if (published != requested) return FetchResult.Failed
            }
            val rate = dto.rate ?: return FetchResult.Failed
            val value = try {
                BigDecimal(rate.toString()).setScale(4, RoundingMode.HALF_UP)
            } catch (e: NumberFormatException) {
                return FetchResult.Failed
            }
            if (value.signum() <= 0) return FetchResult.Failed
            return FetchResult.Rate(value.movePointRight(4).longValueExact())
        }

        /** Parses a raw NBU response body; malformed -> Failed. */
        fun parse(body: String): FetchResult =
            try {
                toResult(json.decodeFromString<List<NbuRateDto>>(body))
            } catch (e: Exception) {
                FetchResult.Failed
            }

        fun create(): NbuRateSource {
            val client = OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .callTimeout(10, TimeUnit.SECONDS)
                .build()
            val retrofit = Retrofit.Builder()
                .baseUrl(BASE_URL)
                .client(client)
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
                .build()
            return NbuRateSource(retrofit.create(NbuApi::class.java))
        }
    }
}

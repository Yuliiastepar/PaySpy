package sk.payspy.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import sk.payspy.data.db.entity.ExchangeRateEntity

@Dao
interface ExchangeRateDao {
    /** Changes only the cache, never transactions (4.6). */
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(rate: ExchangeRateEntity)

    @Query("SELECT * FROM exchange_rate WHERE rate_date = :date")
    suspend fun getByDate(date: LocalDate): ExchangeRateEntity?

    /** Latest cached rate strictly before [date] (fallback, D6). */
    @Query("SELECT * FROM exchange_rate WHERE rate_date < :date ORDER BY rate_date DESC LIMIT 1")
    suspend fun latestBefore(date: LocalDate): ExchangeRateEntity?

    /** Latest cached rate overall (D12). */
    @Query("SELECT * FROM exchange_rate ORDER BY rate_date DESC LIMIT 1")
    suspend fun latest(): ExchangeRateEntity?

    @Query("SELECT * FROM exchange_rate ORDER BY rate_date DESC LIMIT 1")
    fun observeLatest(): Flow<ExchangeRateEntity?>
}

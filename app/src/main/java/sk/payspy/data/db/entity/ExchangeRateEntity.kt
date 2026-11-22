package sk.payspy.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.LocalDate

@Entity(tableName = "exchange_rate")
data class ExchangeRateEntity(
    @PrimaryKey @ColumnInfo(name = "rate_date") val rateDate: LocalDate,
    @ColumnInfo(name = "uah_per_eur_x10000") val uahPerEurX10000: Long,
)

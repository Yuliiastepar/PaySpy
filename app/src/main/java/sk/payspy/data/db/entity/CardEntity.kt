package sk.payspy.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import sk.payspy.domain.Currency

@Entity(tableName = "card")
data class CardEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val bank: String,
    val currency: Currency,
    @ColumnInfo(name = "initial_balance_minor") val initialBalanceMinor: Long,
)

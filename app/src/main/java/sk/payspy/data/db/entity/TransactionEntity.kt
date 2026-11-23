package sk.payspy.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate
import sk.payspy.domain.Currency
import sk.payspy.domain.TxSource
import sk.payspy.domain.TxType

/** Named "transactions" because "transaction" is an SQL keyword (section 4.5). */
@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(CardEntity::class, ["id"], ["card_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(CardEntity::class, ["id"], ["transfer_card_id"], onDelete = ForeignKey.RESTRICT),
        ForeignKey(CategoryEntity::class, ["id"], ["category_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [
        Index("occurred_at"),
        Index("card_id"),
        Index("transfer_card_id"),
        Index("category_id"),
        Index("source", "currency", "amount_minor", "merchant_key", "received_at"),
        Index("received_at"),
    ],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: TxType,
    val source: TxSource,
    @ColumnInfo(name = "occurred_at") val occurredAt: Long,
    @ColumnInfo(name = "received_at") val receivedAt: Long? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "card_id") val cardId: Long? = null,
    @ColumnInfo(name = "transfer_card_id") val transferCardId: Long? = null,
    @ColumnInfo(name = "category_id") val categoryId: Long? = null,
    val merchant: String? = null,
    @ColumnInfo(name = "merchant_key") val merchantKey: String? = null,
    val note: String? = null,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long? = null,
    val currency: Currency? = null,
    @ColumnInfo(name = "transfer_amount_minor") val transferAmountMinor: Long? = null,
    @ColumnInfo(name = "amount_eur_minor") val amountEurMinor: Long? = null,
    @ColumnInfo(name = "amount_uah_minor") val amountUahMinor: Long? = null,
    @ColumnInfo(name = "rate_x10000") val rateX10000: Long? = null,
    @ColumnInfo(name = "rate_date") val rateDate: LocalDate? = null,
    /** true = earlier day's cached rate stored because NBU was unreachable (manual entry only); sync replaces it (4.5, 6.2). */
    @ColumnInfo(name = "rate_provisional", defaultValue = "0") val rateProvisional: Boolean = false,
    @ColumnInfo(name = "raw_title") val rawTitle: String? = null,
    @ColumnInfo(name = "raw_text") val rawText: String? = null,
)

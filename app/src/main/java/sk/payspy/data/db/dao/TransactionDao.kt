package sk.payspy.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import sk.payspy.data.db.entity.TransactionEntity
import sk.payspy.domain.Currency

/** Per-card flows in the card's currency (maps to CardFlows in step 5). */
data class CardFlowRow(
    val incomeMinor: Long,
    val expenseMinor: Long,
    val transferOutMinor: Long,
    val transferInMinor: Long,
    val rowsWithoutRate: Int,
)

data class CategorySumRow(
    val categoryId: Long,
    val name: String,
    val amountMinor: Long,
)

/**
 * In the month/category queries [base] selects the snapshot column: 'EUR' -> amount_eur_minor,
 * anything else -> amount_uah_minor. Pass the Currency enum (converted to its name).
 */
@Dao
interface TransactionDao {
    @Insert suspend fun insert(tx: TransactionEntity): Long
    @Update suspend fun update(tx: TransactionEntity)
    @Query("DELETE FROM transactions WHERE id = :id") suspend fun deleteById(id: Long)
    @Query("SELECT * FROM transactions WHERE id = :id") suspend fun getById(id: Long): TransactionEntity?
    @Query("SELECT * FROM transactions WHERE id = :id") fun observeById(id: Long): Flow<TransactionEntity?>
    @Query("SELECT * FROM transactions ORDER BY occurred_at DESC, id DESC")
    suspend fun getAll(): List<TransactionEntity>
    @Query("SELECT COUNT(*) FROM transactions") suspend fun count(): Int

    /** 6.5 dedup: number of stored notification rows within 120 s (inclusive) with the same key. */
    @Query(
        """SELECT COUNT(*) FROM transactions
           WHERE source = 'NOTIFICATION' AND currency = :currency AND amount_minor = :amountMinor
           AND merchant_key = :merchantKey AND ABS(received_at - :postTime) <= 120000"""
    )
    suspend fun countDuplicates(currency: Currency, amountMinor: Long, merchantKey: String, postTime: Long): Int

    /** 6.4 step 2 re-delivery: same received_at and same raw title + text (NULL-safe). */
    @Query(
        """SELECT COUNT(*) FROM transactions
           WHERE source = 'NOTIFICATION' AND received_at = :receivedAt
           AND raw_title IS :title AND raw_text IS :text"""
    )
    suspend fun countRedeliveries(receivedAt: Long, title: String?, text: String?): Int

    /** 6.8 income/expense total for a type in [fromMs, toMs); NULL snapshots are skipped. */
    @Query(
        """SELECT COALESCE(SUM(CASE :base WHEN 'EUR' THEN amount_eur_minor ELSE amount_uah_minor END), 0)
           FROM transactions WHERE type = :type AND occurred_at >= :fromMs AND occurred_at < :toMs"""
    )
    fun observeSum(type: sk.payspy.domain.TxType, base: Currency, fromMs: Long, toMs: Long): Flow<Long>

    @Query(
        """SELECT COALESCE(SUM(CASE :base WHEN 'EUR' THEN amount_eur_minor ELSE amount_uah_minor END), 0)
           FROM transactions WHERE type = :type AND occurred_at >= :fromMs AND occurred_at < :toMs"""
    )
    suspend fun sum(type: sk.payspy.domain.TxType, base: Currency, fromMs: Long, toMs: Long): Long

    /** 6.8 excludedWithoutRate: INCOME/EXPENSE rows in the month whose base snapshot is NULL. */
    @Query(
        """SELECT COUNT(*) FROM transactions
           WHERE type IN ('INCOME', 'EXPENSE') AND occurred_at >= :fromMs AND occurred_at < :toMs
           AND (CASE :base WHEN 'EUR' THEN amount_eur_minor ELSE amount_uah_minor END) IS NULL"""
    )
    fun observeExcludedCount(base: Currency, fromMs: Long, toMs: Long): Flow<Int>

    @Query(
        """SELECT COUNT(*) FROM transactions
           WHERE type IN ('INCOME', 'EXPENSE') AND occurred_at >= :fromMs AND occurred_at < :toMs
           AND (CASE :base WHEN 'EUR' THEN amount_eur_minor ELSE amount_uah_minor END) IS NULL"""
    )
    suspend fun excludedCount(base: Currency, fromMs: Long, toMs: Long): Int

    /** 6.8 category sums for EXPENSE rows; unset snapshots and non-positive sums are left out. */
    @Query(
        """SELECT t.category_id AS categoryId, c.name AS name,
                  SUM(CASE :base WHEN 'EUR' THEN t.amount_eur_minor ELSE t.amount_uah_minor END) AS amountMinor
           FROM transactions t JOIN category c ON c.id = t.category_id
           WHERE t.type = 'EXPENSE' AND t.occurred_at >= :fromMs AND t.occurred_at < :toMs
           AND (CASE :base WHEN 'EUR' THEN t.amount_eur_minor ELSE t.amount_uah_minor END) IS NOT NULL
           GROUP BY t.category_id, c.name
           HAVING SUM(CASE :base WHEN 'EUR' THEN t.amount_eur_minor ELSE t.amount_uah_minor END) > 0
           ORDER BY amountMinor DESC, c.name ASC"""
    )
    fun observeCategorySums(base: Currency, fromMs: Long, toMs: Long): Flow<List<CategorySumRow>>

    @Query(
        """SELECT t.category_id AS categoryId, c.name AS name,
                  SUM(CASE :base WHEN 'EUR' THEN t.amount_eur_minor ELSE t.amount_uah_minor END) AS amountMinor
           FROM transactions t JOIN category c ON c.id = t.category_id
           WHERE t.type = 'EXPENSE' AND t.occurred_at >= :fromMs AND t.occurred_at < :toMs
           AND (CASE :base WHEN 'EUR' THEN t.amount_eur_minor ELSE t.amount_uah_minor END) IS NOT NULL
           GROUP BY t.category_id, c.name
           HAVING SUM(CASE :base WHEN 'EUR' THEN t.amount_eur_minor ELSE t.amount_uah_minor END) > 0
           ORDER BY amountMinor DESC, c.name ASC"""
    )
    suspend fun categorySums(base: Currency, fromMs: Long, toMs: Long): List<CategorySumRow>

    /** 6.7 card flows in the card's currency ([cardCurrency] must be the card's currency). */
    @Query(
        """SELECT
             COALESCE(SUM(CASE WHEN type = 'INCOME' AND card_id = :cardId
               THEN CASE :cardCurrency WHEN 'EUR' THEN amount_eur_minor ELSE amount_uah_minor END END), 0) AS incomeMinor,
             COALESCE(SUM(CASE WHEN type = 'EXPENSE' AND card_id = :cardId
               THEN CASE :cardCurrency WHEN 'EUR' THEN amount_eur_minor ELSE amount_uah_minor END END), 0) AS expenseMinor,
             COALESCE(SUM(CASE WHEN type = 'TRANSFER' AND card_id = :cardId THEN amount_minor END), 0) AS transferOutMinor,
             COALESCE(SUM(CASE WHEN type = 'TRANSFER' AND transfer_card_id = :cardId THEN transfer_amount_minor END), 0) AS transferInMinor,
             COALESCE(SUM(CASE WHEN type IN ('INCOME', 'EXPENSE') AND card_id = :cardId
               AND (CASE :cardCurrency WHEN 'EUR' THEN amount_eur_minor ELSE amount_uah_minor END) IS NULL
               THEN 1 ELSE 0 END), 0) AS rowsWithoutRate
           FROM transactions WHERE card_id = :cardId OR transfer_card_id = :cardId"""
    )
    fun observeCardFlows(cardId: Long, cardCurrency: Currency): Flow<CardFlowRow>

    @Query(
        """SELECT
             COALESCE(SUM(CASE WHEN type = 'INCOME' AND card_id = :cardId
               THEN CASE :cardCurrency WHEN 'EUR' THEN amount_eur_minor ELSE amount_uah_minor END END), 0) AS incomeMinor,
             COALESCE(SUM(CASE WHEN type = 'EXPENSE' AND card_id = :cardId
               THEN CASE :cardCurrency WHEN 'EUR' THEN amount_eur_minor ELSE amount_uah_minor END END), 0) AS expenseMinor,
             COALESCE(SUM(CASE WHEN type = 'TRANSFER' AND card_id = :cardId THEN amount_minor END), 0) AS transferOutMinor,
             COALESCE(SUM(CASE WHEN type = 'TRANSFER' AND transfer_card_id = :cardId THEN transfer_amount_minor END), 0) AS transferInMinor,
             COALESCE(SUM(CASE WHEN type IN ('INCOME', 'EXPENSE') AND card_id = :cardId
               AND (CASE :cardCurrency WHEN 'EUR' THEN amount_eur_minor ELSE amount_uah_minor END) IS NULL
               THEN 1 ELSE 0 END), 0) AS rowsWithoutRate
           FROM transactions WHERE card_id = :cardId OR transfer_card_id = :cardId"""
    )
    suspend fun cardFlows(cardId: Long, cardCurrency: Currency): CardFlowRow

    /** 6.2 syncPending: EXPENSE/INCOME rows without a stored rate or with a provisional one. */
    @Query(
        """SELECT * FROM transactions WHERE type IN ('EXPENSE', 'INCOME')
           AND (rate_x10000 IS NULL OR rate_provisional = 1) ORDER BY occurred_at, id"""
    )
    suspend fun getRowsWithoutRate(): List<TransactionEntity>

    /**
     * Conditional rate write (5.2, F3-05): only touches the rate columns and snapshots, and only if the row is
     * still an EXPENSE/INCOME with the date, amount and currency the snapshots were computed from and still
     * has no rate or a provisional one. Sets rate_provisional = 0. Returns rows changed.
     */
    @Query(
        """UPDATE transactions SET rate_x10000 = :rate, rate_date = :rateDate, rate_provisional = 0,
           amount_eur_minor = :eurMinor, amount_uah_minor = :uahMinor
           WHERE id = :id AND type IN ('EXPENSE', 'INCOME') AND occurred_at = :occurredAt
           AND amount_minor = :amountMinor AND currency = :currency
           AND (rate_x10000 IS NULL OR rate_provisional = 1)"""
    )
    suspend fun applyFinalRate(
        id: Long, rate: Long, rateDate: java.time.LocalDate, eurMinor: Long, uahMinor: Long,
        occurredAt: Long, amountMinor: Long, currency: Currency,
    ): Int

    /** 4.3 category deletion: move rows to the default category of the same kind. */
    @Query("UPDATE transactions SET category_id = :toId WHERE category_id = :fromId")
    suspend fun reassignCategory(fromId: Long, toId: Long)
}

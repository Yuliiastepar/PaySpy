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
    val convertedRows: Int,
    val adjustmentMinor: Long,
    val provisionalRows: Int,
    val lastAdjustmentAt: Long?,
)

/** Transaction row plus the names the list and editor show (5.3). */
data class TransactionWithRefs(
    @androidx.room.Embedded val tx: TransactionEntity,
    val cardName: String?,
    val cardCurrency: Currency?,
    val transferCardName: String?,
    val categoryName: String?,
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

    /** 5.3 list: rows of one month with card/category names; card filter matches card_id OR transfer_card_id. */
    @Query(
        """SELECT t.*, c.name AS cardName, c.currency AS cardCurrency, tc.name AS transferCardName,
                  cat.name AS categoryName
           FROM transactions t
           LEFT JOIN card c ON c.id = t.card_id
           LEFT JOIN card tc ON tc.id = t.transfer_card_id
           LEFT JOIN category cat ON cat.id = t.category_id
           WHERE t.occurred_at >= :fromMs AND t.occurred_at < :toMs
           AND (:categoryId IS NULL OR t.category_id = :categoryId)
           AND (:cardId IS NULL OR t.card_id = :cardId OR t.transfer_card_id = :cardId)
           ORDER BY t.occurred_at DESC, t.id DESC"""
    )
    fun observeWithRefs(fromMs: Long, toMs: Long, categoryId: Long?, cardId: Long?): Flow<List<TransactionWithRefs>>

    @Query(
        """SELECT t.*, c.name AS cardName, c.currency AS cardCurrency, tc.name AS transferCardName,
                  cat.name AS categoryName
           FROM transactions t
           LEFT JOIN card c ON c.id = t.card_id
           LEFT JOIN card tc ON tc.id = t.transfer_card_id
           LEFT JOIN category cat ON cat.id = t.category_id
           WHERE t.id = :id"""
    )
    fun observeByIdWithRefs(id: Long): Flow<TransactionWithRefs?>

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

    /** 6.8 approximate: counted INCOME/EXPENSE rows (base snapshot set) whose original currency differs from base. */
    @Query(
        """SELECT COUNT(*) FROM transactions
           WHERE type IN ('INCOME', 'EXPENSE') AND occurred_at >= :fromMs AND occurred_at < :toMs
           AND currency <> :base
           AND (CASE :base WHEN 'EUR' THEN amount_eur_minor ELSE amount_uah_minor END) IS NOT NULL"""
    )
    fun observeConvertedCount(base: Currency, fromMs: Long, toMs: Long): Flow<Int>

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

    /**
     * 6.7 card flows in the card's own currency. The currency is read from the joined `card` row, never passed
     * in by the caller. An unknown card id gives all zeros.
     */
    @Query(
        """SELECT
             COALESCE(SUM(CASE WHEN t.type = 'INCOME' AND t.card_id = c.id
               THEN CASE c.currency WHEN 'EUR' THEN t.amount_eur_minor ELSE t.amount_uah_minor END END), 0) AS incomeMinor,
             COALESCE(SUM(CASE WHEN t.type = 'EXPENSE' AND t.card_id = c.id
               THEN CASE c.currency WHEN 'EUR' THEN t.amount_eur_minor ELSE t.amount_uah_minor END END), 0) AS expenseMinor,
             COALESCE(SUM(CASE WHEN t.type = 'TRANSFER' AND t.card_id = c.id THEN t.amount_minor END), 0) AS transferOutMinor,
             COALESCE(SUM(CASE WHEN t.type = 'TRANSFER' AND t.transfer_card_id = c.id THEN t.transfer_amount_minor END), 0) AS transferInMinor,
             COALESCE(SUM(CASE WHEN t.type IN ('INCOME', 'EXPENSE') AND t.card_id = c.id
               AND (CASE c.currency WHEN 'EUR' THEN t.amount_eur_minor ELSE t.amount_uah_minor END) IS NULL
               THEN 1 ELSE 0 END), 0) AS rowsWithoutRate,
             COALESCE(SUM(CASE WHEN t.type IN ('INCOME', 'EXPENSE') AND t.card_id = c.id
               AND (CASE c.currency WHEN 'EUR' THEN t.amount_eur_minor ELSE t.amount_uah_minor END) IS NOT NULL
               AND t.currency <> c.currency
               THEN 1 ELSE 0 END), 0) AS convertedRows,
             COALESCE(SUM(CASE WHEN t.type = 'ADJUSTMENT' AND t.card_id = c.id THEN t.amount_minor END), 0) AS adjustmentMinor,
             COALESCE(SUM(CASE WHEN t.type IN ('INCOME', 'EXPENSE') AND t.card_id = c.id
               AND t.rate_provisional = 1 THEN 1 ELSE 0 END), 0) AS provisionalRows,
             MAX(CASE WHEN t.type = 'ADJUSTMENT' AND t.card_id = c.id THEN t.occurred_at END) AS lastAdjustmentAt
           FROM card c LEFT JOIN transactions t ON (t.card_id = c.id OR t.transfer_card_id = c.id)
           WHERE c.id = :cardId"""
    )
    fun observeCardFlows(cardId: Long): Flow<CardFlowRow>

    @Query(
        """SELECT
             COALESCE(SUM(CASE WHEN t.type = 'INCOME' AND t.card_id = c.id
               THEN CASE c.currency WHEN 'EUR' THEN t.amount_eur_minor ELSE t.amount_uah_minor END END), 0) AS incomeMinor,
             COALESCE(SUM(CASE WHEN t.type = 'EXPENSE' AND t.card_id = c.id
               THEN CASE c.currency WHEN 'EUR' THEN t.amount_eur_minor ELSE t.amount_uah_minor END END), 0) AS expenseMinor,
             COALESCE(SUM(CASE WHEN t.type = 'TRANSFER' AND t.card_id = c.id THEN t.amount_minor END), 0) AS transferOutMinor,
             COALESCE(SUM(CASE WHEN t.type = 'TRANSFER' AND t.transfer_card_id = c.id THEN t.transfer_amount_minor END), 0) AS transferInMinor,
             COALESCE(SUM(CASE WHEN t.type IN ('INCOME', 'EXPENSE') AND t.card_id = c.id
               AND (CASE c.currency WHEN 'EUR' THEN t.amount_eur_minor ELSE t.amount_uah_minor END) IS NULL
               THEN 1 ELSE 0 END), 0) AS rowsWithoutRate,
             COALESCE(SUM(CASE WHEN t.type IN ('INCOME', 'EXPENSE') AND t.card_id = c.id
               AND (CASE c.currency WHEN 'EUR' THEN t.amount_eur_minor ELSE t.amount_uah_minor END) IS NOT NULL
               AND t.currency <> c.currency
               THEN 1 ELSE 0 END), 0) AS convertedRows,
             COALESCE(SUM(CASE WHEN t.type = 'ADJUSTMENT' AND t.card_id = c.id THEN t.amount_minor END), 0) AS adjustmentMinor,
             COALESCE(SUM(CASE WHEN t.type IN ('INCOME', 'EXPENSE') AND t.card_id = c.id
               AND t.rate_provisional = 1 THEN 1 ELSE 0 END), 0) AS provisionalRows,
             MAX(CASE WHEN t.type = 'ADJUSTMENT' AND t.card_id = c.id THEN t.occurred_at END) AS lastAdjustmentAt
           FROM card c LEFT JOIN transactions t ON (t.card_id = c.id OR t.transfer_card_id = c.id)
           WHERE c.id = :cardId"""
    )
    suspend fun cardFlows(cardId: Long): CardFlowRow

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

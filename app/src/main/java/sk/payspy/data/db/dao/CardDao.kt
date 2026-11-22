package sk.payspy.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import sk.payspy.data.db.entity.CardEntity
import sk.payspy.domain.Currency

@Dao
interface CardDao {
    @Insert suspend fun insert(card: CardEntity): Long
    @Update suspend fun update(card: CardEntity)
    @Query("SELECT * FROM card WHERE id = :id") suspend fun getById(id: Long): CardEntity?
    @Query("SELECT * FROM card ORDER BY id") suspend fun getAll(): List<CardEntity>
    @Query("SELECT * FROM card ORDER BY id") fun observeAll(): Flow<List<CardEntity>>
    @Query("SELECT * FROM card WHERE currency = :currency ORDER BY id")
    suspend fun getByCurrency(currency: Currency): List<CardEntity>
}

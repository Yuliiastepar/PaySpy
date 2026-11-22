package sk.payspy.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import sk.payspy.data.db.entity.MerchantRuleEntity

@Dao
interface MerchantRuleDao {
    @Insert suspend fun insert(rule: MerchantRuleEntity): Long
    @Update suspend fun update(rule: MerchantRuleEntity)
    @Query("DELETE FROM merchant_rule WHERE id = :id") suspend fun deleteById(id: Long)
    @Query("DELETE FROM merchant_rule WHERE category_id = :categoryId") suspend fun deleteByCategory(categoryId: Long)
    @Query("SELECT * FROM merchant_rule ORDER BY id") suspend fun getAll(): List<MerchantRuleEntity>
    @Query("SELECT * FROM merchant_rule ORDER BY id") fun observeAll(): Flow<List<MerchantRuleEntity>>
}

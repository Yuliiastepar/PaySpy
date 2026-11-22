package sk.payspy.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import sk.payspy.data.db.entity.CategoryEntity
import sk.payspy.domain.CategoryKind

@Dao
interface CategoryDao {
    @Insert suspend fun insert(category: CategoryEntity): Long
    @Update suspend fun update(category: CategoryEntity)
    @Query("DELETE FROM category WHERE id = :id AND is_default = 0") suspend fun deleteNonDefault(id: Long): Int
    @Query("SELECT * FROM category WHERE id = :id") suspend fun getById(id: Long): CategoryEntity?
    @Query("SELECT * FROM category WHERE kind = :kind AND is_default = 1 LIMIT 1")
    suspend fun getDefault(kind: CategoryKind): CategoryEntity?
    @Query("SELECT * FROM category ORDER BY id") suspend fun getAll(): List<CategoryEntity>
    @Query("SELECT * FROM category ORDER BY id") fun observeAll(): Flow<List<CategoryEntity>>
    @Query("SELECT * FROM category WHERE kind = :kind ORDER BY id")
    fun observeByKind(kind: CategoryKind): Flow<List<CategoryEntity>>
}

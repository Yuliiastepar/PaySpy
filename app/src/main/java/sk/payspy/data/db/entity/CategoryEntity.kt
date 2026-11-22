package sk.payspy.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import sk.payspy.domain.CategoryKind

@Entity(tableName = "category", indices = [Index(value = ["name", "kind"], unique = true)])
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val kind: CategoryKind,
    @ColumnInfo(name = "is_default") val isDefault: Boolean,
)

package sk.payspy.data.repo

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import sk.payspy.data.db.PaySpyDatabase
import sk.payspy.data.db.entity.CategoryEntity
import sk.payspy.domain.CategoryKind

class CategoryRepository(private val db: PaySpyDatabase) {
    private val dao = db.categoryDao()

    fun observe(kind: CategoryKind? = null): Flow<List<CategoryEntity>> =
        if (kind == null) dao.observeAll() else dao.observeByKind(kind)

    suspend fun add(name: String, kind: CategoryKind): Long {
        val n = checkName(name)
        require(dao.getAll().none { it.kind == kind && it.name == n }) { "Kategória s týmto názvom už existuje." }
        return dao.insert(CategoryEntity(name = n, kind = kind, isDefault = false))
    }

    suspend fun rename(id: Long, name: String) {
        val n = checkName(name)
        val c = requireNotNull(dao.getById(id)) { "Kategória neexistuje." }
        require(dao.getAll().none { it.id != id && it.kind == c.kind && it.name == n }) {
            "Kategória s týmto názvom už existuje."
        }
        dao.update(c.copy(name = n))
    }

    /** 4.3: in one DB transaction the rows move to the default category of the same kind and the rules go. */
    suspend fun delete(id: Long) {
        db.withTransaction {
            val c = requireNotNull(dao.getById(id)) { "Kategória neexistuje." }
            require(!c.isDefault) { "Predvolenú kategóriu nemožno vymazať." }
            val default = requireNotNull(dao.getDefault(c.kind)) { "Chýba predvolená kategória." }
            db.transactionDao().reassignCategory(id, default.id)
            db.merchantRuleDao().deleteByCategory(id)
            dao.deleteNonDefault(id)
        }
    }

    private fun checkName(name: String): String {
        val n = name.trim()
        require(n.isNotEmpty()) { "Názov nesmie byť prázdny." }
        return n
    }
}

package sk.payspy.data.repo

import kotlinx.coroutines.flow.Flow
import sk.payspy.data.db.dao.CategoryDao
import sk.payspy.data.db.dao.MerchantRuleDao
import sk.payspy.data.db.entity.MerchantRuleEntity
import sk.payspy.domain.CategoryKind
import sk.payspy.domain.merchantKey

class RuleRepository(private val ruleDao: MerchantRuleDao, private val categoryDao: CategoryDao) {
    fun observe(): Flow<List<MerchantRuleEntity>> = ruleDao.observeAll()

    /** Stores merchantKey(pattern); the category must be an EXPENSE category (4.4). */
    suspend fun add(pattern: String, categoryId: Long): Long {
        val key = check(pattern, categoryId, ignoreId = null)
        return ruleDao.insert(MerchantRuleEntity(pattern = key, categoryId = categoryId))
    }

    suspend fun update(id: Long, pattern: String, categoryId: Long) {
        val existing = requireNotNull(ruleDao.getAll().firstOrNull { it.id == id }) { "Pravidlo neexistuje." }
        val key = check(pattern, categoryId, ignoreId = id)
        ruleDao.update(existing.copy(pattern = key, categoryId = categoryId))
    }

    suspend fun delete(id: Long) = ruleDao.deleteById(id)

    private suspend fun check(pattern: String, categoryId: Long, ignoreId: Long?): String {
        val key = merchantKey(pattern)
        require(key.isNotEmpty()) { "Vzor nesmie byť prázdny." }
        val c = requireNotNull(categoryDao.getById(categoryId)) { "Kategória neexistuje." }
        require(c.kind == CategoryKind.EXPENSE) { "Pravidlo môže viesť len do kategórie výdavkov." }
        require(ruleDao.getAll().none { it.id != ignoreId && it.pattern == key }) { "Pravidlo s týmto vzorom už existuje." }
        return key
    }
}

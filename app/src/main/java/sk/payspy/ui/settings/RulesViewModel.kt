package sk.payspy.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import sk.payspy.data.db.entity.CategoryEntity
import sk.payspy.data.repo.CategoryRepository
import sk.payspy.data.repo.RuleRepository
import sk.payspy.domain.CategoryKind

data class RuleRowUi(val id: Long, val pattern: String, val categoryId: Long, val categoryName: String)

data class RulesUiState(
    val rules: List<RuleRowUi> = emptyList(),
    /** EXPENSE categories only (4.4). */
    val categories: List<CategoryEntity> = emptyList(),
    val error: String? = null,
)

class RulesViewModel(private val rules: RuleRepository, categories: CategoryRepository) : ViewModel() {
    private val error = MutableStateFlow<String?>(null)

    val uiState: StateFlow<RulesUiState> = combine(
        rules.observe(), categories.observe(CategoryKind.EXPENSE), error,
    ) { rs, cats, e ->
        val names = cats.associate { it.id to it.name }
        RulesUiState(
            rules = rs.map { RuleRowUi(it.id, it.pattern, it.categoryId, names[it.categoryId] ?: "?") },
            categories = cats,
            error = e,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RulesUiState())

    fun add(pattern: String, categoryId: Long) = run { rules.add(pattern, categoryId) }
    fun update(id: Long, pattern: String, categoryId: Long) = run { rules.update(id, pattern, categoryId) }
    fun delete(id: Long) = run { rules.delete(id) }
    fun dismissError() { error.value = null }

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch {
            error.value = try {
                block(); null
            } catch (e: IllegalArgumentException) {
                e.message
            } catch (e: android.database.sqlite.SQLiteConstraintException) {
                // Unique index hit by a racing second insert (e.g. double tap): same message as the pre-check.
                "Pravidlo s týmto vzorom už existuje."
            }
        }
    }
}

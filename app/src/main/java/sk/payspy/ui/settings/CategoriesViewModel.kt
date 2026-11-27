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
import sk.payspy.domain.CategoryKind

data class CategoriesUiState(
    val expense: List<CategoryEntity> = emptyList(),
    val income: List<CategoryEntity> = emptyList(),
    /** Slovak message of the last failed add/rename/delete (repository validation). */
    val error: String? = null,
)

class CategoriesViewModel(private val categories: CategoryRepository) : ViewModel() {
    private val error = MutableStateFlow<String?>(null)

    val uiState: StateFlow<CategoriesUiState> = combine(categories.observe(), error) { all, e ->
        CategoriesUiState(
            expense = all.filter { it.kind == CategoryKind.EXPENSE },
            income = all.filter { it.kind == CategoryKind.INCOME },
            error = e,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoriesUiState())

    fun add(name: String, kind: CategoryKind) = run { categories.add(name, kind) }
    fun rename(id: Long, name: String) = run { categories.rename(id, name) }
    fun delete(id: Long) = run { categories.delete(id) }
    fun dismissError() { error.value = null }

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch {
            error.value = try {
                block(); null
            } catch (e: IllegalArgumentException) {
                e.message
            } catch (e: android.database.sqlite.SQLiteConstraintException) {
                // Unique index hit by a racing second insert (e.g. double tap): same message as the pre-check.
                "Kategória s týmto názvom už existuje."
            }
        }
    }
}

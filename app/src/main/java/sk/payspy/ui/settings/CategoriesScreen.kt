package sk.payspy.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import sk.payspy.R
import sk.payspy.data.db.entity.CategoryEntity
import sk.payspy.domain.CategoryKind

private sealed interface CatDialog {
    data class Add(val kind: CategoryKind) : CatDialog
    data class Rename(val category: CategoryEntity) : CatDialog
    data class Delete(val category: CategoryEntity) : CatDialog
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoriesScreen(viewModel: CategoriesViewModel, onClose: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<CatDialog?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.categories_title)) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            state.error?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            section(R.string.categories_expenses, state.expense, CategoryKind.EXPENSE, { dialog = it })
            section(R.string.categories_income, state.income, CategoryKind.INCOME, { dialog = it })
        }
    }
    when (val d = dialog) {
        null -> Unit
        is CatDialog.Add -> NameDialog(R.string.categories_add, "", { dialog = null }) { viewModel.add(it, d.kind); dialog = null }
        is CatDialog.Rename -> NameDialog(R.string.categories_rename, d.category.name, { dialog = null }) {
            viewModel.rename(d.category.id, it); dialog = null
        }
        is CatDialog.Delete -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(stringResource(R.string.categories_delete_title, d.category.name)) },
            text = { Text(stringResource(R.string.categories_delete_text)) },
            confirmButton = { TextButton(onClick = { viewModel.delete(d.category.id); dialog = null }) { Text(stringResource(R.string.common_delete)) } },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.section(
    title: Int, list: List<CategoryEntity>, kind: CategoryKind, open: (CatDialog) -> Unit,
) {
    item {
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { open(CatDialog.Add(kind)) }) { Text(stringResource(R.string.common_add)) }
        }
    }
    items(list, key = { it.id }) { c ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Text(c.name)
                if (c.isDefault) Text(stringResource(R.string.categories_default), style = MaterialTheme.typography.labelSmall)
            }
            TextButton(onClick = { open(CatDialog.Rename(c)) }) { Text(stringResource(R.string.categories_rename)) }
            if (!c.isDefault) TextButton(onClick = { open(CatDialog.Delete(c)) }) { Text(stringResource(R.string.common_delete)) }
        }
    }
}

/** Single text field dialog shared by Categories and Rules. */
@Composable
internal fun NameDialog(title: Int, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { OutlinedTextField(text, { text = it }, singleLine = true, label = { Text(stringResource(R.string.categories_name)) }) },
        confirmButton = { TextButton(onClick = { onConfirm(text) }) { Text(stringResource(R.string.common_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

package sk.payspy.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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

/** [rule] null = adding a new rule. */
private data class RuleEdit(val rule: RuleRowUi?)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesScreen(viewModel: RulesViewModel, onClose: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var edit by remember { mutableStateOf<RuleEdit?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.rules_title)) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { viewModel.dismissError(); edit = RuleEdit(null) }) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.rules_add))
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.rules.isEmpty()) {
                Text(stringResource(R.string.rules_empty), Modifier.padding(top = 16.dp))
            }
            LazyColumn {
                items(state.rules, key = { it.id }) { r ->
                    Row(
                        Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("${r.pattern} → ${r.categoryName}", Modifier.weight(1f))
                        TextButton(onClick = { viewModel.dismissError(); edit = RuleEdit(r) }) { Text(stringResource(R.string.categories_rename)) }
                        TextButton(onClick = { viewModel.delete(r.id) }) { Text(stringResource(R.string.common_delete)) }
                    }
                }
            }
        }
    }
    edit?.let { e ->
        RuleDialog(
            initial = e.rule, categories = state.categories, onDismiss = { edit = null },
            onConfirm = { pattern, categoryId ->
                if (e.rule == null) viewModel.add(pattern, categoryId) else viewModel.update(e.rule.id, pattern, categoryId)
                edit = null
            },
        )
    }
}

@Composable
private fun RuleDialog(
    initial: RuleRowUi?, categories: List<CategoryEntity>, onDismiss: () -> Unit, onConfirm: (String, Long) -> Unit,
) {
    var pattern by remember { mutableStateOf(initial?.pattern ?: "") }
    var categoryId by remember { mutableStateOf(initial?.categoryId ?: categories.firstOrNull()?.id) }
    var open by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (initial == null) R.string.rules_add else R.string.rules_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    pattern, { pattern = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.rules_pattern)) },
                )
                Box {
                    OutlinedButton(onClick = { open = true }, Modifier.fillMaxWidth()) {
                        Text(categories.firstOrNull { it.id == categoryId }?.name ?: stringResource(R.string.rules_pick_category))
                    }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        categories.forEach { c ->
                            DropdownMenuItem(text = { Text(c.name) }, onClick = { categoryId = c.id; open = false })
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { categoryId?.let { onConfirm(pattern, it) } }, enabled = categoryId != null) {
                Text(stringResource(R.string.common_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

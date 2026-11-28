package sk.payspy.ui.transactions

import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import java.time.format.DateTimeFormatter
import sk.payspy.R
import sk.payspy.domain.TxType
import sk.payspy.ui.components.Badge
import sk.payspy.ui.components.MonthSwitcher

private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("d. M. yyyy")

@Composable
fun TransactionListScreen(
    viewModel: TransactionListViewModel,
    onOpen: (Long) -> Unit,
    onAdd: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = onAdd) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.tx_add))
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            MonthSwitcher(state.month, viewModel::previousMonth, viewModel::nextMonth)
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterDropdown(
                    label = stringResource(R.string.tx_filter_category),
                    options = state.categories.map { it.id to it.name },
                    selected = state.categoryId, onSelect = viewModel::setCategory,
                )
                FilterDropdown(
                    label = stringResource(R.string.tx_filter_card),
                    options = state.cards.map { it.id to it.name },
                    selected = state.cardId, onSelect = viewModel::setCard,
                )
            }
            if (state.loaded && state.rows.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.tx_empty))
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(state.rows, key = { it.id }) { row ->
                        TxRow(row, onClick = { onOpen(row.id) })
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

/** Filter chip with a dropdown; "Všetky" clears the filter. */
@Composable
private fun FilterDropdown(label: String, options: List<Pair<Long, String>>, selected: Long?, onSelect: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val all = stringResource(R.string.common_all)
    Box {
        FilterChip(
            selected = selected != null, onClick = { open = true },
            label = { Text("$label: ${options.firstOrNull { it.first == selected }?.second ?: all}") },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(all) }, onClick = { open = false; onSelect(null) })
            options.forEach { (id, name) ->
                DropdownMenuItem(text = { Text(name) }, onClick = { open = false; onSelect(id) })
            }
        }
    }
}

@Composable
private fun TxRow(row: TxRowUi, onClick: () -> Unit) {
    val title = when (row.type) {
        TxType.TRANSFER -> stringResource(R.string.tx_transfer_title, row.cardName ?: "?", row.transferCardName ?: "?")
        TxType.ADJUSTMENT -> stringResource(R.string.tx_adjustment_title, row.cardName ?: "?")
        TxType.UNRECOGNIZED -> row.primary ?: stringResource(R.string.tx_unrecognized_title)
        else -> row.primary ?: ""
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(row.date.format(DATE_FORMAT), style = MaterialTheme.typography.labelSmall)
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (row.type == TxType.EXPENSE || row.type == TxType.INCOME) {
                Text(row.cardName ?: stringResource(R.string.tx_no_card), style = MaterialTheme.typography.bodySmall)
            }
            if (row.badges.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
                    row.badges.forEach { Badge(stringResource(it.label())) }
                }
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            row.amountText?.let { Text((if (row.approximate) "~" else "") + it, style = MaterialTheme.typography.titleSmall) }
            row.originalText?.let {
                val res = if (row.type == TxType.TRANSFER) R.string.tx_received_amount else R.string.tx_original_amount
                Text(stringResource(res, it), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun TxBadge.label(): Int = when (this) {
    TxBadge.UNRECOGNIZED -> R.string.badge_unrecognized
    TxBadge.NO_RATE -> R.string.badge_no_rate
    TxBadge.PICK_CARD -> R.string.badge_pick_card
    TxBadge.ADJUSTMENT -> R.string.badge_adjustment
}

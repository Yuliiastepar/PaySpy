package sk.payspy.ui.cards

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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import java.time.format.DateTimeFormatter
import sk.payspy.domain.MoneyFormatter
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import sk.payspy.R
import sk.payspy.ui.components.MoneyText

@Composable
fun CardsScreen(viewModel: CardsViewModel, onOpenCard: (Long) -> Unit, onAddCard: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    LaunchedEffect(state.message) {
        val text = when (val m = state.message) {
            null -> return@LaunchedEffect
            is CorrectionMessage.Saved -> context.getString(
                R.string.correction_saved, MoneyFormatter.format(m.adjustmentMinor, m.currency, signed = true),
            )
            CorrectionMessage.NoDifference -> context.getString(R.string.correction_no_difference)
            is CorrectionMessage.RatesPending ->
                context.getString(R.string.correction_rates_pending, m.rowsWithoutRate, m.provisionalRows)
        }
        viewModel.messageShown()
        snackbar.showSnackbar(text)
    }
    state.dialog?.let { CorrectionDialog(it, viewModel) }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            FloatingActionButton(onClick = onAddCard) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.cards_add))
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(stringResource(R.string.cards_free_money), style = MaterialTheme.typography.labelLarge)
                        MoneyText(
                            state.freeMoney.totalMinor, state.freeMoney.base,
                            approximate = state.freeMoney.approximate,
                        )
                    }
                }
            }
            if (state.loaded && state.cards.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.cards_empty))
                    }
                }
            }
            items(state.cards, key = { it.id }) { card ->
                Card(Modifier.fillMaxWidth().clickable { onOpenCard(card.id) }) {
                    Column(Modifier.padding(16.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(card.name, style = MaterialTheme.typography.titleMedium)
                            MoneyText(card.balanceMinor, card.currency, approximate = card.approximate)
                        }
                        if (card.bank.isNotBlank()) {
                            Text(card.bank, style = MaterialTheme.typography.bodySmall)
                        }
                        card.lastCorrectionDate?.let {
                            Text(
                                stringResource(R.string.cards_last_correction, it.format(DATE_FORMAT)),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        if (card.hasRowsWithoutRate) {
                            Text(
                                stringResource(R.string.cards_includes_no_rate),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { viewModel.openCorrection(card.id) }) {
                            Text(stringResource(R.string.cards_correct))
                        }
                    }
                }
            }
        }
    }
}

private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("d. M. yyyy")

/** Balance correction dialog (design 1.4, section 7). */
@Composable
private fun CorrectionDialog(d: CorrectionDialogUi, viewModel: CardsViewModel) {
    AlertDialog(
        onDismissRequest = viewModel::dismissCorrection,
        title = { Text(stringResource(R.string.correction_title) + ": " + d.cardName) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.correction_calculated) + ": " + d.calculatedText,
                )
                OutlinedTextField(
                    value = d.input, onValueChange = viewModel::setCorrectionInput, singleLine = true,
                    label = { Text(stringResource(R.string.correction_real_label)) },
                    isError = d.invalid,
                    supportingText = if (d.invalid) ({ Text(stringResource(R.string.correction_invalid)) }) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                )
                d.differenceMinor?.let {
                    Text(
                        stringResource(
                            R.string.correction_difference, MoneyFormatter.format(it, d.currency, signed = true),
                        ),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = viewModel::saveCorrection, enabled = d.canSave) {
                Text(stringResource(R.string.common_save))
            }
        },
        dismissButton = { TextButton(onClick = viewModel::dismissCorrection) { Text(stringResource(R.string.common_cancel)) } },
    )
}

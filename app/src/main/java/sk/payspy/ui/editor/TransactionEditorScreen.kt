package sk.payspy.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import sk.payspy.R
import sk.payspy.domain.Currency
import sk.payspy.domain.MoneyFormatter
import sk.payspy.domain.TxType

private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("d. M. yyyy")
private val DATE_TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("d. M. yyyy HH:mm")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionEditorScreen(viewModel: TransactionEditorViewModel, onClose: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(state.finished) { if (state.finished) onClose() }

    val title = when (state.mode) {
        EditorMode.NEW -> R.string.editor_title_new
        else -> R.string.editor_title_edit
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(title)) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                state.loading -> Text(stringResource(R.string.editor_loading), Modifier.padding(16.dp))
                state.notFound -> Text(stringResource(R.string.editor_not_found), Modifier.padding(16.dp))
                state.mode == EditorMode.ADJUSTMENT -> AdjustmentBody(state) { confirmDelete = true }
                else -> FormBody(state, viewModel) { confirmDelete = true }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.editor_delete_title)) },
            text = { Text(stringResource(R.string.editor_delete_text)) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; viewModel.delete() }) {
                    Text(stringResource(R.string.common_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.common_cancel)) }
            },
        )
    }
}

/** ADJUSTMENT rows open read-only with only Vymazať (section 7, D17). */
@Composable
private fun AdjustmentBody(state: EditorUiState, onDelete: () -> Unit) {
    val a = state.adjustment ?: return
    val whenText = Instant.ofEpochMilli(a.occurredAt).atZone(java.time.ZoneId.systemDefault()).format(DATE_TIME_FORMAT)
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.badge_adjustment), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.editor_card) + ": " + (a.cardName ?: "?"))
        Text(stringResource(R.string.editor_amount) + ": " + MoneyFormatter.format(a.amountMinor, a.currency, signed = true))
        Text(stringResource(R.string.editor_date) + ": " + whenText)
        OutlinedButton(onClick = onDelete) { Text(stringResource(R.string.common_delete)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FormBody(state: EditorUiState, vm: TransactionEditorViewModel, onDelete: () -> Unit) {
    val f = state.form
    var pickDate by remember { mutableStateOf(false) }
    val completing = state.mode == EditorMode.COMPLETE_UNRECOGNIZED
    val transfer = f.type == TxType.TRANSFER

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (completing) {
            OutlinedTextField(
                value = listOfNotNull(state.rawTitle, state.rawText).joinToString("\n"),
                onValueChange = {}, readOnly = true, modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.editor_raw_text)) },
            )
        }

        // Type (a transfer cannot complete an unrecognised row, 6.6)
        val types = if (completing) listOf(TxType.EXPENSE, TxType.INCOME)
        else listOf(TxType.EXPENSE, TxType.INCOME, TxType.TRANSFER)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            types.forEachIndexed { i, t ->
                SegmentedButton(
                    selected = f.type == t, onClick = { vm.setType(t) },
                    shape = SegmentedButtonDefaults.itemShape(i, types.size),
                ) {
                    Text(
                        stringResource(
                            when (t) {
                                TxType.EXPENSE -> R.string.editor_type_expense
                                TxType.INCOME -> R.string.editor_type_income
                                else -> R.string.editor_type_transfer
                            },
                        ),
                    )
                }
            }
        }

        OutlinedTextField(
            value = f.amountText, onValueChange = vm::setAmount, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.editor_amount)) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            isError = EditorError.AMOUNT_INVALID in state.errors,
            supportingText = errorText(state, EditorError.AMOUNT_INVALID, R.string.error_amount_invalid),
        )

        if (!transfer) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                Currency.entries.forEachIndexed { i, c ->
                    SegmentedButton(
                        selected = f.currency == c, onClick = { vm.setCurrency(c) },
                        shape = SegmentedButtonDefaults.itemShape(i, Currency.entries.size),
                    ) { Text(c.name) }
                }
            }
        } else {
            Text(stringResource(R.string.editor_currency) + ": " + f.currency.name)
        }

        OutlinedButton(onClick = { pickDate = true }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.editor_date) + ": " + f.date.format(DATE_FORMAT))
        }

        Dropdown(
            label = stringResource(if (transfer) R.string.editor_card_source else R.string.editor_card),
            options = state.cards.map { it.id to "${it.name} (${it.currency.name})" },
            selected = f.cardId, noneLabel = stringResource(R.string.editor_card_none), onSelect = vm::setCard,
            error = errorMessage(state, EditorError.CARD_REQUIRED, R.string.error_card_required),
        )

        if (transfer) {
            Dropdown(
                label = stringResource(R.string.editor_card_target),
                options = state.cards.filter { it.id != f.cardId }.map { it.id to "${it.name} (${it.currency.name})" },
                selected = f.transferCardId, noneLabel = stringResource(R.string.editor_card_none),
                onSelect = vm::setTransferCard,
                error = errorMessage(state, EditorError.TRANSFER_CARD_REQUIRED, R.string.error_transfer_card_required)
                    ?: errorMessage(state, EditorError.TRANSFER_SAME_CARD, R.string.error_transfer_same_card),
            )
            if (state.needsReceivedAmount) {
                OutlinedTextField(
                    value = f.transferAmountText, onValueChange = vm::setTransferAmount,
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.editor_received_amount) + " (" + state.targetCard!!.currency.name + ")") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = EditorError.TRANSFER_AMOUNT_INVALID in state.errors,
                    supportingText = errorText(state, EditorError.TRANSFER_AMOUNT_INVALID, R.string.error_transfer_amount_invalid),
                )
            }
        } else {
            Dropdown(
                label = stringResource(R.string.editor_category),
                options = state.categoriesForType.map { it.id to it.name },
                selected = f.categoryId,
                noneLabel = stringResource(if (f.type == TxType.EXPENSE) R.string.editor_category_auto else R.string.editor_card_none),
                onSelect = vm::setCategory,
            )
            OutlinedTextField(
                value = f.merchant, onValueChange = vm::setMerchant, modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.editor_merchant)) }, singleLine = true,
            )
        }
        OutlinedTextField(
            value = f.note, onValueChange = vm::setNote, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.editor_note)) },
        )

        if (state.showRate && !transfer) {
            val rate = state.rate
            Text(
                if (rate == null) stringResource(R.string.editor_rate_none)
                else stringResource(
                    if (rate.provisional) R.string.editor_rate_provisional else R.string.editor_rate,
                    MoneyFormatter.formatRate(rate.rateX10000), rate.rateDate?.format(DATE_FORMAT) ?: "?",
                ),
                style = MaterialTheme.typography.bodySmall,
            )
        }

        (state.generalError ?: errorMessage(state, EditorError.SAVE_FAILED, R.string.error_save_failed))
            ?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = vm::save, enabled = !state.saving) { Text(stringResource(R.string.common_save)) }
            if (state.mode != EditorMode.NEW) {
                OutlinedButton(onClick = onDelete) { Text(stringResource(R.string.common_delete)) }
            }
        }
    }

    if (pickDate) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = f.date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let {
                        vm.setDate(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate())
                    }
                    pickDate = false
                }) { Text(stringResource(R.string.common_ok)) }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text(stringResource(R.string.common_cancel)) } },
        ) { DatePicker(state = pickerState) }
    }
}

@Composable
private fun errorMessage(state: EditorUiState, e: EditorError, res: Int): String? =
    if (e in state.errors) stringResource(res) else null

@Composable
private fun errorText(state: EditorUiState, e: EditorError, res: Int): (@Composable () -> Unit)? =
    if (e in state.errors) ({ Text(stringResource(res)) }) else null

/** Button-and-menu dropdown; the first entry clears the selection. */
@Composable
private fun Dropdown(
    label: String, options: List<Pair<Long, String>>, selected: Long?, noneLabel: String,
    onSelect: (Long?) -> Unit, error: String? = null,
) {
    var open by remember { mutableStateOf(false) }
    Column {
        Box {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
                Text("$label: ${options.firstOrNull { it.first == selected }?.second ?: noneLabel}")
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                DropdownMenuItem(text = { Text(noneLabel) }, onClick = { open = false; onSelect(null) })
                options.forEach { (id, name) ->
                    DropdownMenuItem(text = { Text(name) }, onClick = { open = false; onSelect(id) })
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}

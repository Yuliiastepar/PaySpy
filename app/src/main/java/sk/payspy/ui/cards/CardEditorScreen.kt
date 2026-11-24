package sk.payspy.ui.cards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import sk.payspy.R
import sk.payspy.domain.Currency

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CardEditorScreen(viewModel: CardEditorViewModel, onClose: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.finished) { if (state.finished) onClose() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(if (state.editing) R.string.card_editor_title_edit else R.string.card_editor_title_new))
                },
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
                state.notFound -> Text(stringResource(R.string.card_not_found), Modifier.padding(16.dp))
                else -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = state.name, onValueChange = viewModel::setName, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.card_name)) },
                        isError = CardEditorError.NAME_REQUIRED in state.errors,
                        supportingText = {
                            if (CardEditorError.NAME_REQUIRED in state.errors) Text(stringResource(R.string.error_card_name_required))
                        },
                    )
                    OutlinedTextField(
                        value = state.bank, onValueChange = viewModel::setBank, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.card_bank)) },
                    )
                    // The currency cannot change after creation (4.2).
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        Currency.entries.forEachIndexed { i, c ->
                            SegmentedButton(
                                selected = state.currency == c, onClick = { viewModel.setCurrency(c) },
                                enabled = !state.editing || state.currency == c,
                                shape = SegmentedButtonDefaults.itemShape(i, Currency.entries.size),
                            ) { Text(c.name) }
                        }
                    }
                    OutlinedTextField(
                        value = state.initialBalanceText, onValueChange = viewModel::setInitialBalance, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.card_initial_balance)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        isError = CardEditorError.BALANCE_INVALID in state.errors,
                        supportingText = {
                            if (CardEditorError.BALANCE_INVALID in state.errors) Text(stringResource(R.string.error_amount_invalid))
                        },
                    )
                    if (CardEditorError.SAVE_FAILED in state.errors) {
                        Text(stringResource(R.string.error_save_failed))
                    }
                    Button(onClick = viewModel::save, enabled = !state.saving, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.common_save))
                    }
                }
            }
        }
    }
}

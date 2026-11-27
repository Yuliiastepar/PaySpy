package sk.payspy.ui.settings

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.format.DateTimeFormatter
import sk.payspy.R
import sk.payspy.domain.Currency

private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("d. M. yyyy")

@Composable
fun SettingsScreen(viewModel: SettingsViewModel, onOpenCategories: () -> Unit, onOpenRules: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var accessGranted by remember { mutableStateOf(SystemStatus.notificationAccessGranted(ctx)) }
    var batteryOk by remember { mutableStateOf(SystemStatus.ignoringBatteryOptimizations(ctx)) }
    // The user returns from the system settings: re-check (5.5).
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        accessGranted = SystemStatus.notificationAccessGranted(ctx)
        batteryOk = SystemStatus.ignoringBatteryOptimizations(ctx)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Section(stringResource(R.string.settings_access_title)) {
            Text(
                stringResource(if (accessGranted) R.string.settings_access_on else R.string.settings_access_off),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(stringResource(R.string.settings_access_guide), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.settings_access_restricted), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { ctx.open(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) }) {
                Text(stringResource(R.string.settings_open_settings))
            }
        }
        Section(stringResource(R.string.settings_battery_title)) {
            Text(
                stringResource(if (batteryOk) R.string.settings_battery_on else R.string.settings_battery_off),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(stringResource(R.string.settings_battery_hint), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { ctx.open(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) }) {
                Text(stringResource(R.string.settings_open_settings))
            }
        }
        Section(stringResource(R.string.settings_base_title)) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                Currency.entries.forEachIndexed { i, c ->
                    SegmentedButton(
                        selected = state.base == c, onClick = { viewModel.setBase(c) },
                        shape = SegmentedButtonDefaults.itemShape(i, Currency.entries.size),
                    ) { Text(c.name) }
                }
            }
        }
        Section(stringResource(R.string.settings_rates_title)) {
            Text(
                state.latestRateDate?.let { stringResource(R.string.settings_rates_latest, it.format(DATE_FORMAT)) }
                    ?: stringResource(R.string.settings_rates_none),
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = viewModel::downloadRates, enabled = state.download != RateDownload.RUNNING) {
                Text(stringResource(R.string.settings_rates_download))
            }
            when (state.download) {
                RateDownload.WAITING -> Text(stringResource(R.string.settings_rates_waiting))
                RateDownload.RUNNING -> Text(stringResource(R.string.settings_rates_running))
                RateDownload.RETRYING -> Text(stringResource(R.string.settings_rates_retrying), color = MaterialTheme.colorScheme.error)
                RateDownload.DONE -> Text(stringResource(R.string.settings_rates_done))
                RateDownload.FAILED -> Text(stringResource(R.string.settings_rates_failed), color = MaterialTheme.colorScheme.error)
                RateDownload.IDLE -> Unit
            }
        }
        HorizontalDivider()
        OutlinedButton(onClick = onOpenCategories, Modifier.fillMaxWidth()) { Text(stringResource(R.string.settings_categories)) }
        OutlinedButton(onClick = onOpenRules, Modifier.fillMaxWidth()) { Text(stringResource(R.string.settings_rules)) }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

private fun Context.open(action: String) {
    try {
        startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        // No activity handles it on this device: nothing to do, the status text stays.
    }
}

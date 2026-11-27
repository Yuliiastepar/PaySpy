package sk.payspy.ui.report

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.YearMonth
import sk.payspy.R
import sk.payspy.domain.BalanceSign
import sk.payspy.domain.MoneyFormatter
import sk.payspy.domain.MonthReport
import sk.payspy.ui.components.MonthSwitcher
import sk.payspy.ui.components.MoneyText
import sk.payspy.ui.components.PieChart
import sk.payspy.ui.components.pieColor

val BalanceGreen = Color(0xFF2E7D32)
val BalanceRed = Color(0xFFC62828)

@Composable
fun ReportScreen(viewModel: ReportViewModel, onOpenCategory: (YearMonth, Long) -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val report = state.report
    LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { MonthSwitcher(state.month, viewModel::previousMonth, viewModel::nextMonth) }
        if (report == null) return@LazyColumn
        val base = report.base
        item {
            KpiRow(stringResource(R.string.report_income)) {
                MoneyText(report.incomeMinor, base, approximate = report.approximate)
            }
            KpiRow(stringResource(R.string.report_expenses)) {
                MoneyText(report.expenseMinor, base, approximate = report.approximate)
            }
            val color = when (report.sign) {
                BalanceSign.POSITIVE -> BalanceGreen
                BalanceSign.NEGATIVE -> BalanceRed
                BalanceSign.ZERO -> MaterialTheme.colorScheme.onSurface
            }
            KpiRow(stringResource(R.string.report_balance)) {
                MoneyText(report.balanceMinor, base, approximate = report.approximate, signed = true, color = color)
            }
            KpiRow(stringResource(R.string.report_avg_daily)) { Text(avgDailyLabel(report)) }
            val largest = report.largest
            Text(
                if (largest == null) stringResource(R.string.report_largest_none)
                else stringResource(R.string.report_largest, largest.name, largest.percent),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (report.excludedWithoutRate > 0) {
                Text(
                    pluralStringResource(
                        R.plurals.report_excluded_no_rate, report.excludedWithoutRate, report.excludedWithoutRate,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                PieChart(
                    report.slices.map { it.amountMinor },
                    onSliceClick = { i -> onOpenCategory(report.month, report.slices[i].categoryId) },
                )
            }
        }
        itemsIndexed(report.slices, key = { _, s -> s.categoryId }) { i, slice ->
            Column {
                Row(
                    Modifier.fillMaxWidth().clickable { onOpenCategory(report.month, slice.categoryId) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(pieColor(i)))
                    Text(slice.name, Modifier.weight(1f))
                    Text(MoneyFormatter.format(slice.amountMinor, base).let { if (report.approximate) "~$it" else it })
                    Text("${slice.percent} %", style = MaterialTheme.typography.bodySmall)
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun KpiRow(label: String, value: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        value()
    }
}

/** The daily average is derived from expenses, so it carries "~" whenever the report is approximate (6.8, D15). */
internal fun avgDailyLabel(report: MonthReport): String =
    (if (report.approximate) "~" else "") + MoneyFormatter.format(report.avgDailyExpenseMinor, report.base)

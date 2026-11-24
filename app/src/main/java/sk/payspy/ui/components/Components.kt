package sk.payspy.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.YearMonth
import sk.payspy.R
import sk.payspy.domain.Currency
import sk.payspy.domain.MoneyFormatter

/** "‹ september 2026 ›" with Slovak nominative month names from strings. */
@Composable
fun MonthSwitcher(month: YearMonth, onPrevious: () -> Unit, onNext: () -> Unit, modifier: Modifier = Modifier) {
    val names = stringArrayResource(R.array.months_nominative)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        IconButton(onClick = onPrevious) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.month_previous))
        }
        Text(
            "${names[month.monthValue - 1]} ${month.year}",
            style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center,
        )
        IconButton(onClick = onNext) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.month_next))
        }
    }
}

/** Small chip such as "Nerozpoznané". */
@Composable
fun Badge(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.secondaryContainer) {
    Surface(modifier, color = color, shape = RoundedCornerShape(8.dp)) {
        Text(
            text, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(PaddingValues(horizontal = 6.dp, vertical = 2.dp)),
        )
    }
}

/** Money text; [approximate] prefixes "~" (D15). */
@Composable
fun MoneyText(
    minor: Long, currency: Currency, modifier: Modifier = Modifier, approximate: Boolean = false, signed: Boolean = false,
    color: Color = Color.Unspecified,
) {
    Text((if (approximate) "~" else "") + MoneyFormatter.format(minor, currency, signed), modifier, color = color)
}

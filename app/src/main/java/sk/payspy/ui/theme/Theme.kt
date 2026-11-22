package sk.payspy.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val PaySpyColors = lightColorScheme(
    primary = Color(0xFF1B6B52),
)

@Composable
fun PaySpyTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = PaySpyColors, content = content)
}

package sk.payspy.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/** Fixed palette of 8 colours that repeats (section 7). */
val PieColors = listOf(
    Color(0xFF1B6B52), Color(0xFFE08A00), Color(0xFF3F6FD1), Color(0xFFB3412F),
    Color(0xFF7B4FA3), Color(0xFF00899B), Color(0xFF8C8C1A), Color(0xFFC2185B),
)

fun pieColor(index: Int): Color = PieColors[index % PieColors.size]

/**
 * Index of the slice under a tap at ([dx], [dy]) from the centre, or null when the tap is outside the
 * circle of [radius] or there is nothing to hit. Angles run clockwise from 12 o'clock, as drawn.
 */
fun pieSliceAt(dx: Float, dy: Float, radius: Float, amounts: List<Long>): Int? {
    if (dx * dx + dy * dy > radius * radius) return null
    val total = amounts.filter { it > 0 }.sum()
    if (total <= 0) return null
    var angle = Math.toDegrees(Math.atan2(dx.toDouble(), -dy.toDouble())).toFloat()
    if (angle < 0) angle += 360f
    var acc = 0f
    amounts.forEachIndexed { i, amount ->
        if (amount > 0) {
            acc += 360f * amount.toFloat() / total.toFloat()
            if (angle < acc) return i
        }
    }
    return amounts.indexOfLast { it > 0 }
}

/** Pie of [amounts] (only positive values count); an outlined circle in `outlineVariant` when there is nothing to draw. */
@Composable
fun PieChart(amounts: List<Long>, modifier: Modifier = Modifier, onSliceClick: ((Int) -> Unit)? = null) {
    val empty = MaterialTheme.colorScheme.outlineVariant
    val total = amounts.filter { it > 0 }.sum()
    Canvas(
        modifier.size(160.dp).pointerInput(amounts, onSliceClick) {
            if (onSliceClick == null || total <= 0) return@pointerInput
            detectTapGestures { tap ->
                val radius = minOf(size.width, size.height) / 2f
                pieSliceAt(tap.x - size.width / 2f, tap.y - size.height / 2f, radius, amounts)?.let(onSliceClick)
            }
        },
    ) {
        if (total <= 0) {
            drawCircle(empty, style = Stroke(width = 12.dp.toPx()), radius = size.minDimension / 2 - 6.dp.toPx())
        } else {
            var start = -90f
            amounts.forEachIndexed { i, amount ->
                if (amount > 0) {
                    val sweep = 360f * amount.toFloat() / total.toFloat()
                    drawArc(
                        pieColor(i), start, sweep, useCenter = true,
                        topLeft = Offset.Zero, size = Size(size.width, size.height),
                    )
                    start += sweep
                }
            }
        }
    }
}

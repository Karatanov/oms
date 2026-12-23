package oms.charts

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp

@Composable
internal fun Modifier.chartVerticalScroll(scroll: ScrollState): Modifier {
    return chartScrollIndicator(scroll, horizontal = false).verticalScroll(scroll)
}

@Composable
internal fun Modifier.chartHorizontalScroll(scroll: ScrollState): Modifier =
    chartScrollIndicator(scroll, horizontal = true).horizontalScroll(scroll)

@Composable
private fun Modifier.chartScrollIndicator(scroll: ScrollState, horizontal: Boolean): Modifier {
    val color = MaterialTheme.colorScheme.primary
    val scrollable = scroll.maxValue in 1 until Int.MAX_VALUE
    return drawWithContent {
        drawContent()
        val range = scroll.maxValue
        val length = if (horizontal) size.width else size.height
        if (range in 1 until Int.MAX_VALUE && length > 0f) {
            val thickness = 3.dp.toPx()
            val thumb = (length * length / (length + range))
                .coerceIn(minOf(20.dp.toPx(), length), length)
            val position = (length - thumb) * (scroll.value.toFloat() / range)
            fun segment(start: Float, extent: Float, alpha: Float) {
                val origin = if (horizontal) Offset(start, size.height - thickness)
                    else Offset(size.width - thickness, start)
                val bounds = if (horizontal) Size(extent, thickness) else Size(thickness, extent)
                drawRect(color.copy(alpha = alpha), origin, bounds)
            }
            segment(0f, length, 0.1f)
            segment(position, thumb, 0.6f)
        }
    }.padding(
        end = if (scrollable && !horizontal) 8.dp else 0.dp,
        bottom = if (scrollable && horizontal) 5.dp else 0.dp
    )
}

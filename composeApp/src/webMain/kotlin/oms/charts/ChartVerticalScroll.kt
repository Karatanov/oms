package oms.charts

import androidx.compose.foundation.ScrollState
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
    val indicatorColor = MaterialTheme.colorScheme.primary
    val scrollable = scroll.maxValue in 1 until Int.MAX_VALUE
    return this
        .drawWithContent {
            drawContent()
            val range = scroll.maxValue
            if (range in 1 until Int.MAX_VALUE && size.height > 0f) {
                val thickness = 3.dp.toPx()
                val x = size.width - thickness
                val thumb = (size.height * size.height / (size.height + range))
                    .coerceIn(minOf(20.dp.toPx(), size.height), size.height)
                val y = (size.height - thumb) * (scroll.value.toFloat() / range)
                drawRect(indicatorColor.copy(alpha = 0.1f), Offset(x, 0f), Size(thickness, size.height))
                drawRect(indicatorColor.copy(alpha = 0.6f), Offset(x, y), Size(thickness, thumb))
            }
        }
        .padding(end = if (scrollable) 8.dp else 0.dp)
        .verticalScroll(scroll)
}

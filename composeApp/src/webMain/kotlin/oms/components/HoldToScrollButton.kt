package oms.components

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** A normal step on click and continuous smooth scrolling while held. */
@Composable
fun HoldToScrollButton(
    tooltip: String,
    icon: ImageVector,
    scrollState: ScrollableState,
    direction: Int,
    modifier: Modifier = Modifier,
    clickDistance: Float = 420f,
    continuousPixelsPerFrame: Float = 16f,
    enabled: Boolean = true
) {
    val scope = rememberCoroutineScope()
    var suppressClick by remember { mutableStateOf(false) }
    val sign = if (direction < 0) -1f else 1f

    OmsTooltipBox(tooltip = { Text(tooltip) }) {
        FilledIconButton(
            modifier = if (enabled) modifier.buttonHandCursor().pointerInput(scrollState, sign) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    suppressClick = false
                    val continuousJob = scope.launch {
                        delay(viewConfiguration.longPressTimeoutMillis)
                        suppressClick = true
                        // Preserve the original speed per 16 ms, independent of display refresh rate.
                        var previous = withFrameNanos { it }
                        var elapsedMs = 0f
                        while (isActive) {
                            val now = withFrameNanos { it }
                            // Avoid jumping across columns when a background tab resumes.
                            val deltaMs = ((now - previous) / 1_000_000f).coerceIn(0f, 50f)
                            previous = now
                            elapsedMs += deltaMs
                            val speed = .35f + .65f * (elapsedMs / 350f).coerceAtMost(1f)
                            scrollState.scrollBy(sign * continuousPixelsPerFrame * speed * deltaMs / 16f)
                        }
                    }
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        // Reaching an edge disables the control and cancels its
                        // pointer handler. Always stop the separately launched job.
                        continuousJob.cancel()
                        if (suppressClick) {
                            scope.launch { delay(120); suppressClick = false }
                        }
                    }
                }
            } else modifier,
            onClick = {
                if (suppressClick) {
                    suppressClick = false
                } else {
                    scope.launch { scrollState.animateScrollBy(sign * clickDistance) }
                }
            },
            enabled = enabled
        ) {
            Icon(icon, tooltip)
        }
    }
}

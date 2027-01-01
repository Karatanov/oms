package oms.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.dp

private data class ActiveTableNavigator(val id: Any, val scroll: ScrollState, val stepDistance: Float, val mobile: Boolean)

internal class TableScrollOverlayState {
    private var active by mutableStateOf<ActiveTableNavigator?>(null)
    var hidden by mutableStateOf(false)

    fun show(id: Any, scroll: ScrollState, stepDistance: Float, mobile: Boolean) {
        active = ActiveTableNavigator(id, scroll, stepDistance, mobile)
    }

    fun dismiss(id: Any) {
        if (active?.id === id) active = null
    }

    @Composable
    fun BoxScope.Content() {
        if (hidden) return
        val navigator = active ?: return
        // An overlay can briefly outlive a table while layout is settling.
        // Never render inert controls during that transition or on a viewport
        // wide enough to fit every column.
        if (navigator.scroll.maxValue <= 0) return
        Surface(
            modifier = Modifier.align(Alignment.BottomCenter)
                .width(if (navigator.mobile) 176.dp else 208.dp)
                .padding(top = 8.dp)
                .zIndex(100f)
                .shadow(6.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
            shape = MaterialTheme.shapes.medium
        ) {
            TableScrollControls(
                navigator.scroll,
                stepDistance = navigator.stepDistance,
                mobile = navigator.mobile,
                desktopNavigator = !navigator.mobile
            )
        }
    }
}

internal val LocalTableScrollOverlay = staticCompositionLocalOf<TableScrollOverlayState> {
    error("TableScrollOverlayHost is required")
}

/** Places the current table's horizontal navigator above page scroll clipping. */
@Composable
fun TableScrollOverlayHost(content: @Composable () -> Unit) {
    val state = androidx.compose.runtime.remember { TableScrollOverlayState() }
    CompositionLocalProvider(LocalTableScrollOverlay provides state) {
        Box(Modifier.fillMaxSize()) {
            content()
            with(state) { Content() }
        }
    }
}

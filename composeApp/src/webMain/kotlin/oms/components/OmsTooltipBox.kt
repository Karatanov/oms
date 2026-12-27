package oms.components

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.*
import oms.localization.LocalizationManager
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.js.JsName

@JsName("setOmsTooltipBounds")
private external fun setOmsTooltipBounds(x: Float, y: Float, width: Float, height: Float)

private data class TooltipEntry(
    val id: Any,
    val bounds: Rect,
    val content: @Composable () -> Unit,
    val dismissAutomatic: (() -> Unit)? = null,
    val onDismiss: (() -> Unit)? = null
)
private class TooltipOverlayState {
    var entry by mutableStateOf<TooltipEntry?>(null)
    fun dismiss(id: Any) { if (entry?.id === id) entry = null }
}
private val LocalTooltipOverlay = staticCompositionLocalOf<TooltipOverlayState> { error("TooltipOverlayHost is required") }

/** Render tooltips in the same canvas hierarchy; native Wasm Popup positioning can crash navigation. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
fun TooltipOverlayHost(content: @Composable () -> Unit) {
    val state = remember { TooltipOverlayState() }
    val densityScale = LocalDensity.current.density
    var tooltipBounds by remember(state.entry?.id) { mutableStateOf<Rect?>(null) }
    DisposableEffect(tooltipBounds, densityScale) {
        tooltipBounds?.let { bounds ->
            setOmsTooltipBounds(bounds.left / densityScale, bounds.top / densityScale,
                bounds.width / densityScale, bounds.height / densityScale)
        }
        onDispose { setOmsTooltipBounds(0f, 0f, 0f, 0f) }
    }
    CompositionLocalProvider(LocalTooltipOverlay provides state) {
        var hostOrigin by remember { mutableStateOf(Offset.Zero) }
        BoxWithConstraints(
            Modifier.fillMaxSize()
                .onGloballyPositioned { if (it.isAttached) hostOrigin = it.positionInRoot() }
                .onPointerEvent(PointerEventType.Press, pass = PointerEventPass.Initial) { event ->
                    val entry = state.entry ?: return@onPointerEvent
                    val press = event.changes.firstOrNull { it.pressed && !it.previousPressed }
                        ?: return@onPointerEvent
                    val point = hostOrigin + press.position
                    if (entry.dismissAutomatic != null) {
                        entry.dismissAutomatic.invoke()
                        return@onPointerEvent
                    }
                    // Leave the original control's toggle and the underlying tap intact.
                    if (!entry.bounds.contains(point) && tooltipBounds?.contains(point) != true) {
                        entry.onDismiss?.invoke()
                    }
                }
                .onPointerEvent(PointerEventType.Scroll, pass = PointerEventPass.Initial) {
                    state.entry?.dismissAutomatic?.invoke()
                }
        ) {
            content()
            state.entry?.let { tooltip ->
                val indicator = MaterialTheme.colorScheme.inverseOnSurface
                val textScroll = key(tooltip.id) { rememberScrollState() }
                val density = LocalDensity.current
                val pinned = tooltip.onDismiss != null
                val widthLimit = if (pinned) 400.dp else 300.dp
                val width = widthLimit.coerceAtMost((maxWidth - 16.dp).coerceAtLeast(1.dp))
                val bottom = with(density) { tooltip.bounds.bottom.toDp() }
                val top = with(density) { tooltip.bounds.top.toDp() }
                // A generic tooltip fits in 164dp, but the project-status
                // explanation deliberately lists every supported state. Give
                // long content the larger side of the viewport and make its
                // body scrollable instead of clipping it at the card edge.
                val maxTooltipHeight = minOf(300.dp, (maxHeight - 16.dp).coerceAtLeast(1.dp))
                val gap = 6.dp
                val belowSpace = (maxHeight - bottom - gap - 8.dp).coerceAtLeast(1.dp)
                val aboveSpace = (top - gap - 8.dp).coerceAtLeast(1.dp)
                val below = belowSpace >= aboveSpace ||
                    belowSpace >= (if (pinned) maxTooltipHeight else 172.dp)
                // In a short viewport let a pinned explanation overlap its anchor
                // rather than clipping the close button and the first lines of text.
                val sideSpace = if (below) belowSpace else aboveSpace
                val availableHeight = sideSpace.coerceAtLeast(if (pinned) 96.dp else 1.dp)
                    .coerceAtMost(maxTooltipHeight)
                var measuredSize by remember(tooltip.id) { mutableStateOf<androidx.compose.ui.unit.IntSize?>(null) }
                val placedWidth = with(density) { measuredSize?.width?.toDp() ?: width }.coerceAtMost(width)
                val placedHeight = with(density) { measuredSize?.height?.toDp() ?: availableHeight }.coerceAtMost(availableHeight)
                val center = with(density) { tooltip.bounds.center.x.toDp() }
                val x = (center - placedWidth / 2f)
                    .coerceIn(8.dp, (maxWidth - placedWidth - 8.dp).coerceAtLeast(8.dp))
                val y = (if (below) bottom + gap else top - placedHeight - gap)
                    .coerceIn(8.dp, (maxHeight - placedHeight - 8.dp).coerceAtLeast(8.dp))
                Surface(
                    Modifier.offset(x, y).widthIn(max = width).heightIn(max = availableHeight)
                        .onGloballyPositioned { if (it.isAttached) tooltipBounds = it.boundsInRoot() }
                        .onSizeChanged { measuredSize = it }
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && event.key == Key.Escape && tooltip.onDismiss != null) {
                                tooltip.onDismiss.invoke()
                                true
                            } else false
                        },
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    shadowElevation = 4.dp
                ) {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.Top) {
                        Box(
                            Modifier.weight(1f, fill = false)
                                .drawWithContent {
                                    drawContent()
                                    val range = textScroll.maxValue
                                    val inset = 6.dp.toPx()
                                    val track = size.height - inset * 2
                                    if (range <= 0 || track <= 0f) return@drawWithContent
                                    val x = size.width - 4.dp.toPx()
                                    val thumb = (track * size.height / (size.height + range))
                                        .coerceIn(minOf(16.dp.toPx(), track), track)
                                    val y = inset + (track - thumb) * (textScroll.value.toFloat() / range)
                                    val stroke = 3.dp.toPx()
                                    drawLine(indicator.copy(alpha = .16f), Offset(x, inset),
                                        Offset(x, inset + track), stroke, StrokeCap.Round)
                                    drawLine(indicator.copy(alpha = .8f), Offset(x, y),
                                        Offset(x, y + thumb), stroke, StrokeCap.Round)
                                }
                                .padding(start = 10.dp, end = if (tooltip.onDismiss == null) 10.dp else 8.dp)
                                .verticalScroll(textScroll)
                                .padding(vertical = 8.dp)
                        ) {
                            ProvideTextStyle(MaterialTheme.typography.bodySmall) { tooltip.content() }
                        }
                        tooltip.onDismiss?.let { dismiss ->
                            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                                WorkspaceIconButton(
                                    onClick = dismiss,
                                    modifier = Modifier.size(40.dp).chartControlFocus()
                                ) {
                                    Icon(Icons.Default.Close, LocalizationManager.t("close"), Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun OmsTooltipBox(
    modifier: Modifier = Modifier,
    tooltip: @Composable () -> Unit,
    openOnPress: Boolean = false,
    forceOpen: Boolean = false,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val host = LocalTooltipOverlay.current
    val id = remember { Any() }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    var hovered by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var pinned by remember { mutableStateOf(false) }
    val currentTooltip by rememberUpdatedState(tooltip)
    fun dismiss() {
        pinned = false
        hovered = false
        focused = false
        host.dismiss(id)
    }
    LaunchedEffect(enabled, hovered, focused, pinned, forceOpen, bounds) {
        host.dismiss(id)
        if (!enabled || bounds.width <= 0f || bounds.height <= 0f) {
            dismiss()
            return@LaunchedEffect
        }
        if (hovered || focused || pinned || forceOpen) {
            if (!pinned && !forceOpen) delay(450)
            host.entry?.takeIf { it.id !== id }?.onDismiss?.invoke()
            host.entry = TooltipEntry(
                id = id,
                bounds = bounds,
                content = { currentTooltip() },
                dismissAutomatic = if (!pinned && !forceOpen) { { dismiss() } } else null,
                onDismiss = if (pinned) { { dismiss() } } else null
            )
        }
    }
    DisposableEffect(id) { onDispose { host.dismiss(id) } }
    Box(modifier
        .onKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown || !enabled) false
            else when {
                event.key == Key.Escape && (pinned || host.entry?.id === id) -> {
                    dismiss()
                    true
                }
                openOnPress && (event.key == Key.Enter || event.key == Key.Spacebar) -> {
                    if (pinned) dismiss() else pinned = true
                    true
                }
                else -> false
            }
        }
        .then(if (openOnPress && enabled) Modifier.semantics {
            role = Role.Button
            onClick(label = LocalizationManager.t("show_full_text")) {
                if (pinned) dismiss() else pinned = true
                true
            }
        } else Modifier)
        .onGloballyPositioned { if (it.isAttached) bounds = it.boundsInRoot() }
        .onPointerEvent(PointerEventType.Enter) { hovered = true }
        .onPointerEvent(PointerEventType.Exit) { hovered = false }
        .then(if (openOnPress && enabled) {
            Modifier.pointerInput(id) {
                detectTapGestures(onTap = {
                    if (pinned) dismiss() else pinned = true
                })
            }
        } else Modifier.onPointerEvent(PointerEventType.Press) {
            hovered = false
            host.dismiss(id)
        })
        .onFocusChanged { focused = it.hasFocus }
        .focusable(enabled = openOnPress && enabled)
    ) { content() }
}

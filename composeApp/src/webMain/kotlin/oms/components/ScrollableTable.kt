package oms.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.material.icons.filled.FirstPage
import androidx.compose.material.icons.filled.LastPage
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import oms.localization.LocalizationManager
import kotlinx.browser.window

/** One viewport with a sticky header and a permanently visible horizontal scrollbar. */
@Composable
fun ScrollableTable(
    modifier: Modifier = Modifier,
    showScrollControls: Boolean = true,
    pageScrollState: ScrollState? = null,
    pinnedStartWidth: Dp? = null,
    pinnedStartHeader: (@Composable () -> Unit)? = null,
    pinnedStartContent: (@Composable () -> Unit)? = null,
    header: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val scroll = rememberScrollState()
    val navigatorOverlay = LocalTableScrollOverlay.current
    val navigatorId = remember { Any() }
    var tableTopInRoot by remember { mutableStateOf(0f) }
    var tableTopInPage by remember { mutableStateOf<Float?>(null) }
    var tableHeight by remember { mutableStateOf(0) }
    var headerHeight by remember { mutableStateOf(0) }
    // Browser/Wasm scrolling is applied as a layer transform, so layout
    // coordinates alone can remain stale while the page moves.  Keep the
    // table's stable page position and derive its live position from the
    // actual ScrollState instead.
    val liveTableTop = pageScrollState?.let { scrollState ->
        (tableTopInPage ?: tableTopInRoot + scrollState.value) - scrollState.value
    } ?: tableTopInRoot
    val contentTop = with(androidx.compose.ui.platform.LocalDensity.current) {
        if (oms.layout.LocalMobileLayout.current) 56.dp.toPx() else 0f
    }
    val stickyOffset = (contentTop - liveTableTop)
        .coerceAtLeast(0f)
        .coerceAtMost((tableHeight - headerHeight).coerceAtLeast(0).toFloat())
    val surface = MaterialTheme.colorScheme.surface

    val interactive = oms.navigation.LocalRouteInteractive.current
    // The navigator is a fixed bottom overlay.  It should belong to the
    // currently visible table only—not to a chart above it—and only when the
    // horizontal viewport has an actual overflow range.
    val tableVisibleInViewport = tableHeight > 0 &&
        liveTableTop < window.innerHeight.toFloat() &&
        liveTableTop + tableHeight > contentTop
    val navigatorVisible = showScrollControls && interactive && scroll.maxValue > 0 && tableVisibleInViewport
    val mobile = oms.layout.LocalMobileLayout.current
    // Keep a wide table's intrinsic width inside its own viewport. Without
    // this clip, Compose/Wasm can propagate the child width to the page and
    // create a horizontal scrollbar above the table and its charts.
    val edgeColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .12f)
    val clear = edgeColor.copy(alpha = 0f)
    BoxWithConstraints(modifier.fillMaxWidth().clipToBounds()) {
        // Keep room for data alongside the frozen identifier.
        val canPinStart = pinnedStartWidth != null && maxWidth - pinnedStartWidth >= 240.dp &&
            pinnedStartHeader != null && pinnedStartContent != null
        val inset = if (canPinStart) pinnedStartWidth ?: 0.dp else 0.dp
        // Keep some data visible across steps, including the first step that pins the identifier.
        val navigationStep = with(androidx.compose.ui.platform.LocalDensity.current) {
            ((maxWidth - inset).toPx() * .8f).coerceIn(1f, 720f)
        }
        DisposableEffect(navigatorId, navigatorVisible, navigationStep, mobile) {
            if (navigatorVisible) navigatorOverlay.show(navigatorId, scroll, navigationStep, mobile)
            else navigatorOverlay.dismiss(navigatorId)
            onDispose { navigatorOverlay.dismiss(navigatorId) }
        }
        Column(
            Modifier.fillMaxWidth()
                .onGloballyPositioned { coordinates ->
                    // The unclipped origin retains negative Y coordinates
                    // when the table scrolls above the viewport. Recalculate
                    // after layout changes, including collapsing charts.
                    val top = coordinates.positionInRoot().y
                    tableTopInRoot = top
                    tableTopInPage = top + (pageScrollState?.value ?: 0)
                    tableHeight = coordinates.size.height
                }
        ) {
            // The header itself must live outside the clipped horizontal-scroll
            // content.  Translating a child of horizontalScroll works on JVM,
            // but Web/Wasm clips it as soon as the page moves.  Keeping this
            // outer layer separate makes it a real sticky header on the page.
            Box(
                Modifier
                    .fillMaxWidth()
                    .zIndex(2f)
                    .graphicsLayer { translationY = stickyOffset }
                    .clipToBounds()
                    .background(surface)
                    .then(if (stickyOffset > 0f) Modifier.shadow(3.dp) else Modifier)
                    .onGloballyPositioned { headerHeight = it.size.height }
            ) {
                // Use the very same scroll state as the body. A translated
                // layer works for narrow headers, but Web Compose can clip its
                // far-right cells (notably Procurement columns after the ID).
                // A true horizontal viewport keeps every header cell aligned
                // with, and reachable alongside, its data column.
                // Header is rendered from the body state but is not an
                // additional gesture target; this avoids competing scroll
                // ranges on wide Web/Wasm tables.
                Column(Modifier.horizontalScroll(scroll, enabled = false), content = header)
            }
            Column(Modifier.fillMaxWidth().horizontalScroll(scroll), content = content)
        }
        // Compose/Wasm cannot make a child of a horizontalScroll viewport
        // position: sticky.  Render a narrow duplicate leading strip only
        // once the user starts moving horizontally; it preserves the actual
        // table body and does not recreate or scroll its rows.
        if (canPinStart && scroll.value > 0 && pinnedStartWidth != null && pinnedStartHeader != null && pinnedStartContent != null) {
            // An explicit width is essential on Web/Wasm: an unconstrained
            // sibling Column may be measured to the full viewport width and
            // paint an opaque surface over every non-frozen column.
            Column(
                Modifier
                    .align(Alignment.TopStart)
                    .width(pinnedStartWidth)
                    .zIndex(4f)
                    .clipToBounds()
            ) {
                Box(
                    Modifier
                        .zIndex(2f)
                        .graphicsLayer { translationY = stickyOffset }
                        .background(surface)
                        .then(if (stickyOffset > 0f) Modifier.shadow(3.dp) else Modifier)
                ) { pinnedStartHeader() }
                Column(Modifier.background(surface)) { pinnedStartContent() }
            }
        }
        // Draw above both sticky layers without intercepting taps or swipes.
        Box(Modifier.matchParentSize().zIndex(5f).drawWithCache {
            val fade = 10.dp.toPx()
            val left = inset.toPx()
            val right = size.width - fade
            val strip = Size(fade, size.height)
            val leading = Brush.horizontalGradient(listOf(edgeColor, clear), left, left + fade)
            val trailing = Brush.horizontalGradient(listOf(clear, edgeColor), right, size.width)
            onDrawBehind {
                if (scroll.canScrollBackward) drawRect(leading, Offset(left, 0f), strip)
                if (scroll.canScrollForward) drawRect(trailing, Offset(right, 0f), strip)
            }
        })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TableScrollControls(
    scroll: ScrollState,
    showWhenStationary: Boolean = false,
    compact: Boolean = false,
    stepDistance: Float = 720f,
    mobile: Boolean = oms.layout.LocalMobileLayout.current,
    desktopNavigator: Boolean = false
) {
    val showEdges = compact || desktopNavigator
    val stepSize = when {
        compact -> 24.dp
        desktopNavigator -> 40.dp
        else -> 48.dp
    }
    val maxValue = scroll.maxValue
    // Tables keep their navigator at the bottom of the screen even when a
    // wide viewport temporarily fits every column. Charts retain the compact
    // behaviour by using the default false value.
    if (!showWhenStationary && maxValue <= 0) return
    val canScroll = maxValue > 0
    val percentage = if (canScroll) {
        ((scroll.value.toFloat() / maxValue.toFloat()) * 100).toInt()
    } else 0
    val scope = rememberCoroutineScope()
    @Composable
    fun EdgeButton(end: Boolean) {
        val description = LocalizationManager.t(
            if (desktopNavigator) {
                if (end) "table_scroll_end" else "table_scroll_start"
            } else if (end) "chart_scroll_end" else "chart_scroll_start"
        )
        val enabled = canScroll && if (end) scroll.value < maxValue else scroll.value > 0
        OmsTooltipBox(tooltip = { Text(description) }) {
            IconButton(
                onClick = { scope.launch { scroll.animateScrollTo(if (end) scroll.maxValue else 0) } },
                enabled = enabled,
                modifier = Modifier.size(if (compact) 24.dp else 32.dp).chartControlFocus().then(if (enabled) Modifier.buttonHandCursor() else Modifier)
            ) {
                Icon(if (end) Icons.Default.LastPage else Icons.Default.FirstPage,
                    contentDescription = description, modifier = Modifier.size(18.dp))
            }
        }
    }
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides if (showEdges) 0.dp else 48.dp) {
    Row(
        Modifier.padding(
            horizontal = if (desktopNavigator) 8.dp else 12.dp,
            vertical = if (compact || mobile) 0.dp else if (desktopNavigator) 4.dp else 8.dp
        ),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showEdges) EdgeButton(end = false)
        HoldToScrollButton(
            tooltip = LocalizationManager.t("scroll_table_left"),
            icon = Icons.Default.KeyboardArrowLeft,
            scrollState = scroll,
            direction = -1,
            clickDistance = stepDistance,
            // A long table/chart can span several thousand pixels.  At the
            // former 16 px/frame rate a held arrow felt unresponsive; keep
            // the motion smooth but make continuous horizontal navigation
            // materially faster across every shared table and bar chart.
            continuousPixelsPerFrame = 32f,
            enabled = canScroll && scroll.value > 0,
            modifier = Modifier.size(stepSize)
        )
        if (desktopNavigator && canScroll) {
            val scrollLabel = LocalizationManager.t("table_scroll")
            OmsTooltipBox(
                modifier = Modifier.weight(1f),
                tooltip = {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(scrollLabel, style = MaterialTheme.typography.labelLarge)
                        Text(LocalizationManager.t("table_scroll_keys"), style = MaterialTheme.typography.bodySmall)
                    }
                }
            ) {
                Slider(
                    value = scroll.value.toFloat() / maxValue,
                    onValueChange = { fraction ->
                        val destination = (fraction * scroll.maxValue).roundToInt()
                        scope.launch { scroll.scrollTo(destination) }
                    },
                    modifier = Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 6.dp)
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown || event.isAltPressed ||
                                event.isCtrlPressed || event.isMetaPressed || event.isShiftPressed
                            ) return@onPreviewKeyEvent false
                            val step = stepDistance.roundToInt().coerceAtLeast(1)
                            val target = when (event.key) {
                                Key.MoveHome -> 0
                                Key.MoveEnd -> scroll.maxValue
                                Key.PageUp -> (scroll.value - step).coerceAtLeast(0)
                                Key.PageDown -> scroll.value + minOf(step, scroll.maxValue - scroll.value)
                                else -> return@onPreviewKeyEvent false
                            }
                            scope.launch { scroll.scrollTo(target) }
                            true
                        }
                        .semantics { contentDescription = scrollLabel }
                )
            }
            Text(
                "$percentage%",
                modifier = Modifier.width(42.dp).clearAndSetSemantics {},
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        } else if (!compact) Column(
            Modifier.width(48.dp).clearAndSetSemantics {
                contentDescription = "${LocalizationManager.t("table_scroll")}: $percentage%"
            },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text("$percentage%", style = MaterialTheme.typography.labelMedium)
            if (canScroll) {
                Box(Modifier.size(40.dp, 3.dp).background(MaterialTheme.colorScheme.outlineVariant)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(scroll.value.toFloat() / maxValue)
                        .background(MaterialTheme.colorScheme.primary))
                }
            }
        }
        HoldToScrollButton(
            tooltip = LocalizationManager.t("scroll_table_right"),
            icon = Icons.Default.KeyboardArrowRight,
            scrollState = scroll,
            direction = 1,
            clickDistance = stepDistance,
            continuousPixelsPerFrame = 32f,
            enabled = canScroll && scroll.value < maxValue,
            modifier = Modifier.size(stepSize)
        )
        if (showEdges) EdgeButton(end = true)
    }
}
}

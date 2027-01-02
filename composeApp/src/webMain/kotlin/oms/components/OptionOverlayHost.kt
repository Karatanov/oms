package oms.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import oms.localization.LocalizationManager

internal data class OptionMenu(
    val id: Any, val anchor: Rect, val labels: List<String>, val selectedIndex: Int,
    val onChoose: (Int) -> Unit, val onDismiss: () -> Unit, val focusOnOpen: Boolean = true,
    val selectedIndexes: Set<Int> = setOf(selectedIndex),
    val multiSelect: Boolean = false,
    val clearIndex: Int? = null,
    val searchTerms: List<String> = emptyList()
)
internal class OptionOverlayState {
    var menu by mutableStateOf<OptionMenu?>(null)
    fun focusSuggestions(id: Any, fromEnd: Boolean): Boolean {
        val current = menu?.takeIf { it.id === id && it.labels.isNotEmpty() } ?: return false
        menu = current.copy(
            focusOnOpen = true,
            selectedIndex = if (fromEnd) current.labels.lastIndex else current.selectedIndex
        )
        return true
    }

    fun dismiss(id: Any) { if (menu?.id === id) menu = null }
    fun updateAnchor(id: Any, anchor: Rect) {
        val current = menu ?: return
        if (current.id === id && current.anchor != anchor) menu = current.copy(anchor = anchor)
    }
}
internal val LocalOptionOverlay = staticCompositionLocalOf<OptionOverlayState> { error("OptionOverlayHost is required") }

/** One in-canvas overlay above pages and dialogs, without native popup focus loops. */
@Composable
fun OptionOverlayHost(content: @Composable () -> Unit) {
    val state = remember { OptionOverlayState() }
    DisposableEffect(state.menu != null) {
        setOmsCanvasOverlay(state.menu != null)
        onDispose { setOmsCanvasOverlay(false) }
    }
    CompositionLocalProvider(LocalOptionOverlay provides state) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            content()
            state.menu?.let { menu ->
                val density = LocalDensity.current
                val margin = 8.dp
                // The host sits outside page-local layout providers. Use its actual
                // viewport width so mobile menus are wide even for a small trigger.
                val mobile = maxWidth < 600.dp
                val availableWidth = (maxWidth - margin * 2).coerceAtLeast(1.dp)
                val rowHeight = if (mobile) 44.dp else 40.dp
                val width = if (mobile) availableWidth else {
                    val anchorWidth = with(density) { menu.anchor.width.toDp() }.coerceAtLeast(240.dp)
                    val preferredLimit = 520.dp.coerceAtMost(availableWidth)
                    if (anchorWidth >= preferredLimit) anchorWidth.coerceAtMost(availableWidth)
                    else {
                        val measurer = rememberTextMeasurer()
                        val style = MaterialTheme.typography.bodyMedium
                        // Measure one representative label, even for registries with thousands of rows.
                        val labelWidth = remember(menu.labels, measurer, style, density) {
                            val longest = menu.labels.maxByOrNull { it.length }.orEmpty()
                            val pixels = measurer.measure(longest.take(100), style, softWrap = false).size.width
                            with(density) { pixels.toDp() }
                        }
                        // Reserve space for padding, the gap and the trailing checkmark or checkbox.
                        val chrome = if (menu.multiSelect) 64.dp else 56.dp
                        (labelWidth + chrome).coerceIn(anchorWidth, preferredLimit)
                    }
                }
                val left = with(density) { menu.anchor.left.toDp() }.coerceIn(margin, (maxWidth - width - margin).coerceAtLeast(margin))
                val viewportBottom = (maxHeight - margin).coerceAtLeast(margin)
                val top = with(density) { menu.anchor.top.toDp() }.coerceIn(margin, viewportBottom)
                val bottom = with(density) { menu.anchor.bottom.toDp() }.coerceIn(margin, viewportBottom)
                val below = (maxHeight - bottom - margin).coerceAtLeast(0.dp)
                val above = (top - margin).coerceAtLeast(0.dp)
                // Use single-line rows only to choose a side. Wrapped rows can use the remaining space.
                val menuChrome = 8.dp + if (menu.multiSelect) 45.dp else 0.dp
                val menuLimit = if (mobile) 320.dp else {
                    // Budget whole single-line rows, leaving page context around the menu.
                    val rows = ((maxHeight * 0.45f - menuChrome) / rowHeight).toInt().coerceIn(8, 14)
                    rowHeight * rows + menuChrome
                }
                val desired = (rowHeight * menu.labels.size.coerceAtLeast(1) + menuChrome).coerceAtMost(menuLimit)
                val openBelow = below >= desired || below >= above
                val height = menuLimit.coerceAtMost(if (openBelow) below else above).coerceAtLeast(1.dp)
                val y = (if (openBelow) bottom else top - height)
                    .coerceIn(margin, (maxHeight - height - margin).coerceAtLeast(margin))
                val requester = remember(menu.id) { FocusRequester() }
                var menuFocused by remember(menu.id) { mutableStateOf(false) }
                var headerFocused by remember(menu.id) { mutableStateOf(false) }
                var returnToTop by remember(menu.id, menu.labels) { mutableStateOf(false) }
                var active by remember(menu.id, menu.labels, menu.selectedIndex) { mutableStateOf(menu.selectedIndex.coerceIn(0, (menu.labels.size - 1).coerceAtLeast(0))) }
                var selectionJump by remember(menu.id) { mutableIntStateOf(0) }
                val listState = rememberLazyListState()
                LaunchedEffect(menu.id, menu.focusOnOpen) { if (menu.focusOnOpen) requester.requestFocus() }
                LaunchedEffect(menu.id, menu.labels, active, height, width, returnToTop, selectionJump) {
                    if (returnToTop) {
                        try {
                            listState.animateScrollToItem(0)
                        } finally {
                            returnToTop = false
                        }
                        return@LaunchedEffect
                    }
                    androidx.compose.runtime.withFrameNanos { }
                    val layout = listState.layoutInfo
                    val row = layout.visibleItemsInfo.firstOrNull { it.index == active }
                    if (menu.labels.isEmpty()) return@LaunchedEffect
                    when {
                        row == null -> listState.animateScrollToItem(active)
                        row.offset < layout.viewportStartOffset ->
                            listState.animateScrollBy((row.offset - layout.viewportStartOffset).toFloat())
                        row.offset + row.size > layout.viewportEndOffset -> {
                            val overflow = row.offset + row.size - layout.viewportEndOffset
                            val toStart = row.offset - layout.viewportStartOffset
                            listState.animateScrollBy(minOf(overflow, toStart).toFloat())
                        }
                    }
                }
                Box(Modifier.fillMaxSize().clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null, onClickLabel = LocalizationManager.t("close"), onClick = menu.onDismiss))
                Surface(
                    modifier = Modifier.offset(left, y).width(width).height(height)
                        .wrapContentHeight(if (openBelow) Alignment.Top else Alignment.Bottom)
                        .focusRequester(requester)
                        .onFocusChanged { menuFocused = it.hasFocus }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) false
                            else if (headerFocused && event.key != Key.Escape) false
                            else when (event.key) {
                                Key.Escape -> { menu.onDismiss(); true }
                                Key.DirectionDown -> { active = (active + 1).coerceAtMost((menu.labels.size - 1).coerceAtLeast(0)); true }
                                Key.DirectionUp -> { active = (active - 1).coerceAtLeast(0); true }
                                Key.MoveHome -> { active = 0; true }
                                Key.MoveEnd -> { active = menu.labels.lastIndex.coerceAtLeast(0); true }
                                Key.PageDown, Key.PageUp -> {
                                    val layout = listState.layoutInfo
                                    val fullRows = layout.visibleItemsInfo.count { row ->
                                        row.offset >= layout.viewportStartOffset &&
                                            row.offset + row.size <= layout.viewportEndOffset
                                    }
                                    // Keep one complete row in common between successive pages.
                                    val step = (fullRows - 1).coerceAtLeast(1)
                                    val delta = if (event.key == Key.PageDown) step else -step
                                    active = (active + delta).coerceIn(0, menu.labels.lastIndex.coerceAtLeast(0))
                                    true
                                }
                                Key.Spacebar, Key.Enter, Key.NumPadEnter -> {
                                    if (active in menu.labels.indices) menu.onChoose(active)
                                    true
                                }
                                Key.Tab -> { menu.onDismiss(); true }
                                else -> false
                            }
                        }.focusable(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column {
                    if (menu.multiSelect) {
                        Row(Modifier.fillMaxWidth().height(44.dp).padding(horizontal = 4.dp)
                            .onFocusChanged { headerFocused = it.hasFocus }.focusGroup(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically) {
                            val total = menu.labels.size - if (menu.clearIndex != null && menu.clearIndex in menu.labels.indices) 1 else 0
                            val selectedRows = remember(menu.selectedIndexes, menu.clearIndex, menu.labels.size) {
                                menu.selectedIndexes.filter { it != menu.clearIndex && it in menu.labels.indices }.sorted()
                            }
                            val selectedCount = selectedRows.size
                            val countLabel = LocalizationManager.t("picker_selection_count")
                                .replace("{count}", selectedCount.toString())
                                .replace("{total}", total.toString())
                            BoxWithConstraints(Modifier.weight(1f).padding(start = 8.dp)) {
                                val compactCount = maxWidth < 160.dp * density.fontScale
                                val countText = if (compactCount) "$selectedCount / $total" else countLabel
                                val jumpLabel = LocalizationManager.t("picker_next_selected")
                                OmsTooltipBox(enabled = selectedCount > 0, tooltip = { Text(jumpLabel) }) {
                                    val action = if (selectedCount == 0) Modifier else Modifier
                                        .pointerHoverIcon(PointerIcon.Hand)
                                        .clickable(role = Role.Button, onClickLabel = jumpLabel) {
                                            requester.requestFocus()
                                            returnToTop = false
                                            active = selectedRows.firstOrNull { it > active } ?: selectedRows.first()
                                            selectionJump++
                                        }
                                    Box(action.height(40.dp).padding(horizontal = 4.dp),
                                        contentAlignment = Alignment.CenterStart) {
                                        Text(
                                            if (selectedCount > 0) "$countText  ↓" else countText,
                                            modifier = Modifier.clearAndSetSemantics { contentDescription = countLabel },
                                            style = MaterialTheme.typography.labelMedium,
                                            color = if (selectedCount > 0) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            val clear = menu.clearIndex
                            if (clear != null && selectedCount > 0 && listState.firstVisibleItemIndex > clear) {
                                val clearLabel = menu.labels[clear]
                                OmsTooltipBox(tooltip = { Text(clearLabel) }) {
                                    WorkspaceIconButton(
                                        onClick = {
                                            requester.requestFocus()
                                            menu.onChoose(clear)
                                        },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(Icons.Default.ClearAll, clearLabel, Modifier.size(20.dp))
                                    }
                                }
                            }
                            if (listState.canScrollBackward) {
                                WorkspaceIconButton(
                                    onClick = {
                                        requester.requestFocus()
                                        active = if (menu.clearIndex == 0 && menu.labels.size > 1) 1 else 0
                                        returnToTop = true
                                    },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(Icons.Default.VerticalAlignTop,
                                        LocalizationManager.t("chart_scroll_start"), Modifier.size(18.dp))
                                }
                            }
                            if (width < 320.dp * density.fontScale.coerceAtLeast(1f)) {
                                WorkspaceIconButton(onClick = menu.onDismiss, modifier = Modifier.size(40.dp)) {
                                    Icon(Icons.Default.Close, LocalizationManager.t("close"), Modifier.size(20.dp))
                                }
                            } else WorkspaceTextButton(onClick = menu.onDismiss) {
                                Text(LocalizationManager.t("close"))
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    LazyColumn(modifier = Modifier.weight(1f, fill = false).optionScrollIndicator(listState), state = listState,
                        contentPadding = PaddingValues(vertical = 4.dp)) {
                        if (menu.labels.isEmpty()) item { Text(LocalizationManager.t("no_options"), Modifier.padding(12.dp)) }
                        itemsIndexed(menu.labels, key = { index, _ -> index }) { index, label ->
                            val isClearAction = menu.clearIndex == index
                            val isSelected = index in menu.selectedIndexes
                            val hoverSource = remember(menu.id, index) { MutableInteractionSource() }
                            val hovered by hoverSource.collectIsHoveredAsState()
                            val keyboardActive = menuFocused && !headerFocused && index == active
                            val rowColor = when {
                                isSelected -> MaterialTheme.colorScheme.primaryContainer
                                hovered || keyboardActive -> MaterialTheme.colorScheme.surfaceContainerLow
                                else -> MaterialTheme.colorScheme.surface
                            }
                            val rowAction = when {
                                isClearAction -> Modifier.clickable(role = Role.Button) { menu.onChoose(index) }
                                menu.multiSelect -> Modifier.toggleable(value = isSelected, role = Role.Checkbox) { menu.onChoose(index) }
                                else -> Modifier.clickable(role = Role.RadioButton) { menu.onChoose(index) }
                                    .semantics { selected = isSelected }
                            }
                            Row(Modifier.fillMaxWidth()
                                .background(rowColor)
                                .then(if (keyboardActive) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.extraSmall) else Modifier)
                                .hoverable(hoverSource)
                                .then(rowAction)
                                .pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true)
                                .heightIn(min = rowHeight).padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val displayLabel = remember(label, menu.searchTerms) {
                                    buildAnnotatedString {
                                        append(label)
                                        val emphasis = SpanStyle(fontWeight = FontWeight.Bold)
                                        for (term in menu.searchTerms) {
                                            if (term.isBlank()) continue
                                            var start = label.indexOf(term, ignoreCase = true)
                                            while (start >= 0) {
                                                val end = start + term.length
                                                addStyle(emphasis, start, end)
                                                start = label.indexOf(term, end, ignoreCase = true)
                                            }
                                        }
                                    }
                                }
                                Text(displayLabel, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
                                when {
                                    isClearAction -> Icon(
                                        Icons.Default.ClearAll, null, Modifier.size(20.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    menu.multiSelect -> Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = null
                                    )
                                    isSelected -> Icon(
                                        Icons.Default.Check, null, Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    else -> Spacer(Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                    }
                }
            }
        }
    }
}

/** Use visible fractions of rows so wrapped labels do not require a fixed row height. */
@Composable
private fun Modifier.optionScrollIndicator(state: LazyListState): Modifier {
    val color = MaterialTheme.colorScheme.primary
    return drawWithContent {
        drawContent()
        if (!state.canScrollBackward && !state.canScrollForward) return@drawWithContent
        val info = state.layoutInfo
        val first = info.visibleItemsInfo.firstOrNull() ?: return@drawWithContent
        val last = info.visibleItemsInfo.last()
        val start = first.index + ((info.viewportStartOffset - first.offset).toFloat() /
            first.size.coerceAtLeast(1)).coerceIn(0f, 1f)
        val end = last.index + ((info.viewportEndOffset - last.offset).toFloat() /
            last.size.coerceAtLeast(1)).coerceIn(0f, 1f)
        val visible = (end - start).coerceAtLeast(0f)
        val total = info.totalItemsCount.coerceAtLeast(1)
        val track = (size.height - 8.dp.toPx()).coerceAtLeast(0f)
        val thumb = (track * visible / total).coerceAtLeast(18.dp.toPx()).coerceAtMost(track)
        val progress = when {
            !state.canScrollBackward -> 0f
            !state.canScrollForward -> 1f
            else -> (start / (total - visible).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
        }
        val origin = Offset(size.width - 6.dp.toPx(), 4.dp.toPx())
        val thickness = 3.dp.toPx()
        drawRect(color.copy(alpha = 0.1f), origin, Size(thickness, track))
        drawRect(color.copy(alpha = 0.6f), origin + Offset(0f, (track - thumb) * progress), Size(thickness, thumb))
    }
}

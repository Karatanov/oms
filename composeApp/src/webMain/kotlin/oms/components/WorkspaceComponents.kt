package oms.components

import androidx.compose.foundation.background
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.border
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FirstPage
import androidx.compose.material.icons.filled.LastPage
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import oms.localization.LocalizationManager
import oms.theme.OmsDimensions

@Composable
fun OmsBadge(text: String, color: Color, fontWeight: FontWeight = FontWeight.Medium) {
    Text(text, color = color, fontWeight = fontWeight,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.background(color.copy(alpha = .09f), RoundedCornerShape(4.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PageHeading(
    title: String,
    icon: ImageVector,
    subtitle: String? = null,
    iconText: String? = null,
    actions: (@Composable () -> Unit)? = null
) {
    val mobile = oms.layout.LocalMobileLayout.current
    BoxWithConstraints(Modifier.fillMaxWidth()
        .background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium)
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
        .padding(horizontal = if (mobile) 10.dp else 12.dp, vertical = if (mobile) 8.dp else 12.dp)) {
        // FlowRow introduces another layout scope, so retain this constraint
        // before composing the responsive action area.
        val availableWidth = maxWidth
        @Composable fun HeadingText(textModifier: Modifier = Modifier) {
            Box(Modifier.size(28.dp).background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.medium), contentAlignment = Alignment.Center) {
                if (iconText == null) Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                else Text(
                    iconText,
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 20.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Column(textModifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                var titleTruncated by remember(title) { mutableStateOf(false) }
                OmsTooltipBox(
                    tooltip = { Text(title) },
                    enabled = titleTruncated,
                    openOnPress = true
                ) {
                    Text(
                        title,
                        modifier = Modifier.semantics { heading() }
                            .then(if (titleTruncated) Modifier.buttonHandCursor() else Modifier),
                        style = if (mobile) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { titleTruncated = it.hasVisualOverflow }
                    )
                }
                subtitle?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        if (availableWidth >= 620.dp) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                HeadingText(Modifier.weight(1f))
                actions?.let { content ->
                    FlowRow(
                        Modifier.widthIn(max = minOf(520.dp, availableWidth * .5f)),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically
                    ) { content() }
                }
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (mobile) 4.dp else 8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { HeadingText(Modifier.weight(1f)) }
                actions?.let { content ->
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically
                    ) { content() }
                }
            }
        }
    }
}

/** Local loading/error/empty feedback, never a silent blank region. */
@Composable
fun ContentState(message: String, loading: Boolean = false, error: Boolean = false, onRetry: (() -> Unit)? = null) {
    val background = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerLow
    val foreground = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface
    val iconTint = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.primary

    @Composable
    fun StatusIcon() {
        if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = iconTint)
        else Icon(if (error) Icons.Outlined.ErrorOutline else Icons.Outlined.Info, null, tint = iconTint, modifier = Modifier.size(18.dp))
    }

    @Composable
    fun RetryAction() {
        onRetry?.let { retry ->
            oms.components.WorkspaceOutlinedButton(
                onClick = retry,
                enabled = !loading,
                modifier = if (loading) Modifier else Modifier.buttonHandCursor(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = foreground)
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(LocalizationManager.t("retry"))
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth().background(background, MaterialTheme.shapes.medium)
        .border(1.dp, if (error) MaterialTheme.colorScheme.error.copy(alpha = .2f) else MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
        .padding(OmsDimensions.SpaceMedium)) {
        @Composable
        fun Message(modifier: Modifier) {
            Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                StatusIcon()
                Text(message, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium, color = foreground)
            }
        }
        val textScale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (onRetry == null) {
            Message(Modifier.fillMaxWidth())
        } else if (maxWidth >= 440.dp * textScale) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Message(Modifier.weight(1f))
                RetryAction()
            }
        } else if (maxWidth >= 240.dp * textScale) {
            val retryLabel = LocalizationManager.t("retry")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Message(Modifier.weight(1f))
                OmsTooltipBox(tooltip = { Text(retryLabel) }, enabled = !loading) {
                    WorkspaceIconButton(
                        onClick = onRetry,
                        enabled = !loading,
                        modifier = Modifier.size(44.dp).chartControlFocus(),
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = foreground.copy(alpha = .08f),
                            contentColor = foreground
                        )
                    ) {
                        Icon(Icons.Outlined.Refresh, retryLabel, Modifier.size(20.dp))
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Message(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { RetryAction() }
            }
        }
    }
}

/** Compact chart pairs keep at least 376 dp per card, stacking on narrow screens. */
@Composable
fun AdaptiveChartRow(first: @Composable () -> Unit, second: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 760.dp) Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(Modifier.weight(1f)) { first() }
            Box(Modifier.weight(1f)) { second() }
        } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            first()
            second()
        }
    }
}

@Composable
internal fun pageSummary(currentPage: Int, pageCount: Int, pageSize: Int, total: Int): String {
    val count = formatGroupedNumber(total.toLong())
    val mobile = oms.layout.LocalMobileLayout.current
    if (!mobile && (pageCount <= 1 || total == 0)) {
        return LocalizationManager.t("pagination_total").replace("{total}", count)
    }
    if (total == 0) return "0 / 0"
    val page = currentPage.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
    val start = page.toLong() * pageSize + 1
    val end = minOf(start + pageSize - 1, total.toLong())
    val range = if (start == end) formatGroupedNumber(start)
        else "${formatGroupedNumber(start)}–${formatGroupedNumber(end)}"
    if (mobile) return "$range / $count"
    return LocalizationManager.t("page_of")
        .replace("{range}", range)
        .replace("{page}", formatGroupedNumber(page.toLong() + 1))
        .replace("{pages}", formatGroupedNumber(pageCount.toLong()))
        .replace("{total}", count)
}

@Composable
internal fun PageSizePicker(pageSize: Int, onPageSize: (Int) -> Unit, allowAll: Boolean = true) {
    val mobile = oms.layout.LocalMobileLayout.current
    InlineOptionPicker(
        options = if (allowAll) listOf(20, 50, 100, Int.MAX_VALUE) else listOf(20, 50, 100),
        selected = pageSize,
        prompt = LocalizationManager.t(if (mobile) "rows_per_page_short" else "rows_per_page"),
        onSelect = onPageSize,
        itemLabel = { if (it == Int.MAX_VALUE) LocalizationManager.t("all") else it.toString() },
        fillWidth = false,
        showSelectionContext = true,
        compact = !mobile
    )
}

/** Keep page-size and previous/next controls together, wrapping between groups. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdaptivePagination(sizeControls: @Composable () -> Unit, navigation: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        itemVerticalAlignment = Alignment.CenterVertically) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically) { sizeControls() }
        // Let the range share a line with the size picker before wrapping the arrow group.
        if (oms.layout.LocalMobileLayout.current) {
            navigation()
        } else FlowRow(
            modifier = Modifier.widthIn(max = 440.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            navigation()
        }
    }
}

@Composable
fun FormSectionTitle(text: String, icon: ImageVector) {
    val mobile = oms.layout.LocalMobileLayout.current
    if (!mobile) HorizontalDivider(Modifier.padding(top = 8.dp, bottom = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
    Row(
        modifier = Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = .45f), MaterialTheme.shapes.small)
            .padding(horizontal = 10.dp, vertical = if (mobile) 5.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(Modifier.size(if (mobile) 24.dp else 28.dp).background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(OmsDimensions.IconSize), tint = MaterialTheme.colorScheme.primary)
        }
        Text(
            text,
            modifier = Modifier.weight(1f).semantics { heading() },
            style = if (mobile) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

/** Shared compact pagination control, including a visible keyboard focus ring. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PageNavigationButton(label: String, icon: ImageVector, enabled: Boolean, onClick: () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        OmsTooltipBox(tooltip = { Text(label) }, enabled = enabled) {
            WorkspaceIconButton(
                onClick = onClick,
                enabled = enabled,
                modifier = Modifier.size(if (oms.layout.LocalMobileLayout.current) 40.dp else 32.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.extraSmall)
                    .chartControlFocus(),
                colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.primary)
            ) {
                Icon(icon, contentDescription = label, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
fun PageArrow(forward: Boolean, enabled: Boolean, onClick: () -> Unit) {
    PageNavigationButton(
        label = LocalizationManager.t(if (forward) "next_page" else "previous_page"),
        icon = if (forward) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.AutoMirrored.Filled.KeyboardArrowLeft,
        enabled = enabled,
        onClick = onClick
    )
}

/** Emits the range and the navigation group into AdaptivePagination. */
@Composable
fun PageNavigation(currentPage: Int, pageCount: Int, summary: String, onPage: (Int) -> Unit) {
    val lastPage = (pageCount - 1).coerceAtLeast(0)
    val mobile = oms.layout.LocalMobileLayout.current
    var editing by remember(currentPage, pageCount, mobile) { mutableStateOf(false) }
    if (!mobile && lastPage > 1 && !editing) {
        val jump = LocalizationManager.t("pagination_jump")
        OmsTooltipBox(tooltip = { Text(jump) }) {
            WorkspaceTextButton(
                onClick = { editing = true },
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(summary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Default.Edit, jump, Modifier.size(14.dp))
            }
        }
    } else if (mobile || !editing) {
        Text(summary, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
    if (editing) {
        PageNumberEntry(currentPage, pageCount, onCancel = { editing = false }) {
            editing = false
            onPage(it)
        }
    } else if (lastPage > 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        if (lastPage > 1) PageNavigationButton(LocalizationManager.t("first_page"), Icons.Default.FirstPage, currentPage > 0) { onPage(0) }
        PageArrow(forward = false, enabled = currentPage > 0) { onPage((currentPage - 1).coerceAtLeast(0)) }
        if (mobile && pageCount > 51) {
            OmsTooltipBox(
                modifier = Modifier.weight(1f, fill = false).widthIn(max = 92.dp),
                tooltip = { Text(LocalizationManager.t("pagination_jump")) }
            ) {
                WorkspaceOutlinedButton(onClick = { editing = true }, contentPadding = PaddingValues(6.dp)) {
                    Text(formatGroupedNumber(currentPage.toLong() + 1),
                        modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Default.Edit, LocalizationManager.t("pagination_jump"), Modifier.size(16.dp))
                }
            }
        } else if (mobile && pageCount > 2) {
            InlineOptionPicker(
                options = remember(pageCount) { (0 until pageCount).toList() },
                selected = currentPage,
                prompt = LocalizationManager.t("pagination_jump"),
                itemLabel = { formatGroupedNumber(it.toLong() + 1) },
                onSelect = onPage,
                fillWidth = false,
                modifier = Modifier.weight(1f, fill = false).widthIn(max = 92.dp)
            )
        }
        PageArrow(forward = true, enabled = currentPage < lastPage) { onPage((currentPage + 1).coerceAtMost(lastPage)) }
        if (lastPage > 1) PageNavigationButton(LocalizationManager.t("last_page"), Icons.Default.LastPage, currentPage < lastPage) { onPage(lastPage) }
    }
}

@Composable
private fun PageNumberEntry(currentPage: Int, pageCount: Int, onCancel: () -> Unit, onPage: (Int) -> Unit) {
    var input by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val target = input.toIntOrNull()?.takeIf { it in 1..pageCount }
    val jump = LocalizationManager.t("pagination_jump")
    val desktop = !oms.layout.LocalMobileLayout.current
    fun step(delta: Int) {
        val base = target ?: (currentPage + 1)
        input = (base.toLong() + delta).coerceIn(1L, pageCount.toLong()).toString()
    }
    fun submit() { if (target != null) onPage(target - 1) }
    Row(Modifier.widthIn(max = 320.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = input,
            onValueChange = { value -> if (value.all { it in '0'..'9' }) input = value },
            modifier = Modifier.weight(1f).focusRequester(focus).onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) false
                else when (event.key) {
                    Key.DirectionUp -> { step(1); true }
                    Key.DirectionDown -> { step(-1); true }
                    Key.PageUp -> { step(10); true }
                    Key.PageDown -> { step(-10); true }
                    Key.Escape -> { onCancel(); true }
                    Key.Enter, Key.NumPadEnter -> { submit(); true }
                    else -> false
                }
            },
            label = { Text(jump) },
            placeholder = { Text("1–$pageCount") },
            isError = input.isNotEmpty() && target == null,
            supportingText = if (input.isNotEmpty() && target == null) {
                { Text("1–$pageCount") }
            } else if (desktop) {
                { Text(LocalizationManager.t("pagination_steps")) }
            } else null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { submit() }, onDone = { submit() })
        )
        PageNavigationButton(jump, Icons.Default.Check, target != null) { submit() }
        PageNavigationButton(LocalizationManager.t("cancel"), Icons.Default.Close, true, onCancel)
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
}

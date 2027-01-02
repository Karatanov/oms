package oms.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDropUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import androidx.compose.ui.input.key.*
import oms.localization.LocalizationManager
import oms.theme.OmsDimensions

/** Anchored in the application overlay host: never measured as page content. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> InlineOptionPicker(
    options: List<T>, selected: T?, prompt: String, onSelect: (T) -> Unit,
    itemLabel: (T) -> String = { it.toString() },
    modifier: Modifier = Modifier, fillWidth: Boolean = true, enabled: Boolean = true,
    clearLabel: String? = null, onClear: (() -> Unit)? = null,
    compact: Boolean = false,
    showSelectionContext: Boolean = false,
    menuLabel: (T) -> String = itemLabel,
    loadOptionsOnOpen: (suspend () -> List<T>)? = null
) {
    val host = LocalOptionOverlay.current
    val id = remember { Any() }
    var anchor by remember { mutableStateOf(Rect.Zero) }
    val expanded = host.menu?.id === id
    var focused by remember { mutableStateOf(false) }
    val restoreFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }
    var loadJob by remember { mutableStateOf<Job?>(null) }
    fun showMenu(openOptions: List<T>) {
        val canClear = clearLabel != null && onClear != null
        host.menu = OptionMenu(
            id, anchor, (if (canClear) listOf(clearLabel!!) else emptyList()) + openOptions.map(menuLabel),
            openOptions.indexOf(selected).let { if (it < 0) 0 else it + if (canClear) 1 else 0 },
            onChoose = { index ->
                host.dismiss(id)
                if (canClear && index == 0) onClear?.invoke() else onSelect(openOptions[index - if (canClear) 1 else 0])
                restoreFocus.requestFocus()
            },
            onDismiss = { host.dismiss(id); restoreFocus.requestFocus() },
            selectedIndexes = openOptions.indexOfFirst { it == selected }.let { index ->
                when {
                    index >= 0 -> setOf(index + if (canClear) 1 else 0)
                    canClear && selected == null -> setOf(0)
                    else -> emptySet()
                }
            }
        )
    }
    DisposableEffect(id, enabled) {
        onDispose {
            loadJob?.cancel()
            loading = false
            host.dismiss(id)
        }
    }
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides
        if (compact) 0.dp else LocalMinimumInteractiveComponentSize.current) {
    oms.components.WorkspaceOutlinedButton(
        enabled = enabled,
        modifier = modifier.then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = if (compact) 32.dp else OmsDimensions.ControlHeight)
            .onGloballyPositioned {
                if (it.isAttached) {
                    anchor = it.boundsInRoot()
                    host.updateAnchor(id, anchor)
                }
            }
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (loading && event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                    loadJob?.cancel()
                    loading = false
                    true
                } else false
            }
            .semantics {
                stateDescription = LocalizationManager.t(
                    when {
                        loading -> "loading_records"
                        loadFailed -> "picker_load_failed"
                        expanded -> "expanded"
                        else -> "collapsed"
                    }
                )
            }
            .then(Modifier.focusRequesterForPicker(restoreFocus)),
        shape = MaterialTheme.shapes.small,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = if (compact) 2.dp else 4.dp),
        border = androidx.compose.foundation.BorderStroke(
            if (focused && enabled) 2.dp else 1.dp,
            when {
                loadFailed && enabled -> MaterialTheme.colorScheme.error
                enabled && (focused || expanded) -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.outlineVariant
            }
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        onClick = {
            if (!loading) {
                loadFailed = false
                if (expanded) host.dismiss(id)
                else if (loadOptionsOnOpen == null) showMenu(options)
                else {
                    loading = true
                    loadJob = scope.launch {
                        try {
                            val loadedOptions = loadOptionsOnOpen()
                            if (isActive) showMenu(loadedOptions)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            if (isActive) loadFailed = true
                        } finally {
                            if (isActive) loading = false
                        }
                    }
                }
            }
        }
    ) {
        OmsTooltipBox(
            modifier = Modifier.weight(1f, fill = fillWidth),
            enabled = enabled && !expanded && !loading && selected != null,
            tooltip = { Text(selected?.let { "$prompt: ${itemLabel(it)}" } ?: prompt) }
        ) {
        Column {
            Text(
                selected?.let { if (showSelectionContext) "$prompt: ${itemLabel(it)}" else itemLabel(it) } ?: prompt,
                maxLines = if (!compact && fillWidth && oms.layout.LocalMobileLayout.current) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium
            )
            if (loadFailed && enabled) {
                Text(
                    LocalizationManager.t("picker_retry_load"),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
        }
        Spacer(Modifier.width(if (compact) 4.dp else 8.dp))
        if (loading) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                when {
                    loadFailed -> Icons.Default.Refresh
                    expanded -> Icons.Default.ArrowDropUp
                    else -> Icons.Default.ArrowDropDown
                },
                contentDescription = if (loadFailed) LocalizationManager.t("retry") else null,
                modifier = Modifier.size(20.dp),
                tint = if (loadFailed && enabled) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
        }
    }
    }
}

private fun Modifier.focusRequesterForPicker(requester: androidx.compose.ui.focus.FocusRequester): Modifier =
    this.then(androidx.compose.ui.Modifier.focusRequester(requester))

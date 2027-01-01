package oms.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDropUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import oms.localization.LocalizationManager

/** Text search selector for large option sets. The canonical value changes only after selection. */
@Composable
fun <T> SearchableOptionPicker(
    options: List<T>,
    selected: T?,
    label: String,
    onSelect: (T) -> Unit,
    itemLabel: (T) -> String = { it.toString() },
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    maxSuggestions: Int = 50,
    loadOptionsOnInput: (suspend () -> List<T>)? = null,
    placeholder: String? = null,
    restoreSelectionOnDismiss: Boolean = false
) {
    val host = LocalOptionOverlay.current
    val inputFocus = remember { FocusRequester() }
    var inputFocused by remember { mutableStateOf(false) }
    val id = remember { Any() }
    var anchor by remember { mutableStateOf(Rect.Zero) }
    var query by remember { mutableStateOf(TextFieldValue(selected?.let(itemLabel).orEmpty())) }
    var availableOptions by remember { mutableStateOf(options) }
    val scope = rememberCoroutineScope()
    var pendingLoad by remember { mutableStateOf<Job?>(null) }
    var noMatches by remember { mutableStateOf(false) }
    var emptyOptions by remember { mutableStateOf(false) }
    var moreMatches by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }
    var searchVersion by remember { mutableStateOf(0) }
    val selectedLabel = selected?.let(itemLabel).orEmpty()
    var previousLabel by remember(selected) { mutableStateOf(selectedLabel) }
    var previousSelection by remember { mutableStateOf(selected) }
    DisposableEffect(id, enabled) {
        onDispose {
            searchVersion++
            pendingLoad?.cancel()
            loading = false
            host.dismiss(id)
        }
    }

    fun showMatches(entered: String, source: List<T>, focusMenu: Boolean = false) {
        val limit = maxSuggestions.coerceAtLeast(1)
        val candidates = source.rankedOptions(entered, limit.coerceAtMost(Int.MAX_VALUE - 1) + 1, itemLabel)
        val initial = candidates.take(limit)
        // Keep a selected option reachable even when the menu only shows a prefix.
        // Use the current source so removed options cannot reappear.
        val matches = if (entered.isBlank() && selected != null &&
            source.size > limit && initial.none { it == selected }) {
            val index = source.indexOfFirst { it == selected }
            if (index < 0) initial else buildList<T> {
                add(source[index])
                addAll(initial.take(limit - 1))
            }
        } else initial
        moreMatches = candidates.size > limit
        emptyOptions = source.isEmpty()
        noMatches = entered.isNotBlank() && matches.isEmpty() && !emptyOptions
        if (matches.isEmpty()) {
            host.dismiss(id)
        } else {
            host.menu = OptionMenu(
                id = id,
                anchor = anchor,
                labels = matches.map(itemLabel),
                searchTerms = entered.optionSearchTerms(),
                selectedIndex = if (entered.isBlank()) matches.indexOfFirst { it == selected }.coerceAtLeast(0) else 0,
                selectedIndexes = matches.indices.filterTo(mutableSetOf()) { matches[it] == selected },
                onChoose = { index ->
                    val choice = matches[index]
                    query = TextFieldValue(itemLabel(choice))
                    host.dismiss(id)
                    onSelect(choice)
                },
                onDismiss = {
                    if (restoreSelectionOnDismiss) {
                        query = TextFieldValue(selectedLabel)
                        moreMatches = false
                    }
                    host.dismiss(id)
                },
                focusOnOpen = focusMenu
            )
        }
    }

    LaunchedEffect(options) { availableOptions = options }
    LaunchedEffect(selected, selectedLabel, LocalizationManager.currentLanguage, availableOptions, maxSuggestions) {
        val selectionChanged = previousSelection != selected
        val editing = !selectionChanged && query.text != previousLabel
        if (!editing && query.text != selectedLabel) query = TextFieldValue(selectedLabel)
        previousSelection = selected
        previousLabel = selectedLabel

        val openMenu = host.menu?.takeIf { it.id === id }
        if (enabled && !loading && !loadFailed && (openMenu != null || (inputFocused && (noMatches || emptyOptions)))) {
            showMatches(if (editing) query.text else "", availableOptions, openMenu?.focusOnOpen == true)
        }
    }

    fun searchOptions(text: String) {
        searchVersion++
        val version = searchVersion
        pendingLoad?.cancel()
        noMatches = false
        emptyOptions = false
        moreMatches = false
        loadFailed = false
        loading = false
        if (loadOptionsOnInput == null) {
            showMatches(text, availableOptions)
        } else {
            host.dismiss(id)
            loading = true
            pendingLoad = scope.launch {
                try {
                    val source = loadOptionsOnInput()
                    if (isActive && version == searchVersion) {
                        availableOptions = source
                        showMatches(text, source)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    if (isActive && version == searchVersion) loadFailed = true
                } finally {
                    if (version == searchVersion) loading = false
                }
            }
        }
    }

    OutlinedTextField(
        value = query,
        onValueChange = { entered ->
            if (entered.text == query.text) {
                query = entered
            } else {
                val safeQuery = entered.text.safeTextInput(200)
                query = entered.copy(text = safeQuery)
                searchOptions(safeQuery)
            }
        },
        label = { Text(label) },
        placeholder = if (placeholder != null) { { Text(placeholder) } } else null,
        isError = loadFailed && enabled,
        supportingText = if (enabled && (loadFailed || noMatches || emptyOptions || moreMatches)) {
            { Text(LocalizationManager.t(when {
                loadFailed -> "picker_load_failed"
                emptyOptions -> "no_options"
                noMatches -> "picker_no_matches"
                else -> "picker_more_matches"
            }).replace("{count}", maxSuggestions.coerceAtLeast(1).toString())) }
        } else null,
        trailingIcon = {
            if (loading && enabled) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else if (enabled && query.text.isNotEmpty() && query.text != selectedLabel && !loadFailed) {
                IconButton(
                    onClick = {
                        query = TextFieldValue()
                        if (inputFocused) searchOptions("") else inputFocus.requestFocus()
                    },
                    modifier = Modifier.buttonHandCursor()
                ) {
                    Icon(Icons.Default.Close, LocalizationManager.t("clear_search"), Modifier.size(18.dp))
                }
            } else if (loadFailed && enabled) {
                IconButton(onClick = { searchOptions(query.text) }) {
                    Icon(Icons.Default.Refresh, LocalizationManager.t("retry"))
                }
            } else {
                val openMenu = host.menu?.takeIf { it.id === id }
                val actionLabel = LocalizationManager.t(if (openMenu == null) "picker_show_options" else "close")
                OmsTooltipBox(tooltip = { Text(actionLabel) }, enabled = enabled) {
                    IconButton(
                        onClick = {
                            if (openMenu == null) searchOptions("") else openMenu.onDismiss()
                        },
                        enabled = enabled,
                        modifier = if (enabled) Modifier.buttonHandCursor() else Modifier
                    ) {
                        Icon(if (openMenu == null) Icons.Default.ArrowDropDown else Icons.Default.ArrowDropUp, actionLabel)
                    }
                }
            }
        },
        singleLine = true,
        enabled = enabled,
        modifier = modifier.fillMaxWidth()
            .onGloballyPositioned {
                if (it.isAttached) {
                    anchor = it.boundsInRoot()
                    host.updateAnchor(id, anchor)
                }
            }
            .focusRequester(inputFocus)
            .onFocusChanged { focusState ->
                inputFocused = focusState.isFocused
                if (focusState.isFocused) {
                    if (query.text == selectedLabel) {
                        query = query.copy(selection = TextRange(0, selectedLabel.length))
                        searchOptions("")
                    } else {
                        searchOptions(query.text)
                    }
                } else {
                    if (restoreSelectionOnDismiss && host.menu?.id !== id) {
                        query = TextFieldValue(selectedLabel)
                    }
                    searchVersion++
                    pendingLoad?.cancel()
                    loading = false
                    noMatches = false
                    emptyOptions = false
                    moreMatches = false
                }
            }
            .onPreviewKeyEvent { event ->
                when {
                    event.type == KeyEventType.KeyDown && event.key in setOf(Key.Enter, Key.NumPadEnter) &&
                        host.menu?.id === id && !moreMatches && query.composition == null -> {
                        val menu = host.menu ?: return@onPreviewKeyEvent false
                        val typed = query.text.trim()
                        val index = when {
                            menu.labels.size == 1 -> 0
                            menu.searchTerms.isEmpty() || typed.isEmpty() -> null
                            else -> menu.labels.indices.singleOrNull {
                                menu.labels[it].trim().equals(typed, ignoreCase = true)
                            }
                        } ?: return@onPreviewKeyEvent false
                        menu.onChoose(index)
                        true
                    }
                    event.type == KeyEventType.KeyDown &&
                        (event.key == Key.DirectionDown || event.key == Key.DirectionUp) ->
                        host.focusSuggestions(id, fromEnd = event.key == Key.DirectionUp)
                    event.type == KeyEventType.KeyDown && event.key == Key.Escape &&
                        (host.menu?.id === id || query.text != selectedLabel || loading ||
                            loadFailed || noMatches || emptyOptions || moreMatches) -> {
                        query = TextFieldValue(selectedLabel)
                        loadFailed = false
                        searchVersion++
                        pendingLoad?.cancel()
                        loading = false
                        noMatches = false
                        emptyOptions = false
                        moreMatches = false
                        host.dismiss(id)
                        true
                    }
                    else -> false
                }
            }
    )
}

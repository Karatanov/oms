package oms.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions

private val optionWhitespace = Regex("""[\s  ]+""")

internal fun String.optionSearchTerms(): List<String> =
    split(optionWhitespace).filter { it.isNotBlank() }.distinct()

/** Rank before limiting results so an exact code cannot be crowded out by partial matches. */
internal fun <T> List<T>.rankedOptions(
    query: String,
    limit: Int,
    labelOf: (T) -> String,
    alternateOf: ((T) -> String)? = null
): List<T> {
    val terms = query.optionSearchTerms()
    if (terms.isEmpty()) return take(limit)
    val phrase = query.trim()
    val groups = List(4) { mutableListOf<T>() }
    fun rank(label: String): Int = when {
        label.equals(phrase, true) -> 0
        !label.startsWith(phrase, true) -> 3
        label.getOrNull(phrase.length)?.isWhitespace() == true -> 1
        else -> 2
    }
    for (option in this) {
        val label = labelOf(option)
        val alternate = alternateOf?.invoke(option)
        if (!terms.all { label.contains(it, true) || alternate?.contains(it, true) == true }) continue
        val group = groups[minOf(rank(label), alternate?.let(::rank) ?: 3)]
        if (group.size < limit) group.add(option)
        if (groups.first().size == limit) break
    }
    return groups.asSequence().flatten().take(limit).toList()
}

/** Canonical values are preserved; matching can use either localized name. */
@Composable
fun AutocompleteField(value: String, onValueChange: (String) -> Unit, label: String,
    options: List<Pair<String, String>>, modifier: Modifier = Modifier, placeholder: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default, keyboardActions: KeyboardActions = KeyboardActions.Default, enabled: Boolean = true) {
    val host = LocalOptionOverlay.current
    val id = remember { Any() }
    val fieldFocus = remember { FocusRequester() }
    var anchor by remember { mutableStateOf(Rect.Zero) }
    var query by remember(value, options) { mutableStateOf(options.firstOrNull { it.first == value }?.second ?: value) }
    DisposableEffect(id, enabled) { onDispose { host.dismiss(id) } }
    OutlinedTextField(query, { entered ->
        val safeQuery = entered.safeTextInput(200)
        query = safeQuery
        onValueChange(safeQuery)
        val matches = if (safeQuery.isBlank()) emptyList() else options.rankedOptions(
            safeQuery, options.size, labelOf = { it.second }, alternateOf = { it.first }
        )
        if (matches.isEmpty()) host.dismiss(id) else host.menu = OptionMenu(id, anchor, matches.map { it.second }, 0,
            searchTerms = safeQuery.optionSearchTerms(),
            onChoose = { index -> host.dismiss(id); query = matches[index].second; onValueChange(matches[index].first); fieldFocus.requestFocus() },
            onDismiss = { host.dismiss(id); fieldFocus.requestFocus() }, focusOnOpen = false)
    }, label = { Text(label) }, placeholder = placeholder?.let { { Text(it) } }, singleLine = true, enabled = enabled,
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        modifier = modifier.fillMaxWidth().focusRequester(fieldFocus).onGloballyPositioned {
                if (it.isAttached) {
                    anchor = it.boundsInRoot()
                    host.updateAnchor(id, anchor)
                }
            }
            .onPreviewKeyEvent { event ->
                val menu = host.menu
                if (event.type != KeyEventType.KeyDown || menu == null || menu.id !== id) false
                else when (event.key) {
                    Key.DirectionDown, Key.DirectionUp ->
                        host.focusSuggestions(id, fromEnd = event.key == Key.DirectionUp)
                    Key.Enter, Key.NumPadEnter -> {
                        if (menu.labels.size == 1) {
                            menu.onChoose(0)
                            true
                        } else false
                    }
                    Key.Escape -> { host.dismiss(id); true }
                    else -> false
                }
            })
}

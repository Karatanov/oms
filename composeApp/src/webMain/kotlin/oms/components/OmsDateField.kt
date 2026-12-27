package oms.components

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import oms.localization.LocalizationManager
import kotlin.js.JsName

@JsName("currentIsoDate")
private external fun browserCurrentIsoDate(): String

@JsName("openNativeDatePicker")
private external fun openNativeDatePicker(value: String, anchorLeft: Float, anchorTop: Float, onSelected: (String) -> Unit)

@JsName("formatOmsDateTime")
private external fun browserFormatOmsDateTime(value: String): String

/** The user's local calendar date in the API's YYYY-MM-DD format. */
fun currentIsoDate(): String = browserCurrentIsoDate()

/** Displays dates as DD.MM.YYYY while preserving API-safe ISO YYYY-MM-DD values internally. */
@Composable
fun OmsDateField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    required: Boolean = false
) {
    val density = LocalDensity.current.density
    val inputFocus = remember { FocusRequester() }
    val mobile = oms.layout.LocalMobileLayout.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var anchorLeft by remember { mutableStateOf(16f) }
    var anchorTop by remember { mutableStateOf(16f) }
    // Native pickers are convenient, but dates also need to be usable with a
    // keyboard and pasted from a spreadsheet.  Keep a local display value so
    // an incomplete DD.MM.YYYY value does not overwrite the API-safe ISO one.
    var displayValue by remember { mutableStateOf(value.toOmsDate()) }
    var focused by remember { mutableStateOf(false) }
    val parsedDate = displayValue.toIsoDateOrNull()
    val invalidDate = displayValue.isNotBlank() && parsedDate?.let(::isValidIsoDate) != true
    val showError = invalidDate && (!focused || parsedDate != null || displayValue.length >= 10)
    androidx.compose.runtime.LaunchedEffect(value) {
        val formatted = value.toOmsDate()
        if (displayValue != formatted) displayValue = formatted
    }
    fun openCalendar() {
        openNativeDatePicker(value.takeIf(::isValidIsoDate).orEmpty(), anchorLeft, anchorTop) { selected ->
            onValueChange(selected)
            scope.launch {
                // The native input is removed after its change callback returns.
                withFrameNanos { }
                if (mobile) {
                    if (focused) focusManager.clearFocus()
                } else {
                    inputFocus.requestFocus()
                }
            }
        }
    }
    val digitsMode = mobile && (displayValue.all { it in '0'..'9' } ||
        displayValue.matches(Regex("[0-9]{2}[.][0-9]{2}[.][0-9]{4}")))
    OutlinedTextField(
        value = if (digitsMode) displayValue.replace(".", "") else displayValue,
        visualTransformation = if (digitsMode) mobileDateMask else VisualTransformation.None,
        onValueChange = { rawValue ->
            val raw = rawValue.trim()
            val dateOnly = pastedDateTime.matchEntire(raw)?.groupValues?.get(1) ?: raw
            val sanitized = dateOnly.replace('/', '.').filter { it.isDigit() || it == '.' || it == '-' }.take(10)
            if (digitsMode && sanitized.length > 8 && sanitized.all { it in '0'..'9' }) return@OutlinedTextField
            val entered = if (sanitized.length == 8 && sanitized.all { it in '0'..'9' }) {
                "${sanitized.take(2)}.${sanitized.substring(2, 4)}.${sanitized.takeLast(4)}"
            } else sanitized
            displayValue = entered
            onValueChange(entered.toIsoDateOrNull() ?: entered)
        },
        label = { Text(if (required) "$label *" else label) },
        placeholder = { Text(LocalizationManager.t(if (mobile) "date_digits_hint" else "date_format_hint")) },
        keyboardOptions = if (mobile) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
        modifier = modifier.focusRequester(inputFocus).onFocusChanged { focused = it.isFocused }.onPreviewKeyEvent { event ->
            if (event.type == KeyEventType.KeyDown && event.isAltPressed && event.key == Key.DirectionDown) {
                openCalendar()
                true
            } else false
        },
        readOnly = false,
        singleLine = true,
        isError = showError,
        supportingText = if (showError) ({ Text(LocalizationManager.t(if (mobile) "date_digits_invalid" else "date_invalid")) }) else null,
        trailingIcon = {
            Row {
                if (!required && displayValue.isNotEmpty()) {
                    val clearLabel = "${LocalizationManager.t("clear_selection")}: $label"
                    OmsTooltipBox(tooltip = { Text(clearLabel) }) {
                        WorkspaceIconButton(
                            onClick = {
                                displayValue = ""
                                onValueChange("")
                                inputFocus.requestFocus()
                            },
                            modifier = Modifier.size(40.dp).chartControlFocus()
                        ) {
                            Icon(Icons.Default.Close, contentDescription = clearLabel, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                val chooseDate = LocalizationManager.t("choose_date")
                OmsTooltipBox(tooltip = { Text(if (mobile) chooseDate else "$chooseDate · Alt + ↓") }) {
                    WorkspaceIconButton(
                        onClick = { openCalendar() },
                        modifier = Modifier.size(40.dp).chartControlFocus().onGloballyPositioned { coordinates ->
                            val position = coordinates.positionInWindow()
                            anchorLeft = position.x / density
                            anchorTop = (position.y + coordinates.size.height) / density
                        }
                    ) {
                        Icon(Icons.Default.CalendarMonth, contentDescription = chooseDate,
                            modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    )
}

// Keep separators out of the editable buffer so backspace always removes a digit.
private val mobileDateMask = VisualTransformation { input ->
    val digits = input.text
    val formatted = buildString {
        digits.forEachIndexed { index, digit ->
            if (index == 2 || index == 4) append('.')
            append(digit)
        }
    }
    TransformedText(AnnotatedString(formatted), object : OffsetMapping {
        override fun originalToTransformed(offset: Int): Int = when {
            offset > 4 -> offset + 2
            offset > 2 -> offset + 1
            else -> offset
        }
        override fun transformedToOriginal(offset: Int): Int = when {
            offset > 5 -> offset - 2
            offset > 2 -> offset - 1
            else -> offset
        }
    })
}

fun isValidIsoDate(value: String): Boolean {
    if (!Regex("\\d{4}-\\d{2}-\\d{2}").matches(value)) return false
    val (year, month, day) = value.split('-').map { it.toInt() }
    if (year !in 1..9999 || month !in 1..12) return false
    val leap = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)
    val days = listOf(31, if (leap) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
    return day in 1..days[month - 1]
}

// Date fields keep the calendar day as written, even for timestamps with an offset.
private val pastedDateTime = Regex(
    """([0-9]{1,2}[./][0-9]{1,2}[./][0-9]{4}|[0-9]{4}-[0-9]{2}-[0-9]{2}|[0-9]{8})(?:[Tt]|\s+)[0-9]{1,2}:[0-9]{2}(?::[0-9]{2}(?:[.,][0-9]+)?)?(?:\s*(?:[AaPp][Mm]|[Zz]|[+-][0-9]{2}:?[0-9]{2}))?"""
)

private fun String.toIsoDateOrNull(): String? {
    val normalized = trim()
    val ddMmYyyy = Regex("(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})").matchEntire(normalized)
    if (ddMmYyyy != null) {
        val (day, month, year) = ddMmYyyy.destructured
        return "$year-${month.padStart(2, '0')}-${day.padStart(2, '0')}"
    }
    return normalized.takeIf { Regex("\\d{4}-\\d{2}-\\d{2}").matches(it) }
}

fun String?.toOmsDate(): String {
    val value = this.orEmpty()
    val parts = value.split('-')
    return if (Regex("\\d{4}-\\d{2}-\\d{2}").matches(value)) "${parts[2]}.${parts[1]}.${parts[0]}" else value
}

/** Displays a UTC API timestamp in the browser's local timezone and active UI locale. */
fun String?.toOmsDateTime(): String =
    this?.takeIf { it.isNotBlank() }?.let { browserFormatOmsDateTime(it) }.orEmpty()

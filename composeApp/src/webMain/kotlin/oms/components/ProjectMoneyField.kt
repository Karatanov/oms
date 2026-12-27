package oms.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import oms.data.ProjectAmountDto
import oms.data.ProjectExchangeRate
import oms.localization.LocalizationManager as L
import kotlin.math.floor

private val groupedAmount = Regex("[0-9]{1,3}([ \u00A0\u202F][0-9]{3}){1,4}([.,][0-9]{0,2})?")

private fun String.amountInputText(): String =
    if (groupedAmount.matches(this)) filterNot { it.isWhitespace() } else this

internal val amountDisplay = VisualTransformation { input ->
    val integerLength = input.text.takeWhile { it in '0'..'9' }.length
    val separators = (1 until integerLength).filter { (integerLength - it) % 3 == 0 }
    val formatted = buildString {
        input.text.forEachIndexed { index, char ->
            if (index in separators) append('\u00A0')
            append(char)
        }
    }
    TransformedText(AnnotatedString(formatted), object : OffsetMapping {
        override fun originalToTransformed(offset: Int): Int = offset + separators.count { it < offset }
        override fun transformedToOriginal(offset: Int): Int {
            var original = offset
            for (position in separators) if (position < original) original--
            return original
        }
    })
}

data class ProjectMoneyDraft(
    val amount: String = "",
    val currency: String = "EUR",
    val converted: String = "",
    val rate: String = "",
    val date: String = "",
    val edited: Boolean = false
) {
    fun recalculate(): ProjectMoneyDraft {
        val value = amount.moneyNumber()
        val factor = rate.moneyNumber()
        return copy(converted = if (value != null && factor != null && factor > 0)
            moneyText(if (currency == "EUR") value * factor else value / factor) else "")
    }
    fun withRate(current: ProjectExchangeRate) = copy(rate = current.uahPerEur, date = current.date, edited = false).recalculate()
    fun toDto() = ProjectAmountDto(moneyText(amount.moneyNumber()!!), currency, moneyText(converted.moneyNumber()!!), rate.replace(',', '.').trimEnd('.'), date, edited)
    fun valid(): Boolean = amount.moneyNumber()?.let { it >= 0 && it < 1e13 } == true &&
        converted.moneyNumber()?.let { it >= 0 && it < 1e13 } == true &&
        rate.moneyNumber()?.let { it > 0 } == true && date.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))
    fun legacyUah(): Long = floor((if (currency == "UAH") amount else converted).moneyNumber()!! + .5).toLong()
}

private fun String.moneyNumber() = replace(',', '.').toDoubleOrNull()?.takeIf(Double::isFinite)
private fun moneyText(value: Double): String {
    if (!value.isFinite() || value < 0 || value >= 1e13) return ""
    val cents = floor(value * 100 + .5).toLong()
    return "${cents / 100}.${(cents % 100).toString().padStart(2, '0')}"
}

@Composable
fun ProjectMoneyField(label: String, value: ProjectMoneyDraft, currentRate: ProjectExchangeRate?, amountRequired: Boolean = false, onChange: (ProjectMoneyDraft) -> Unit) {
    val amountInput = Regex("[0-9]{0,13}([.,][0-9]{0,2})?")
    val rateInput = Regex("[0-9]{0,8}([.,][0-9]{0,8})?")
    val counterpart = if (value.currency == "EUR") "UAH" else "EUR"
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Keep the constraint value outside nested layout scopes: their receivers
            // otherwise hide BoxWithConstraintsScope.maxWidth on Kotlin/JS.
            val availableWidth = maxWidth
            val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
            val narrow = availableWidth < 480.dp * scale
            val pairCurrency = narrow && availableWidth >= 316.dp * scale
            val amountField: @Composable () -> Unit = {
                OutlinedTextField(value.amount, { input ->
                    val amount = input.amountInputText()
                    if (amountInput.matches(amount)) {
                    val changed = value.copy(amount = amount)
                    onChange(if (currentRate != null && !value.edited) changed.withRate(currentRate) else changed.recalculate())
                } }, label = { Text(L.t("amount") + ", " + value.currency + if (amountRequired) " *" else "") }, singleLine = true, visualTransformation = amountDisplay, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
            }
            val convertedField: @Composable () -> Unit = {
                OutlinedTextField(value.converted, { input ->
                    val converted = input.amountInputText()
                    if (amountInput.matches(converted)) onChange(value.copy(converted = converted, edited = true))
                },
                    label = { Text(L.t("project_money_equivalent") + ", " + counterpart) }, singleLine = true, visualTransformation = amountDisplay, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
            }
            val currencyPicker: @Composable () -> Unit = {
                InlineOptionPicker(listOf("EUR", "UAH"), value.currency, L.t("currency"), { selected ->
                    val changed = value.copy(currency = selected, amount = value.converted.ifBlank { value.amount }, converted = value.amount)
                    onChange(if (currentRate != null && !value.edited) changed.withRate(currentRate) else changed.recalculate())
                }, { if (pairCurrency) it else L.t("currency_${it.lowercase()}") })
            }
            val rateField: @Composable (Modifier) -> Unit = { modifier ->
                OutlinedTextField(value.rate, { if (rateInput.matches(it)) onChange(value.copy(rate = it, date = currentIsoDate(), edited = true).recalculate()) },
                label = { Text(L.t("project_money_rate")) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = modifier.fillMaxWidth())
            }
            val rateInfo: @Composable () -> Unit = {
                val source = when {
                    value.edited -> L.t("project_money_manual")
                    value.rate.isNotBlank() -> L.t("project_money_nbu")
                    else -> ""
                }
                val resetLabel = currentRate?.let {
                    L.t("project_money_reset").replace("{rate}", it.uahPerEur).replace("{date}", it.date.toOmsDate())
                }
                if (source.isNotEmpty() || resetLabel != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            listOf(source, value.date.toOmsDate()).filter { it.isNotBlank() }.joinToString(" · "),
                            style = if (value.edited) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodySmall,
                            color = if (value.edited) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        if (currentRate != null && resetLabel != null) {
                            OmsTooltipBox(tooltip = { Text(resetLabel) }) {
                                WorkspaceIconButton(
                                    onClick = { onChange(value.withRate(currentRate)) },
                                    modifier = Modifier.size(36.dp).chartControlFocus()
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = resetLabel, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
            if (availableWidth >= 820.dp * scale) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { amountField() }
                    Box(Modifier.width(132.dp)) { currencyPicker() }
                    Box(Modifier.weight(1f)) { convertedField() }
                    Box(Modifier.width(156.dp)) { rateField(Modifier) }
                    Box(Modifier.width(174.dp)) { rateInfo() }
                }
            } else if (!narrow) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { amountField() }
                        Box(Modifier.width(132.dp)) { currencyPicker() }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { convertedField() }
                        rateField(Modifier.width(156.dp))
                    }
                    rateInfo()
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (pairCurrency) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { amountField() }
                            Box(Modifier.width(84.dp * scale)) { currencyPicker() }
                        }
                    } else {
                        amountField()
                        currencyPicker()
                    }
                    convertedField()
                    if (availableWidth >= 400.dp * scale) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            rateField(Modifier.width(212.dp * scale))
                            Box(Modifier.weight(1f)) { rateInfo() }
                        }
                    } else {
                        rateField(Modifier)
                        rateInfo()
                    }
                }
            }
        }
    }
}

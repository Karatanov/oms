package oms.screens

import oms.components.PageArrow
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import oms.charts.BarData
import oms.charts.VerticalBarChart
import oms.charts.HorizontalBarChart
import oms.charts.BarChartOrientation
import oms.charts.ChartSortCriterion
import oms.charts.sortBarData
import oms.charts.sortChartCategories
import oms.data.ApiDashboardMetric
import oms.data.ApiMonthlyActPayment
import oms.data.ApiSubprojectFunding
import oms.data.ApiSubprojectPaymentProgress
import oms.data.ApiSubprojectProgress
import oms.localization.LocalizationManager
import oms.screens.dashboard.toMonthName
import oms.components.FilterDropdown
import oms.components.OmsTooltipBox
import oms.components.ChartSortControls
import oms.components.ChartPngExportButton
import oms.components.OmsChartHeader
import oms.components.formatGroupedNumber
import oms.components.localizedUkraineRegion
import oms.components.regionSortKey
import oms.components.canonicalUkraineRegion
import oms.components.buttonHandCursor
import kotlin.math.roundToLong

@Composable
fun FundingByOblastChart(items: List<ApiSubprojectFunding>, onOpenProjectsByRegion: (String) -> Unit = {}, orientation: BarChartOrientation = BarChartOrientation.Vertical) {
    var currency by remember { mutableStateOf(oms.data.WorkspaceBrand.defaultCurrency) }
    val fundingByRegion = items
        .groupBy { canonicalUkraineRegion(it.region) }
        .mapValues { (_, rows) -> rows.sumOf { if (currency == "EUR") it.amountEur else it.amountUah } }
    // The map is a comparison of approved funding, not an exchange-rate
    // heatmap.  Keep its intensity on the canonical UAH amount so changing
    // the displayed currency never changes the relative colour of regions.
    val intensityByRegion = items
        .groupBy { canonicalUkraineRegion(it.region) }
        .mapValues { (_, rows) -> rows.sumOf { it.amountUah } }
    UkraineFundingMapChart(
        amounts = fundingByRegion,
        intensityAmounts = intensityByRegion,
        currency = currency,
        onCurrencyChange = { currency = it },
        onOpenProjectsByRegion = onOpenProjectsByRegion
    )
}

@Composable
private fun UkraineFundingMapChart(
    amounts: Map<String, Double>,
    intensityAmounts: Map<String, Double>,
    currency: String,
    onCurrencyChange: (String) -> Unit,
    onOpenProjectsByRegion: (String) -> Unit
) {
    val maxAmount = intensityAmounts.values.maxOrNull()?.takeIf { it > 0.0 } ?: 1.0
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(8.dp)) {
            OmsChartHeader(LocalizationManager.t("approved_funding_by_oblast")) {
                oms.components.CurrencySelector(currency, onCurrencyChange)
            }
            Spacer(Modifier.height(2.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                UkraineFundingMap(
                    amounts = amounts,
                    intensityAmounts = intensityAmounts,
                    currency = currency,
                    maxAmount = maxAmount,
                    onOpenProjectsByRegion = onOpenProjectsByRegion
                )
            }
        }
    }
}

@Composable
@OptIn(ExperimentalComposeUiApi::class)
private fun UkraineFundingMap(
    amounts: Map<String, Double>,
    intensityAmounts: Map<String, Double>,
    currency: String,
    maxAmount: Double,
    onOpenProjectsByRegion: (String) -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    val emptyRegion = MaterialTheme.colorScheme.surfaceVariant
    val border = MaterialTheme.colorScheme.outlineVariant
    var hoveredRegion by remember { mutableStateOf<UkraineMapRegion?>(null) }
    var mapSize by remember { mutableStateOf(IntSize.Zero) }
    OmsTooltipBox(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(ukraineMapWidth / ukraineMapHeight)
            .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(12.dp))
            .padding(8.dp),
        enabled = hoveredRegion != null,
        // Polygon hit-testing changes inside one Canvas. The tooltip's parent
        // does not receive another Enter event when moving from empty map space
        // onto an oblast, so drive visibility from the hit-tested region itself.
        forceOpen = hoveredRegion != null,
        tooltip = {
            hoveredRegion?.let { region ->
                Column {
                    Text(localizedUkraineRegion(region.name), fontWeight = FontWeight.SemiBold)
                    Text("${formatFundingMapAmount(amounts[region.name] ?: 0.0)} $currency", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { mapSize = it }
                .onPointerEvent(PointerEventType.Move) { event ->
                    val position = event.changes.firstOrNull()?.position ?: return@onPointerEvent
                    if (mapSize.width == 0 || mapSize.height == 0) return@onPointerEvent
                    val point = UkraineMapPoint(
                        position.x / mapSize.width * ukraineMapWidth,
                        position.y / mapSize.height * ukraineMapHeight
                    )
                    hoveredRegion = ukraineFundingMapRegions.firstOrNull { it.contains(point) }
                }
                .onPointerEvent(PointerEventType.Exit) { hoveredRegion = null }
                // Use the canvas' press event directly. A parent tooltip also
                // observes pointer presses; a nested gesture detector can be
                // cancelled by that observer in Compose/Wasm and made the
                // funding map look clickable without navigating anywhere.
                .onPointerEvent(PointerEventType.Press) { event ->
                    val position = event.changes.firstOrNull()?.position ?: return@onPointerEvent
                    if (size.width == 0 || size.height == 0) return@onPointerEvent
                    val point = UkraineMapPoint(
                        position.x / size.width * ukraineMapWidth,
                        position.y / size.height * ukraineMapHeight
                    )
                    ukraineFundingMapRegions.firstOrNull { it.contains(point) }
                        ?.let { onOpenProjectsByRegion(it.name) }
                }
        ) {
            val scaleX = size.width / ukraineMapWidth
            val scaleY = size.height / ukraineMapHeight
            ukraineFundingMapRegions.forEach { region ->
                val intensityAmount = intensityAmounts[region.name] ?: 0.0
                val intensity = (intensityAmount / maxAmount).toFloat().coerceIn(0f, 1f)
                val isHovered = region == hoveredRegion
                val fill = when {
                    isHovered && intensityAmount <= 0.0 -> primary.copy(alpha = .30f)
                    isHovered -> primary.copy(alpha = (.32f + intensity * .68f).coerceAtMost(1f))
                    intensityAmount <= 0.0 -> emptyRegion
                    else -> primary.copy(alpha = .18f + intensity * .72f)
                }
                val path = Path()
                region.rings.forEach { ring ->
                    if (ring.size < 3) return@forEach
                    path.moveTo(ring.first().x * scaleX, ring.first().y * scaleY)
                    ring.drop(1).forEach { path.lineTo(it.x * scaleX, it.y * scaleY) }
                    path.close()
                }
                drawPath(path, fill)
                drawPath(
                    path,
                    if (isHovered) primary else border,
                    style = Stroke(width = if (isHovered) 2.5f else 1.25f)
                )
            }
        }
    }
}

/** Compact locale-neutral money formatter suitable for Canvas tooltips in JS/Wasm. */
private fun formatFundingMapAmount(value: Double): String {
    val cents = (value * 100).roundToLong()
    val sign = if (cents < 0) "-" else ""
    val absolute = if (cents < 0) -cents else cents
    val whole = absolute / 100
    val fraction = absolute % 100
    val grouped = whole.toString().reversed().chunked(3).joinToString(" ").reversed()
    return if (fraction == 0L) "$sign$grouped" else "$sign$grouped,${fraction.toString().padStart(2, '0').trimEnd('0')}"
}

@Composable
fun SubprojectEibPaymentChart(
    items: List<ApiSubprojectPaymentProgress>,
    onOpenFinancial: (String) -> Unit,
    orientation: BarChartOrientation = BarChartOrientation.Vertical
) {
    var regionFilter by remember(items) { mutableStateOf<String?>(null) }
    val regions = items.map { it.region }.filter(String::isNotBlank).map(::canonicalUkraineRegion).distinct().sortedBy(::regionSortKey)
    val data = items
        .asSequence()
        .filter { regionFilter == null || canonicalUkraineRegion(it.region) == regionFilter }
        // The all-regions view remains compact by omitting incomplete source
        // rows.  Once a region is selected, however, a subproject with a
        // valid eligible contract value and no payment is meaningful: it is
        // explicitly shown as 0%, rather than silently disappearing.
        .mapNotNull { item ->
            val paymentPct = item.paymentPct ?: item.eligibleContractValueUah
                ?.takeIf { regionFilter != null && it.isFinite() && it > 0.0 }
                ?.let { 0.0 }
            paymentPct?.let { item to it }
        }
        .sortedBy { it.first.code }
        .map { (item, paymentPct) ->
            BarData(
                label = item.code,
                value = paymentPct.toFloat(),
                id = item.projectUuid,
                tooltip = listOf(
                    "${LocalizationManager.t("payment_percentage_paid")}: ${item.paidAmountUah.paymentChartMoney()}",
                    "${LocalizationManager.t("payment_percentage_eligible")}: ${item.eligibleContractValueUah.paymentChartMoney()}"
                ).joinToString("\n"),
                formattedValue = paymentPercentageLabel(paymentPct)
            )
        }
        .toList()
    AnalyticsCard(
        titleKey = "subproject_eib_payment_percentage",
        hintKey = "subproject_eib_payment_percentage_hint",
        data = data,
        valueLabel = { paymentPercentageLabel(it.toDouble()) },
        onItemClick = { bar -> bar.id?.let(onOpenFinancial) },
        labelMaxLines = 2,
        headerContent = {
            FilterDropdown(
                label = LocalizationManager.t("region"),
                options = regions,
                selected = regionFilter,
                onSelect = { regionFilter = it },
                compact = true,
                itemLabel = ::localizedUkraineRegion
            )
        },
        orientation = orientation,
        sortEnabled = true,
        exportNote = regionFilter?.let {
            "${LocalizationManager.t("region")}: ${localizedUkraineRegion(it)}"
        }
    )
}

/** Physical completion reported by the monitoring register, weighted by each
 * signed works contract where a subproject contains several lots. */
@Composable
fun SubprojectCompletionChart(
    items: List<ApiSubprojectProgress>,
    orientation: BarChartOrientation = BarChartOrientation.Vertical
) {
    var regionFilter by remember(items) { mutableStateOf<String?>(null) }
    val regions = items.map { it.region }.filter(String::isNotBlank).map(::canonicalUkraineRegion).distinct().sortedBy(::regionSortKey)
    val selected = items.filter { regionFilter == null || canonicalUkraineRegion(it.region) == regionFilter }
    val series = physicalCompletionSeries(selected)
    val unavailable = series.unavailableProjects
    val excludedNote = LocalizationManager.t("physical_completion_incomplete")
        .replace("{count}", unavailable.toString()).replace("{codes}", series.excludedCodes.joinToString(", "))
        .takeIf { unavailable > 0 }
    val data = series.items.asSequence()
        .sortedBy { it.code }
        .map { item ->
            BarData(
                label = item.code,
                value = item.completionPct.toFloat(),
                id = item.projectUuid,
                tooltip = item.name,
                formattedValue = paymentPercentageLabel(item.completionPct)
            )
        }
        .toList()
    AnalyticsCard(
        titleKey = "subproject_completion",
        hintKey = "subproject_completion_hint",
        data = data,
        valueLabel = { paymentPercentageLabel(it.toDouble()) },
        labelMaxLines = 2,
        headerContent = {
            Column {
                FilterDropdown(
                    label = LocalizationManager.t("region"),
                    options = regions,
                    selected = regionFilter,
                    onSelect = { regionFilter = it },
                    compact = true,
                    itemLabel = ::localizedUkraineRegion
                )
            }
        },
        orientation = orientation,
        sortEnabled = true,
        exportNote = listOfNotNull(
            regionFilter?.let { "${LocalizationManager.t("region")}: ${localizedUkraineRegion(it)}" },
            excludedNote
        ).joinToString("\n").takeIf { it.isNotBlank() }
    )
}

/** Retain small non-zero payment values and do not clamp source anomalies above 100%. */
private fun paymentPercentageLabel(value: Double): String {
    val tenths = (value * 10).roundToLong()
    return if (tenths % 10L == 0L) "${tenths / 10}%" else "${tenths / 10}.${tenths % 10}%"
}

private fun Double?.paymentChartMoney(): String = this?.takeIf(Double::isFinite)?.let {
    "${formatGroupedNumber(it.roundToLong())} ${LocalizationManager.currencyLabel("UAH")}"
} ?: "—"

private data class AnalyticsListRow(
    val label: String,
    val value: String,
    val supporting: String? = null,
    val progress: Float? = null,
    val onClick: (() -> Unit)? = null
)

@Composable
private fun AnalyticsListCard(
    titleKey: String,
    rows: List<AnalyticsListRow>,
    compact: Boolean = false,
    sortControls: (@Composable () -> Unit)? = null
) {
    var page by remember(rows) { mutableStateOf(0) }
    val pageSize = 6
    val pageCount = ((rows.size + pageSize - 1) / pageSize).coerceAtLeast(1)
    if (page >= pageCount) page = pageCount - 1
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(8.dp)) {
            OmsChartHeader(LocalizationManager.t(titleKey)) {
                sortControls?.invoke()
            }
            Spacer(Modifier.height(4.dp))
            if (rows.isEmpty()) Text(LocalizationManager.t("no_chart_data"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            rows.drop(page * pageSize).take(pageSize).forEach { row ->
                val clickModifier = row.onClick?.let {
                    Modifier.clickable(onClick = it).pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true)
                } ?: Modifier
                Column(clickModifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(row.label, Modifier.weight(1f), maxLines = 2, style = MaterialTheme.typography.bodyMedium)
                        Text(row.value, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                    }
                    row.supporting?.takeIf(String::isNotBlank)?.let { supporting ->
                        oms.components.OmsTooltipBox(tooltip = { Text(supporting) }) {
                            Text(supporting, maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    row.progress?.let { LinearProgressIndicator(progress = { it.coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(top = 4.dp)) }
                }
                HorizontalDivider()
            }
            if (pageCount > 1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                PageArrow(forward = false, enabled = page > 0) { page = (page - 1).coerceAtLeast(0) }
                Text("${page + 1} / $pageCount", style = MaterialTheme.typography.labelMedium)
                PageArrow(forward = true, enabled = page < pageCount - 1) { page = (page + 1).coerceAtMost(pageCount - 1) }
            }
        }
    }
}

@Composable
fun MetricsChart(
    titleKey: String,
    hintKey: String? = null,
    metrics: List<ApiDashboardMetric>,
    centerYearLabels: Boolean = false,
    compact: Boolean = false,
    onItemClick: ((String) -> Unit)? = null,
    showScrollControls: Boolean = true,
    orientation: BarChartOrientation = BarChartOrientation.Vertical,
    expanded: Boolean = true,
    onExpandedChange: ((Boolean) -> Unit)? = null
) {
    val sortedMetrics = if (!oms.data.WorkspaceBrand.legacySources && titleKey.startsWith("signed_contract")) metrics else metrics.sortedBy { it.label }
    val data = sortedMetrics.mapIndexed { index, metric ->
        val isMonth = metric.label.matches(Regex("\\d{4}-\\d{2}"))
        val displayLabel = if (titleKey.contains("procurement_status")) {
            LocalizationManager.procurementStatus(metric.label)
        } else if (titleKey.contains("signed_contract")) {
            LocalizationManager.t(metric.label)
        } else metric.label
        BarData(
            label = if (centerYearLabels && isMonth) displayLabel.toMonthName() else displayLabel.toChartMonth(),
            value = metric.value.toFloat(),
            formattedValue = formatGroupedNumber(metric.value),
            tooltip = metric.subprojectCodes.takeIf { it.isNotEmpty() }?.let {
                "${LocalizationManager.t("subprojects")}:\n${procurementChartCodeLines(it)}"
            },
            color = when {
                titleKey.contains("procurement_status") -> oms.theme.procurementStatusColor(metric.label)
                titleKey.contains("signed_contract") -> oms.theme.paymentPurposeColor(metric.label)
                else -> null
            },
            id = metric.label,
            groupLabel = if (centerYearLabels && isMonth) metric.label.take(4) else null
        )
    }
    AnalyticsCard(
        titleKey,
        hintKey,
        data,
        compact = compact,
        showScrollControls = showScrollControls,
        onItemClick = onItemClick?.let { handler -> { bar -> bar.id?.let(handler) } },
        orientation = orientation,
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        // Month-keyed metrics are chronological and must never be reordered.
        sortEnabled = metrics.any() && metrics.none { it.label.matches(Regex("\\d{4}-\\d{2}")) }
    )
}

@Composable
fun MetricsListChart(titleKey: String, metrics: List<ApiDashboardMetric>, compact: Boolean = false, onItemClick: ((String) -> Unit)? = null) {
    var criterion by remember { mutableStateOf<ChartSortCriterion?>(null) }
    var ascending by remember { mutableStateOf(true) }
    val displayMetrics = criterion?.let { activeCriterion ->
        sortChartCategories(
            metrics,
            activeCriterion,
            ascending,
            labelOf = { LocalizationManager.procurementStatus(it.label) },
            valueOf = { it.value.toDouble() }
        )
    } ?: metrics
    AnalyticsListCard(
        titleKey,
        displayMetrics.map { metric -> AnalyticsListRow(LocalizationManager.procurementStatus(metric.label), metric.value.toString(),
            supporting = metric.subprojectCodes.takeIf { it.isNotEmpty() }?.let(::procurementChartCodeLines),
            onClick = onItemClick?.let { handler -> { handler(metric.label) } }) },
        compact = compact,
        sortControls = {
            ChartSortControls(criterion, ascending, { criterion = it }, { ascending = !ascending })
        }
    )
}

@Composable
fun MonthlyAmountsChart(
    titleKey: String,
    hintKey: String? = null,
    payments: List<ApiMonthlyActPayment>,
    tooltipByMonth: Map<String, String> = emptyMap(),
    expanded: Boolean = true,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    orientation: BarChartOrientation = BarChartOrientation.Vertical
) {
    var currency by remember { mutableStateOf(oms.data.WorkspaceBrand.defaultCurrency) }
    val projection = projectMonthlyAmounts(payments, currency)
    MonthlyMoneyChart(
        titleKey = titleKey,
        hintKey = hintKey,
        payments = projection.payments,
        currency = currency,
        tooltipByMonth = tooltipByMonth,
        currencySelector = { oms.components.CurrencySelector(currency) { currency = it } },
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        orientation = orientation,
        emptyContent = {
            if (projection.unavailableMonths > 0) MonthlyAmountsUnavailable(projection.unavailableMonths, currency)
            else Text(LocalizationManager.t("no_chart_data"))
        }
    )
}

@Composable
internal fun MonthlyAmountsUnavailable(months: Int, currency: String, onRetry: (() -> Unit)? = null) {
    oms.components.ChartContentState(
        LocalizationManager.t("monthly_amounts_incomplete")
            .replace("{count}", months.toString())
            .replace("{currency}", LocalizationManager.currencyLabel(currency)),
        onRetry = onRetry
    )
}

data class MonthlyMoneyAmount(val month: String, val amountCents: Long)

@Composable
fun MonthlyMoneyChart(
    titleKey: String,
    hintKey: String?,
    payments: List<MonthlyMoneyAmount>,
    currency: String,
    titleSuffix: String? = null,
    tooltipByMonth: Map<String, String> = emptyMap(),
    currencySelector: (@Composable () -> Unit)? = null,
    expanded: Boolean = true,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    onMonthClick: (String) -> Unit = {},
    orientation: BarChartOrientation = BarChartOrientation.Vertical,
    emptyContent: (@Composable () -> Unit)? = null
) {
    val data = payments.sortedBy { it.month }.map {
        BarData(
            label = it.month.toMonthName(),
            value = it.amountCents.toFloat(),
            id = it.month,
            groupLabel = it.month.take(4),
            tooltip = tooltipByMonth[it.month],
            formattedValue = formatChartAmount(it.amountCents / 100.0, currency),
            color = when (titleKey) {
                "monthly_project_payments" -> oms.theme.paymentPurposeColor("works")
                "monthly_technical_supervision_payments" -> oms.theme.paymentPurposeColor("technical_supervision")
                "monthly_engineer_consultant_payments" -> oms.theme.paymentPurposeColor("engineer_consultant")
                "monthly_equipment_payments" -> oms.theme.paymentPurposeColor("equipment")
                else -> oms.theme.OmsColors.Information
            }
        )
    }
    AnalyticsCard(
        titleKey, hintKey, data, { formatChartAmount(it / 100.0, currency) }, labelMaxLines = 1,
        headerContent = currencySelector, expanded = expanded, onExpandedChange = onExpandedChange,
        currency = currency,
        titleSuffix = titleSuffix,
        onItemClick = { bar -> bar.id?.let(onMonthClick) }, orientation = orientation,
        emptyContent = emptyContent
    )
}

@Composable
private fun AnalyticsCard(
    titleKey: String,
    hintKey: String?,
    data: List<BarData>,
    valueLabel: (Float) -> String = { it.toInt().toString() },
    onItemClick: ((BarData) -> Unit)? = null,
    compact: Boolean = false,
    labelMaxLines: Int = 2,
    filterContent: (@Composable () -> Unit)? = null,
    showScrollControls: Boolean = true,
    expanded: Boolean = true,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    orientation: BarChartOrientation = BarChartOrientation.Vertical,
    sortEnabled: Boolean = false,
    currency: String? = null,
    titleSuffix: String? = null,
    emptyContent: (@Composable () -> Unit)? = null,
    exportNote: String? = null,
    headerContent: (@Composable () -> Unit)? = null
) {
    var sortCriterion by remember { mutableStateOf<ChartSortCriterion?>(null) }
    var sortAscending by remember { mutableStateOf(true) }
    val displayData = sortCriterion?.let { sortBarData(data, it, sortAscending) } ?: data
    // Let the plot determine card height; fixed minima left blank space below
    // short series and continued reserving space after descriptions were removed.
    val cardModifier = Modifier.fillMaxWidth()
    Card(cardModifier, shape = RoundedCornerShape(12.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(8.dp)) {
            val title = listOfNotNull(LocalizationManager.t(titleKey), titleSuffix).joinToString(" — ")
            OmsChartHeader(title) {
                if (expanded) headerContent?.invoke()
                if (sortEnabled) ChartSortControls(
                    criterion = sortCriterion,
                    ascending = sortAscending,
                    onCriterionChange = { sortCriterion = it },
                    onDirectionToggle = { sortAscending = !sortAscending }
                )
                if (displayData.isNotEmpty()) ChartPngExportButton(
                    title = title,
                    filenameStem = titleKey,
                    data = displayData,
                    orientation = orientation,
                    showDataLabels = true,
                    valueLabel = valueLabel,
                    subtitle = listOfNotNull(hintKey?.let(LocalizationManager::t), exportNote)
                        .joinToString("\n").takeIf(String::isNotBlank),
                    currency = currency
                )
                onExpandedChange?.let { onToggle ->
                    IconButton(onClick = { onToggle(!expanded) }, modifier = Modifier.size(24.dp).buttonHandCursor()) {
                        Icon(
                            if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = LocalizationManager.t(if (expanded) "collapse" else "expand"),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            if (expanded) {
                filterContent?.let { content ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { content() }
                }
                Spacer(Modifier.height(if (compact) 2.dp else 4.dp))
                if (displayData.isEmpty()) {
                    if (emptyContent != null) emptyContent()
                    else Text(LocalizationManager.t("no_chart_data"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else if (orientation == BarChartOrientation.Vertical) VerticalBarChart(displayData, MaterialTheme.colorScheme.primary, labelMaxLines = labelMaxLines, maxVisibleItems = 6, valueLabel = valueLabel, onItemClick = onItemClick, showScrollControls = showScrollControls)
                else HorizontalBarChart(displayData, MaterialTheme.colorScheme.primary, valueLabel = valueLabel, onItemClick = onItemClick)
            }
        }
    }
}

private fun String.toChartMonth(): String = if (matches(Regex("\\d{4}-\\d{2}"))) "${toMonthName()} ${take(4)}" else this
// Inline (?i) flags are not supported by the JavaScript RegExp engine.
internal fun String.toRegionChartLabel(): String =
    replace(Regex("\\s+(область|oblast|region)$", RegexOption.IGNORE_CASE), "").trim()
private fun formatChartAmount(value: Double, currency: String): String {
    // Charts communicate a trend; whole units are clearer. Exact cents stay
    // available in the register and in tooltips sourced from that register.
    return groupedNumber(value.roundToLong())
}

private fun groupedNumber(value: Long): String = formatGroupedNumber(value)
private fun euro(cents: Long): String = "€ " + formatGroupedNumber(cents / 100) + "." + (cents % 100).toString().padStart(2, '0')

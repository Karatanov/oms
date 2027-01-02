package oms.screens

import androidx.compose.foundation.clickable
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics

import oms.components.rememberTablePageSize
import oms.components.rememberTableSetting
import oms.urp3.paymentSubprojectKey

import oms.data.WorkspaceBrand
import oms.components.PageArrow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import oms.model.localizedName
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import oms.data.ApiFinancialRecord
import oms.data.ApiFinancialProgress
import oms.data.ApiFinancialProgressItem
import oms.data.ApiPaymentMonitoring
import oms.data.ApiPaymentMonitoringItem
import oms.data.ApiPaymentMonitoringTransaction
import oms.data.ApiPaymentMonitoringRefresh
import oms.data.displayAmountCents
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import oms.data.OmsApiClient
import oms.data.ProjectRepository
import oms.components.SortableTableHeader
import oms.components.TableActionIconButton
import oms.components.ExpandableTableText
import oms.localization.LocalizationManager
import oms.components.OmsDateField
import oms.components.toOmsDate
import oms.components.InlineOptionPicker
import oms.components.FilterDropdown
import oms.components.canonicalUkraineRegion
import oms.components.localizedUkraineRegion
import oms.components.regionSortKey
import oms.components.sectorLabel
import oms.components.SearchableOptionPicker
import oms.components.currentIsoDate
import oms.components.safeTextInput
import oms.components.WasmSafeOverlay
import oms.screens.dashboard.toMonthName
import kotlin.js.JsName
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString

@JsName("openFinancialImport")
external fun openFinancialImport(projectUuid: String, onComplete: (String) -> Unit)

@JsName("openPaymentMonitoringWorkbookUpload")
external fun openPaymentMonitoringWorkbookUpload(onComplete: (String, String) -> Unit)

@JsName("openGooglePaymentMonitoringRefresh")
external fun openGooglePaymentMonitoringRefresh(onComplete: (String, String) -> Unit)

@JsName("downloadFinancialExport")
external fun downloadFinancialExport(projectUuid: String)

private data class ProjectActRow(
    val projectUuid: String,
    val subprojectUuid: String?,
    val subprojectName: String,
    val subprojectCode: String?,
    val subprojectPartName: String?,
    val trancheNumber: Int,
    val region: String,
    val act: ApiFinancialRecord
)

private val ledgerAmountWidth = 176.dp
private val ledgerActionsWidth = 96.dp
private fun ledgerWidth(showActions: Boolean) = 1220.dp + ledgerAmountWidth +
    (if (WorkspaceBrand.legacySources) 95.dp else 0.dp) +
    (if (showActions) ledgerActionsWidth else 0.dp)

private enum class FinancialSort { Type, Purpose, Tranche, Subproject, SubprojectCode, SubprojectPart, ActDate, Amount, Description }
private enum class PaymentMonitoringSort(val labelKey: String) {
    Code("subproject_code"),
    Total("payment_monitoring_total_cost"),
    Eib("payment_monitoring_eib_cost"),
    Local("payment_monitoring_local_cost"),
    PaidAndInProgress("payment_monitoring_paid_progress"),
    Paid("payment_monitoring_paid"),
    Remaining("remaining"),
    PlannedShare("payment_monitoring_eib_planned"),
    FactualShare("payment_monitoring_eib_factual"),
    Compliance("payment_monitoring_eib_compliance")
}
private enum class PaymentMonitoringTransactionSort { Date, Code, Tranche, Uah, Eur }

@Composable
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
fun FinancialScreen(
    canAccessFinancials: Boolean = true,
    canManageFinancials: Boolean = true,
    canUpdatePaymentMonitoring: Boolean = false,
    requestedSubprojectUuid: String? = null,
    requestedRegion: String? = null,
    requestedMonth: String? = null,
    requestedTranche: Int? = null,
    onRequestedSubprojectFilterConsumed: () -> Unit = {},
    onRequestedRegionFilterConsumed: () -> Unit = {},
    onRequestedMonthFilterConsumed: () -> Unit = {}
) {
    if (!canAccessFinancials) {
        FinancialAccessDenied()
        return
    }

    val useLedger = !WorkspaceBrand.legacySources
    var acts by remember { mutableStateOf<List<ProjectActRow>>(emptyList()) }
    var paymentMonitoring by remember { mutableStateOf<ApiPaymentMonitoring?>(null) }
    var paymentMonitoringLoading by remember { mutableStateOf(!useLedger) }
    var paymentMonitoringLoadFailed by remember { mutableStateOf(false) }
    var paymentMonitoringMessage by remember { mutableStateOf<String?>(null) }
    var paymentMonitoringMessageIsError by remember { mutableStateOf(false) }
    var displayCurrency by rememberTableSetting(if (useLedger) "financial.ledger.currency" else "financial.currency", WorkspaceBrand.defaultCurrency) { it.also { currency -> require(currency in listOf("EUR", "UAH")) } }
    var displayRates by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
    var loadingRates by remember { mutableStateOf(false) }
    var rateRetry by remember { mutableStateOf(0) }
    LaunchedEffect(acts, displayCurrency, rateRetry) {
        val dates = acts.filter { row ->
            val currencies = if (useLedger) listOf("EUR", "UAH") else listOf(displayCurrency)
            currencies.any { row.act.displayAmountCents(it, displayRates[row.act.recordDate]) == null }
        }
            .map { it.act.recordDate }.distinct()
        loadingRates = dates.isNotEmpty()
        try {
            val gate = Semaphore(4)
            val fetched = coroutineScope {
                dates.map { date -> async {
                    gate.withPermit {
                        try { date to OmsApiClient.projectExchangeRate(date).uahPerEur.toDouble() }
                        catch (failure: Exception) {
                            if (failure is kotlinx.coroutines.CancellationException) throw failure
                            null
                        }
                    }
                } }.awaitAll().filterNotNull().toMap()
            }
            displayRates = displayRates + fetched
        } finally { loadingRates = false }
    }
    fun displayCents(record: ApiFinancialRecord) = record.displayAmountCents(displayCurrency, displayRates[record.recordDate])
    val missingConversions = acts.count { displayCents(it.act) == null }
    var recordTypeFilter by rememberTableSetting<String?>("financial.scope.type", null) { it.takeIf(String::isNotEmpty) }
    var paymentPurposeFilter by rememberTableSetting<String?>("financial.scope.purpose", null) { it.takeIf(String::isNotEmpty) }
    var trancheFilter by rememberTableSetting<Int?>("financial.scope.tranche", null) { it.toIntOrNull() }
    var subprojectFilter by rememberTableSetting<String?>("financial.scope.subproject", null) { it.takeIf(String::isNotEmpty) }
    var regionFilter by rememberTableSetting<String?>("financial.scope.region", null) { it.takeIf(String::isNotEmpty) }
    var chartMonthFilter by rememberTableSetting<String?>("financial.scope.month", null) { it.takeIf(String::isNotEmpty) }
    var yearFilter by rememberTableSetting<Int?>("financial.scope.year", null) { it.toIntOrNull() }
    var sort by remember { mutableStateOf(FinancialSort.ActDate) }
    var ascending by remember { mutableStateOf(false) }
    var reloadKey by remember { mutableStateOf(0) }
    var financialProgressRetry by remember { mutableStateOf(0) }
    // Bind values and their load state to the exact query. Never show a previous
    // region's totals under the newly selected scope's caption, even for a frame.
    var financialProgress by remember(reloadKey, financialProgressRetry, regionFilter, trancheFilter, subprojectFilter, yearFilter) {
        mutableStateOf<ApiFinancialProgress?>(null)
    }
    var financialProgressLoading by remember(reloadKey, financialProgressRetry, regionFilter, trancheFilter, subprojectFilter, yearFilter) { mutableStateOf(true) }
    var financialProgressLoadFailed by remember(reloadKey, financialProgressRetry, regionFilter, trancheFilter, subprojectFilter, yearFilter) { mutableStateOf(false) }
    var paymentMonitoringRefreshConfirmationOpen by remember { mutableStateOf(false) }
    var paymentMonitoringRefreshJob by remember { mutableStateOf<ApiPaymentMonitoringRefresh?>(null) }
    var paymentMonitoringRefreshElapsedSeconds by remember { mutableStateOf(0) }
    var editAct by remember { mutableStateOf<ProjectActRow?>(null) }
    var addAct by remember { mutableStateOf(false) }
    var showTransferDialog by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var loadFailed by remember { mutableStateOf(false) }
    var legacyLoading by remember { mutableStateOf(false) }
    var legacyLoadFailed by remember { mutableStateOf(false) }
    oms.navigation.ReportRouteReadiness(loading, loadFailed)
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var pageSize by rememberTablePageSize("financial")
    var currentPage by remember { mutableStateOf(0) }
    var referenceQuery by remember { mutableStateOf("") }
    var selectedPaymentCode by rememberTableSetting("financial.monitoring.exactCode", "") { it }
    var monitoringCodeQuery by rememberTableSetting("financial.monitoring.search", "") { it }
    val exactPaymentSearch = selectedPaymentCode.isNotBlank() && selectedPaymentCode == monitoringCodeQuery
    var filterResetRevision by remember { mutableStateOf(0) }
    val resetAllFilters: () -> Unit = {
        referenceQuery = ""
        recordTypeFilter = null
        paymentPurposeFilter = null
        trancheFilter = null
        subprojectFilter = null
        regionFilter = null
        chartMonthFilter = null
        yearFilter = null
        selectedPaymentCode = ""
        monitoringCodeQuery = ""
        currentPage = 0
        filterResetRevision++
    }
    var tableTopInRootPx by remember { mutableStateOf(0f) }
    var registerRequest by remember { mutableStateOf(0) }
    var paymentMonitoringTopInRootPx by remember { mutableStateOf(0f) }
    val deletion = oms.components.LocalDeleteConfirmation.current
    val scope = rememberCoroutineScope()
    val pageScrollState = rememberScrollState()
    val tableTopPaddingPx = with(LocalDensity.current) { 24.dp.toPx() }

    LaunchedEffect(paymentMonitoringRefreshJob?.id) {
        val id = paymentMonitoringRefreshJob?.id ?: return@LaunchedEffect
        val startedAt = kotlin.time.TimeSource.Monotonic.markNow()
        paymentMonitoringRefreshElapsedSeconds = 0
        while (paymentMonitoringRefreshJob?.status in setOf("RUNNING", "CANCELLING")) {
            delay(400)
            paymentMonitoringRefreshElapsedSeconds = startedAt.elapsedNow().inWholeSeconds.toInt()
            runCatching { OmsApiClient.paymentMonitoringRefresh(id) }
                .onSuccess { updated ->
                    paymentMonitoringRefreshJob = updated
                    when (updated.status) {
                        "COMPLETED" -> {
                            ProjectRepository.invalidate()
                            paymentMonitoringMessage = LocalizationManager.t("payment_monitoring_imported")
                            paymentMonitoringMessageIsError = false
                            reloadKey++
                        }
                        "FAILED" -> {
                            paymentMonitoringMessage = LocalizationManager.t("error_payment_monitoring_import")
                                .replace("{message}", updated.error.orEmpty())
                            paymentMonitoringMessageIsError = true
                        }
                        "CANCELLED" -> {
                            paymentMonitoringMessage = LocalizationManager.t("payment_monitoring_refresh_cancelled")
                            paymentMonitoringMessageIsError = false
                        }
                    }
                }
                .onFailure { failure ->
                    paymentMonitoringRefreshJob = paymentMonitoringRefreshJob?.copy(status = "FAILED", error = failure.message)
                    paymentMonitoringMessage = LocalizationManager.t("error_payment_monitoring_import")
                        .replace("{message}", failure.message.orEmpty())
                    paymentMonitoringMessageIsError = true
                }
        }
    }

    LaunchedEffect(requestedSubprojectUuid, requestedRegion, requestedMonth, requestedTranche) {
        val next = financialNavigationScope(PaymentMonitoringScope(trancheFilter, subprojectFilter, regionFilter, yearFilter, chartMonthFilter, paymentPurposeFilter),
            requestedSubprojectUuid, requestedRegion, requestedMonth, requestedTranche)
        trancheFilter = next.tranche; subprojectFilter = next.subproject; regionFilter = next.region
        yearFilter = next.year; chartMonthFilter = next.month; paymentPurposeFilter = next.purpose
        if (requestedSubprojectUuid != null) onRequestedSubprojectFilterConsumed()
        if (requestedRegion != null) onRequestedRegionFilterConsumed()
        if (requestedMonth != null) onRequestedMonthFilterConsumed()
    }

    LaunchedEffect(reloadKey) {
        loading = true; loadFailed = false
        try {
            // The source is keyed by subproject code. Resolve this context
            // independently of the hidden legacy ledger and its exchange rates.
            ProjectRepository.refresh(force = useLedger && reloadKey > 0)
            check(ProjectRepository.errorMessage == null) { "Could not load project context" }
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            loadFailed = true
        } finally { loading = false }
    }
    // These filters intentionally scope both the register and financial
    // charts. Otherwise a user could select a tranche or subproject and still
    // see a progress denominator from every subproject in the programme.
    LaunchedEffect(reloadKey, financialProgressRetry, regionFilter, trancheFilter, subprojectFilter, yearFilter) {
        try {
            loadFinancialProgressSnapshot {
                OmsApiClient.financialProgress(regionFilter, trancheFilter, subprojectFilter, yearFilter)
            }.onSuccess { financialProgress = it }
                .onFailure { financialProgressLoadFailed = true }
        } finally {
            financialProgressLoading = false
        }
    }
    // Resolve the approved source independently without blocking navigation.
    // Retain the previous snapshot during a refresh, but report load failures.
    LaunchedEffect(reloadKey) {
        if (useLedger) return@LaunchedEffect
        paymentMonitoringLoading = true
        paymentMonitoringLoadFailed = false
        try {
            paymentMonitoring = OmsApiClient.paymentMonitoring()
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            paymentMonitoringLoadFailed = true
        } finally {
            paymentMonitoringLoading = false
        }
    }
    LaunchedEffect(reloadKey, paymentMonitoringLoading, paymentMonitoring != null, loading, loadFailed) {
        legacyLoading = false
        legacyLoadFailed = false
        if (!shouldLoadLegacyFinancialRecords(paymentMonitoring != null, paymentMonitoringLoading, !loading && !loadFailed)) {
            acts = emptyList()
            return@LaunchedEffect
        }
        legacyLoading = true
        try {
            acts = loadFinancialRows()
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            legacyLoadFailed = true
        } finally {
            legacyLoading = false
        }
    }

    val regionScopedActs = acts.filter { regionFilter == null || it.region == regionFilter }
    val subprojectsByCode = remember(ProjectRepository.projects) {
        ProjectRepository.projects.filter { it.projectType == "subproject" }
            .associateBy { it.siteNumber.trim().uppercase() }
    }
    val subprojectsByUuid = remember(subprojectsByCode) { subprojectsByCode.values.associateBy { it.id } }
    val workbookChartRows = remember(paymentMonitoring?.transactions, subprojectsByCode) {
        paymentMonitoring?.transactions.orEmpty().mapNotNull { transaction ->
            val subprojectCode = paymentSubprojectKey(transaction.code)
            val project = subprojectsByCode[subprojectCode.uppercase()] ?: return@mapNotNull null
            ProjectActRow(
                projectUuid = project.id,
                subprojectUuid = project.id,
                subprojectName = project.name,
                subprojectCode = project.siteNumber,
                subprojectPartName = null,
                trancheNumber = project.trancheNumber,
                region = canonicalUkraineRegion(project.region),
                act = approvedPaymentChartRecord(transaction)
            )
        }
    }
    val projectOrder = rememberFinancialTextOrder(ascending = true)
    val subprojectFilterOptions = remember(subprojectsByCode, projectOrder) {
        subprojectsByCode.values.filter { it.siteNumber.isNotBlank() }
            .map { it.id to it.siteNumber }.sortedWith(compareBy(projectOrder) { it.second })
    }
    val regionFilterOptions = acts.map { it.region }.filter(String::isNotBlank).distinct().sortedBy(::regionSortKey)
    val yearFilterOptions = acts.map { (it.act.paymentDate ?: it.act.recordDate).take(4).toIntOrNull() }
        .filterNotNull().distinct().sortedDescending()
    // A region deep link is context, not merely a hidden table filter. Keep it
    // visible in the page title and every financial chart caption.
    val selectedRegionLabel = regionFilter?.let(::localizedUkraineRegion)
    val selectedChartScopeLabel = buildList {
        selectedRegionLabel?.let(::add)
        trancheFilter?.let { add("${LocalizationManager.t("tranche")} ${it.financialTrancheCode()}") }
        yearFilter?.let { add(it.toString()) }
        subprojectFilter?.let { selected ->
            subprojectFilterOptions.firstOrNull { it.first == selected }?.second?.let(::add)
        }
    }.joinToString(" · ").ifBlank { null }
    val selectedSubprojectCode = subprojectFilter?.let { selected ->
        subprojectFilterOptions.firstOrNull { it.first == selected }?.second
    }
    val selectedMonthLabel = chartMonthFilter?.let { "${it.toMonthName()} ${it.take(4)}" }
    val selectedPaymentScopeLabel = listOfNotNull(selectedChartScopeLabel, selectedMonthLabel).joinToString(" · ").ifBlank { null }
    val ledgerTextOrder = rememberFinancialTextOrder(ascending)
    val filteredLedger = acts.filter {
        (recordTypeFilter == null || it.act.recordType == recordTypeFilter) &&
            (paymentPurposeFilter == null || it.act.paymentPurpose == paymentPurposeFilter) &&
            (trancheFilter == null || it.trancheNumber.isFinancialTranche(trancheFilter!!)) &&
            (subprojectFilter == null || it.subprojectUuid == subprojectFilter) &&
            (regionFilter == null || it.region == regionFilter) &&
            (chartMonthFilter == null || (it.act.paymentDate ?: it.act.recordDate).take(7) == chartMonthFilter) &&
            (yearFilter == null || (it.act.paymentDate ?: it.act.recordDate).take(4).toIntOrNull() == yearFilter)
    }
    // Calculate currency conversions and translated labels only once per row.
    fun <T> orderedLedger(order: Comparator<T>, key: (ProjectActRow) -> T): List<ProjectActRow> =
        filteredLedger.map { it to key(it) }
            .sortedWith(compareBy(order) { it.second })
            .map { it.first }
    fun byLabel(key: (ProjectActRow) -> String?) =
        orderedLedger(ledgerTextOrder) { key(it).orEmpty() }
    val ledgerRows = when (sort) {
        FinancialSort.Type -> byLabel { LocalizationManager.t("record_type_${it.act.recordType}") }
        FinancialSort.Purpose -> byLabel { paymentPurposeLabel(it.act.recordType, it.act.paymentPurpose) }
        FinancialSort.Tranche -> byLabel { it.trancheNumber.financialTrancheCode() }
        FinancialSort.Subproject -> byLabel { it.subprojectName }
        FinancialSort.SubprojectCode -> byLabel { it.subprojectCode }
        FinancialSort.SubprojectPart -> byLabel { it.subprojectPartName }
        FinancialSort.ActDate -> byLabel { it.act.recordDate }
        FinancialSort.Amount -> orderedLedger(
            nullsLast(if (ascending) naturalOrder<Long>() else reverseOrder<Long>())
        ) { displayCents(it.act) }
        FinancialSort.Description -> byLabel { it.act.description ?: it.act.milestone }
    }
    val referenceTerm = referenceQuery.trim().removePrefix("№").trim()
    val referenceKey = oms.urp3.financialReferenceKey(referenceTerm)
    val visibleActs = if (referenceKey.isEmpty()) ledgerRows else ledgerRows.filter {
        oms.urp3.financialReferenceKey(it.act.referenceNumber).contains(referenceKey, ignoreCase = true)
    }
    val exactReferenceCount = if (referenceKey.isEmpty()) 0 else visibleActs.count {
        oms.urp3.financialReferenceKey(it.act.referenceNumber).equals(referenceKey, ignoreCase = true)
    }
    val pageCount = if (visibleActs.isEmpty() || pageSize == Int.MAX_VALUE) 1
    else (visibleActs.size + pageSize - 1) / pageSize
    // Filters change the data set just like on the Subprojects screen: start
    // from page one so the pagination status always describes visible rows.
    LaunchedEffect(recordTypeFilter, paymentPurposeFilter, trancheFilter, subprojectFilter, regionFilter, chartMonthFilter, yearFilter) {
        currentPage = 0
    }
    LaunchedEffect(visibleActs.size, pageSize) { currentPage = currentPage.coerceIn(0, pageCount - 1) }
    val pageRows = if (pageSize == Int.MAX_VALUE) visibleActs else visibleActs.drop(currentPage * pageSize).take(pageSize)
    val ledgerFilters = buildList<Triple<String, String, () -> Unit>> {
        fun filter(key: String, value: String, remove: () -> Unit) {
            add(Triple(LocalizationManager.t(key), value, remove))
        }
        recordTypeFilter?.let { filter("type", LocalizationManager.t("record_type_$it")) { recordTypeFilter = null } }
        paymentPurposeFilter?.let { filter("payment_purpose", LocalizationManager.t("payment_purpose_$it")) { paymentPurposeFilter = null } }
        trancheFilter?.let { filter("tranche", it.financialTrancheCode()) { trancheFilter = null } }
        subprojectFilter?.let { selected ->
            subprojectFilterOptions.firstOrNull { it.first == selected }?.second?.let {
                filter("subproject_code", it) { subprojectFilter = null }
            }
        }
        regionFilter?.let { filter("region", localizedUkraineRegion(it)) { regionFilter = null } }
        chartMonthFilter?.let { filter("date", "${it.toMonthName()} ${it.take(4)}") { chartMonthFilter = null } }
        yearFilter?.let { filter("date", it.toString()) { yearFilter = null } }
    }
    val financialPdfFilterSummary = buildList {
        if (referenceKey.isNotEmpty()) add("${LocalizationManager.t("reference_number")}: $referenceTerm")
        ledgerFilters.forEach { (label, value, _) -> add("$label: $value") }
    }.joinToString(" · ")
    val emptyRecordsMessage = when (recordTypeFilter) {
        "invoice" -> "no_invoices"
        "act" -> "no_acts"
        "payment" -> "no_payments"
        "advance" -> "no_advances"
        else -> "no_financial_records"
    }
    fun selectSort(column: FinancialSort) {
        if (sort == column) ascending = !ascending else { sort = column; ascending = true }
        currentPage = 0
    }
    fun selectRecordType(type: String?) {
        recordTypeFilter = type
        scope.launch {
            delay(16)
            val target = (pageScrollState.value + tableTopInRootPx - tableTopPaddingPx)
                .roundToInt()
                .coerceIn(0, pageScrollState.maxValue)
            pageScrollState.animateScrollTo(target)
        }
    }
    fun selectChartMonth(month: String, purpose: String) {
        chartMonthFilter = month
        paymentPurposeFilter = purpose
        registerRequest++
    }
    LaunchedEffect(registerRequest) {
        if (registerRequest > 0) {
            withFrameNanos { }
            withFrameNanos { }
            // Monthly source charts belong to the read-only payment-monitoring
            // source, not to the retired editable financial-record registry.
            val tableTop = if (useLedger) tableTopInRootPx else paymentMonitoringTopInRootPx
            val target = (pageScrollState.value + tableTop - tableTopPaddingPx)
                .roundToInt()
                .coerceIn(0, pageScrollState.maxValue)
            pageScrollState.animateScrollTo(target)
        }
    }
    fun scrollBy(delta: Float) = scope.launch { pageScrollState.animateScrollBy(delta) }
    Box(Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier.fillMaxSize()
            .focusable()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionUp -> { scrollBy(-420f); true }
                    Key.DirectionDown -> { scrollBy(420f); true }
                    Key.PageUp -> { scrollBy(-720f); true }
                    Key.PageDown -> { scrollBy(720f); true }
                    Key.MoveHome -> { scope.launch { pageScrollState.animateScrollTo(0) }; true }
                    Key.MoveEnd -> { scope.launch { pageScrollState.animateScrollTo(pageScrollState.maxValue) }; true }
                    else -> false
                }
            }
            .verticalScroll(pageScrollState).padding(oms.layout.workspacePadding()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        oms.components.PageHeading(
            listOfNotNull(LocalizationManager.t("financial_monitoring"), selectedRegionLabel).joinToString(" — "),
            Icons.Default.AccountBalance,
            iconText = "€"
        ) {
            oms.components.WorkspaceOutlinedButton(
                modifier = Modifier.semantics { testTag = "financial-reset-filters" },
                onClick = resetAllFilters
            ) { Text(LocalizationManager.t("reset_filters")) }
            if (!useLedger && canUpdatePaymentMonitoring) oms.components.WorkspaceOutlinedButton(
                onClick = { paymentMonitoringMessage = null; paymentMonitoringRefreshConfirmationOpen = true },
                enabled = paymentMonitoringRefreshJob?.status !in setOf("RUNNING", "CANCELLING")
            ) {
                Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(LocalizationManager.t("payment_monitoring_update"))
            }
            if (useLedger && canManageFinancials) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    oms.components.WorkspaceOutlinedButton(onClick = { errorMessage = null; showTransferDialog = true }) {
                        Text(LocalizationManager.t("import_export_xlsx"))
                    }
                    oms.components.WorkspaceButton(onClick = { errorMessage = null; addAct = true }) {
                        Icon(Icons.Default.Add, null)
                        Text(LocalizationManager.t("add_record"))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SearchableOptionPicker(
                options = subprojectFilterOptions.map { it.first }, selected = subprojectFilter,
                label = LocalizationManager.t("subproject"), onSelect = { subprojectFilter = it },
                placeholder = LocalizationManager.t("all_financial_subprojects"),
                restoreSelectionOnDismiss = true,
                itemLabel = { id -> subprojectsByUuid[id]?.let { "${it.siteNumber} — ${it.localizedName()}" }.orEmpty() },
                modifier = Modifier.weight(1f).semantics { testTag = "financial-subproject-filter" }, enabled = !loading
            )
        }
        val activeFilters = buildList<Triple<String, String, () -> Unit>> {
            fun filter(key: String, value: String, remove: () -> Unit) {
                add(Triple(LocalizationManager.t(key), value, remove))
            }
            selectedRegionLabel?.let { filter("region", it) { regionFilter = null } }
            trancheFilter?.let { filter("tranche", it.financialTrancheCode()) { trancheFilter = null } }
            subprojectFilter?.let {
                filter("subproject_code", selectedSubprojectCode ?: "…") { subprojectFilter = null }
            }
            yearFilter?.let { filter("date", it.toString()) { yearFilter = null } }
            selectedMonthLabel?.let { filter("date", it) { chartMonthFilter = null } }
            paymentPurposeFilter?.let {
                filter("payment_purpose", LocalizationManager.t("payment_purpose_$it")) { paymentPurposeFilter = null }
            }
            if (useLedger) recordTypeFilter?.let {
                filter("type", LocalizationManager.t("record_type_$it")) { recordTypeFilter = null }
            }
            if (!useLedger && monitoringCodeQuery.isNotBlank()) {
                val searchLabel = if (exactPaymentSearch) "payment_search_exact" else "payment_search_partial"
                filter(searchLabel, monitoringCodeQuery.trim()) {
                    selectedPaymentCode = ""
                    monitoringCodeQuery = ""
                }
            }
        }
        if (activeFilters.isNotEmpty()) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                activeFilters.forEach { (label, value, remove) ->
                    ActiveFilterChip(label, value, remove)
                }
            }
        }
        if (loading || legacyLoading) oms.components.ContentState(LocalizationManager.t("loading_records"), loading = true)
        if (loadFailed) oms.components.ContentState(LocalizationManager.t("load_records_error"), error = true, onRetry = { reloadKey++ })
        if (legacyLoadFailed) oms.components.ContentState(LocalizationManager.t("load_records_error"), error = true, onRetry = { reloadKey++ })
        if (paymentMonitoringLoading) oms.components.ContentState(LocalizationManager.t("payment_monitoring_loading"), loading = true)
        if (paymentMonitoringLoadFailed) oms.components.ContentState(
            LocalizationManager.t("payment_monitoring_load_error"), error = true, onRetry = { reloadKey++ })
        if (loadingRates) oms.components.ContentState(LocalizationManager.t("financial_rates_loading"), loading = true)
        else if (missingConversions > 0) oms.components.ContentState(
            LocalizationManager.t("financial_rates_missing"), error = true, onRetry = { rateRetry++ })

        val ledgerReady = useLedger && !loading && !loadFailed && !legacyLoading && !legacyLoadFailed
        val scopedLedger = regionScopedActs.filter {
            (subprojectFilter == null || it.subprojectUuid == subprojectFilter) &&
                (trancheFilter == null || it.trancheNumber.isFinancialTranche(trancheFilter!!)) &&
                (yearFilter == null || (it.act.paymentDate ?: it.act.recordDate).take(4).toIntOrNull() == yearFilter) &&
                (chartMonthFilter == null || (it.act.paymentDate ?: it.act.recordDate).take(7) == chartMonthFilter)
        }
        val cash = scopedLedger.filter { it.act.recordType in setOf("payment", "advance") }
        fun ledgerCents(rows: List<ProjectActRow>, currency: String): Long? {
            if (!ledgerReady) return null
            var total = 0L
            for (row in rows) {
                val cents = row.act.displayAmountCents(currency, displayRates[row.act.recordDate]) ?: return null
                if ((cents > 0 && total > Long.MAX_VALUE - cents) || (cents < 0 && total < Long.MIN_VALUE - cents)) return null
                total += cents
            }
            return total
        }
        val paymentProjects = remember(subprojectsByCode) { subprojectsByCode.values.map { PaymentProjectContext(it.id, it.siteNumber, it.trancheNumber, it.region) } }
        val paymentScope = PaymentMonitoringScope(trancheFilter, subprojectFilter, regionFilter, yearFilter, chartMonthFilter, paymentPurposeFilter)
        val contextualPayments = remember(paymentMonitoring?.transactions, paymentProjects, paymentScope.copy(purpose = null)) {
            scopePaymentTransactions(paymentMonitoring?.transactions.orEmpty(), paymentProjects, paymentScope.copy(purpose = null))
        }
        val paymentSourceReady = !loading && !loadFailed && !paymentMonitoringLoading && !paymentMonitoringLoadFailed
        val totalCaption = listOfNotNull(LocalizationManager.t("completed_works_by_acts"), selectedPaymentScopeLabel,
            paymentPurposeFilter?.let { LocalizationManager.t("payment_purpose_$it") }).joinToString(" · ")
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(16.dp)) {
                // Keep the source dashboard total for the whole programme;
                // filtered views must use the source's dated transactions.
                val total = if (useLedger) ledgerCents(scopedLedger.filter {
                    it.act.recordType == "act" && it.act.paymentPurpose == "works"
                }, displayCurrency)?.div(100.0) else if (paymentSourceReady) scopedPaymentTotalUah(
                    paymentMonitoring?.transactions, paymentProjects, paymentScope, paymentMonitoring?.summary?.amountPaidTotalUah
                ) else null
                val amount = total
                    ?.formatUiAmount()?.plus(" ${LocalizationManager.currencyLabel(if (useLedger) displayCurrency else "UAH")}") ?: "—"
                if (maxWidth >= 620.dp) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(totalCaption, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Text(amount, style = MaterialTheme.typography.headlineMedium)
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(totalCaption, style = MaterialTheme.typography.titleMedium)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(amount, style = MaterialTheme.typography.headlineMedium)
                        }
                    }
                }
            }
        }

        fun paidFor(purpose: String): Double? = if (useLedger) {
            ledgerCents(cash.filter { it.act.paymentPurpose == purpose }, displayCurrency)?.div(100.0)
        } else if (paymentSourceReady && paymentMonitoring != null) {
            paymentAmountTotalUah(contextualPayments.filter { sourcePaymentPurpose(it.code) == purpose })
        } else null
        PaymentSummaryCards(paidFor("works"), paidFor("technical_supervision"), paidFor("engineer_consultant"), selectedPaymentScopeLabel, if (useLedger) displayCurrency else "UAH")

        if (financialProgressLoading) oms.components.ContentState(
            LocalizationManager.t("financial_progress_loading"), loading = true)
        if (financialProgressLoadFailed) oms.components.ContentState(
            LocalizationManager.t("financial_progress_load_error"), error = true,
            onRetry = { financialProgressRetry++ })

        val chartRows = financialChartSourceRows(paymentMonitoring?.let { workbookChartRows }, paymentMonitoringLoading, acts)
        val financialChartRecords = remember(chartRows, trancheFilter, subprojectFilter, regionFilter, yearFilter) {
            chartRows.asSequence().filter {
                (trancheFilter == null || it.trancheNumber.isFinancialTranche(trancheFilter!!)) &&
                    (subprojectFilter == null || it.subprojectUuid == subprojectFilter) &&
                    (regionFilter == null || it.region == regionFilter) &&
                    (yearFilter == null || (it.act.paymentDate ?: it.act.recordDate).take(4).toIntOrNull() == yearFilter)
            }.map { FinancialChartRecord(it.act, it.subprojectCode.orEmpty()) }.toList()
        }
        // Rate availability is chart-local: an incomplete purpose shows its
        // own warning/retry without hiding unrelated, complete financial charts.
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val twoColumns = maxWidth >= 760.dp
            val chartDensity = LocalDensity.current
            var adjacentHeightPx by remember(maxWidth) { mutableStateOf(0) }
            oms.components.AdaptiveChartRow(
                first = {
                    RegionalInvestmentChart(
                        remember(paymentMonitoring?.items, paymentProjects, paymentScope.subproject, paymentScope.region, paymentScope.tranche) {
                            regionalInvestment(paymentMonitoring?.items.orEmpty(), paymentProjects, paymentScope)
                        },
                        paymentMonitoringLoading || loading,
                        paymentMonitoringLoadFailed || loadFailed,
                        onRetry = { reloadKey++ }, titleSuffix = selectedChartScopeLabel,
                        targetHeight = if (twoColumns && adjacentHeightPx > 0) with(chartDensity) { adjacentHeightPx.toDp() } else null
                    )
                },
                second = {
                    Column(Modifier.fillMaxWidth().onGloballyPositioned { adjacentHeightPx = it.size.height },
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        MonthlyPaymentsChart(financialChartRecords, displayRates, selectedChartScopeLabel) { month -> selectChartMonth(month, "works") }
                        financialProgress?.let { progress ->
                            FinancialProgressCard("financial_progress_by_construction_type", progress.byConstructionType, selectedChartScopeLabel)
                        }
                    }
                }
            )
        }
        oms.components.AdaptiveChartRow(
            first = { MonthlyTechnicalSupervisionPaymentsChart(financialChartRecords, displayRates, selectedChartScopeLabel) { month -> selectChartMonth(month, "technical_supervision") } },
            second = { MonthlyEngineerConsultantPaymentsChart(financialChartRecords, displayRates, selectedChartScopeLabel) { month -> selectChartMonth(month, "engineer_consultant") } }
        )
        val equipmentChart: @Composable () -> Unit = {
            MonthlyEquipmentPaymentsChart(financialChartRecords, displayRates, selectedChartScopeLabel) { month ->
                selectChartMonth(month, "equipment")
            }
        }
        val sectorProgress = financialProgress
        if (sectorProgress == null || sectorProgress.bySector.isEmpty()) {
            equipmentChart()
        } else {
            oms.components.AdaptiveChartRow(
                first = {
                    FinancialProgressCard("financial_progress_by_sector", sectorProgress.bySector, selectedChartScopeLabel, compactInitially = true)
                },
                second = equipmentChart
            )
        }
        // Keep the update action available even when the last source snapshot
        // cannot be read, so an administrator can repair it without leaving
        // Financial Monitoring.
        if (!useLedger) Box {
            PaymentMonitoringCard(
                registerRequest = registerRequest,
                onRegisterPosition = { paymentMonitoringTopInRootPx = it },
                onScrollToSection = { sectionTop ->
                    val target = (pageScrollState.value + sectionTop - tableTopPaddingPx)
                        .roundToInt().coerceIn(0, pageScrollState.maxValue)
                    scope.launch { pageScrollState.animateScrollTo(target) }
                },
                snapshot = paymentMonitoring ?: ApiPaymentMonitoring(refreshedAt = ""),
                selectedMonth = chartMonthFilter,
                projects = paymentProjects,
                context = paymentScope,
                codeQuery = monitoringCodeQuery,
                exactCode = exactPaymentSearch,
                onExactChange = { enabled -> selectedPaymentCode = if (enabled) monitoringCodeQuery else "" },
                onCodeQueryChange = {
                    selectedPaymentCode = ""
                    monitoringCodeQuery = it
                },
                onFindPayments = { code ->
                    selectedPaymentCode = code.trim()
                    monitoringCodeQuery = code.trim()
                    registerRequest++
                },
                resetRevision = filterResetRevision,
                message = paymentMonitoringMessage,
                messageIsError = paymentMonitoringMessageIsError
            )
        }

        if (useLedger) {
            val pdfLabel = LocalizationManager.t("export_pdf")
            val compactLedger = oms.layout.LocalMobileLayout.current
            val exportLedger = {
                oms.data.openOmsDownload(
                    OmsApiClient.financialTablePdfExportUrl(
                        language = if (oms.localization.LocalizationManager.currentLanguage == oms.localization.Language.EN) "en" else "uk",
                        currency = displayCurrency,
                        recordType = recordTypeFilter,
                        paymentPurpose = paymentPurposeFilter,
                        tranche = trancheFilter,
                        subprojectUuid = subprojectFilter,
                        region = regionFilter,
                        month = chartMonthFilter,
                        year = yearFilter,
                        sort = sort.name.replaceFirstChar { it.lowercase() },
                        ascending = ascending,
                        filterSummary = financialPdfFilterSummary, reference = referenceTerm
                    )
                )
            }
            val hasRecords = visibleActs.isNotEmpty()
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = if (compactLedger) Modifier.fillMaxWidth() else Modifier.weight(1f).widthIn(min = 200.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(LocalizationManager.t("financial_records"), Modifier.weight(1f),
                        style = if (compactLedger) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
                    if (compactLedger) {
                        Box(Modifier.size(44.dp)) {
                            if (hasRecords) TableActionIconButton(pdfLabel, Icons.Default.PictureAsPdf) { exportLedger() }
                        }
                    }
                }
                if (!compactLedger && hasRecords) {
                    oms.components.WorkspaceOutlinedButton(onClick = { exportLedger() }) {
                        Icon(Icons.Default.PictureAsPdf, null)
                        Spacer(Modifier.width(6.dp))
                        Text(pdfLabel)
                    }
                    FinancialPagination(pageSize, currentPage, pageCount, visibleActs.size, { currentPage = oms.components.pageAfterResize(currentPage, pageSize, it); pageSize = it }) {
                        currentPage = it.coerceIn(0, pageCount - 1)
                    }
                }
            }
            var referenceTop by remember { mutableStateOf(0f) }
            fun selectReference(reference: String) {
                val target = (pageScrollState.value + referenceTop - tableTopPaddingPx).roundToInt()
                referenceQuery = if (referenceKey.equals(oms.urp3.financialReferenceKey(reference), ignoreCase = true)) "" else reference
                currentPage = 0
                scope.launch {
                    withFrameNanos { }
                    pageScrollState.animateScrollTo(target.coerceIn(0, pageScrollState.maxValue))
                }
            }
            var filtersExpanded by remember(filterResetRevision) { mutableStateOf(false) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                oms.components.WorkspaceSearchField(
                    value = referenceQuery,
                    onValueChange = { referenceQuery = it.take(500); currentPage = 0 },
                    label = LocalizationManager.t("reference_number"),
                    modifier = if (oms.layout.LocalMobileLayout.current) Modifier.fillMaxWidth() else Modifier.width(240.dp)
                        .onGloballyPositioned { referenceTop = it.positionInRoot().y }
                )
                if (!compactLedger && referenceKey.isNotEmpty() && visibleActs.isNotEmpty()) {
                    val exactLabel = LocalizationManager.t("financial_exact_references")
                        .replace("{exact}", oms.components.formatGroupedNumber(exactReferenceCount.toLong()))
                        .replace("{found}", oms.components.formatGroupedNumber(visibleActs.size.toLong()))
                    Box(Modifier.heightIn(min = 40.dp), contentAlignment = Alignment.CenterStart) {
                        Text(exactLabel, style = MaterialTheme.typography.labelMedium,
                            color = if (exactReferenceCount > 0) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                oms.components.CurrencySelector(displayCurrency) { displayCurrency = it }
                if (compactLedger) {
                    oms.components.WorkspaceTextButton(onClick = { filtersExpanded = !filtersExpanded }) {
                        val label = LocalizationManager.t(if (filtersExpanded) "hide_filters" else "show_filters")
                        Text(if (ledgerFilters.isEmpty()) label else "$label (${ledgerFilters.size})")
                    }
                }
                if (!compactLedger || filtersExpanded) {
                    FilterDropdown(
                        label = LocalizationManager.t("type"),
                        options = listOf("invoice", "act", "payment", "advance"),
                        selected = recordTypeFilter,
                        onSelect = ::selectRecordType,
                        itemLabel = { LocalizationManager.t("record_type_$it") }
                    )
                    FilterDropdown(
                        label = LocalizationManager.t("payment_purpose"),
                        options = listOf("works", "equipment", "technical_supervision", "engineer_consultant"),
                        selected = paymentPurposeFilter,
                        onSelect = { paymentPurposeFilter = it },
                        itemLabel = { LocalizationManager.t("payment_purpose_$it") }
                    )
                    if (WorkspaceBrand.legacySources) FilterDropdown(
                        label = LocalizationManager.t("tranche"),
                        options = listOf(1, 2),
                        selected = trancheFilter,
                        onSelect = { trancheFilter = it },
                        itemLabel = { it.financialTrancheCode() }
                    )
                    FilterDropdown(
                        label = LocalizationManager.t("subproject_code"),
                        options = subprojectFilterOptions.map { it.first },
                        selected = subprojectFilter,
                        onSelect = { subprojectFilter = it },
                        itemLabel = { uuid -> subprojectFilterOptions.firstOrNull { it.first == uuid }?.second.orEmpty() }
                    )
                    FilterDropdown(
                        label = LocalizationManager.t("region"),
                        options = regionFilterOptions,
                        selected = regionFilter,
                        onSelect = { regionFilter = it },
                        itemLabel = ::localizedUkraineRegion
                    )
                    FilterDropdown(
                        label = LocalizationManager.t("date"),
                        options = yearFilterOptions,
                        selected = yearFilter,
                        onSelect = { yearFilter = it },
                        itemLabel = Int::toString
                    )
                    chartMonthFilter?.let { month ->
                        AssistChip(
                            onClick = { chartMonthFilter = null },
                            label = { Text("${LocalizationManager.t("date")}: ${month.toMonthName()} ${month.take(4)}") }
                        )
                    }
                } else if (ledgerFilters.isNotEmpty()) {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ledgerFilters.forEach { (label, value, remove) ->
                            ActiveFilterChip(label, value, remove)
                        }
                    }
                }
            }
            if (compactLedger && hasRecords) {
                FinancialPagination(pageSize, currentPage, pageCount, visibleActs.size, { currentPage = oms.components.pageAfterResize(currentPage, pageSize, it); pageSize = it }) {
                    currentPage = it.coerceIn(0, pageCount - 1)
                }
            }
            val ledgerHover = rememberTableRowHover(pageRows)
            // Mirror measured heights so wrapped amounts and badges never shift the frozen codes.
            val ledgerHeights = remember(pageRows) { List(pageRows.size) { mutableStateOf(0) } }
            val ledgerDensity = androidx.compose.ui.platform.LocalDensity.current
            if (ledgerReady && visibleActs.isEmpty()) {
                if (referenceKey.isNotEmpty() && ledgerRows.isNotEmpty()) {
                    Surface(
                        Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(LocalizationManager.t("financial_reference_no_matches"),
                                style = MaterialTheme.typography.bodyMedium)
                            oms.components.WorkspaceTextButton(onClick = {
                                referenceQuery = ""
                                currentPage = 0
                            }) {
                                Text(LocalizationManager.t("financial_clear_reference")
                                    .replace("{count}", ledgerRows.size.toString()))
                            }
                        }
                    }
                } else {
                    oms.components.ContentState(LocalizationManager.t(emptyRecordsMessage))
                }
            } else oms.components.ScrollableTable(
                Modifier.fillMaxWidth()
                    .onGloballyPositioned { tableTopInRootPx = it.positionInRoot().y },
                pageScrollState = pageScrollState,
                pinnedStartWidth = 160.dp,
                pinnedStartHeader = { FinancialFrozenCodeHeader(sort, ascending, ::selectSort) },
                pinnedStartContent = {
                    pageRows.forEachIndexed { index, row ->
                        val heightPx = ledgerHeights[index].value
                        Row(
                            Modifier.width(160.dp)
                                .then(if (heightPx > 0) Modifier.height(with(ledgerDensity) { heightPx.toDp() }) else Modifier)
                                .tableRowHover(ledgerHover[index]).padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FinancialRecordIdentity(row, referenceKey, ::selectReference)
                        }
                        HorizontalDivider()
                    }
                },
                header = { FinancialTableHeader(sort, ascending, displayCurrency, canManageFinancials, ::selectSort); HorizontalDivider() }
            ) {
                        pageRows.forEachIndexed { index, row ->
                            Row(
                                Modifier.width(ledgerWidth(canManageFinancials))
                                    .onSizeChanged { ledgerHeights[index].value = it.height }
                                    .tableRowHover(ledgerHover[index]).padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FinancialRecordIdentity(row, referenceKey, ::selectReference)
                                Text(LocalizationManager.t("record_type_${row.act.recordType}"), Modifier.width(95.dp))
                                Box(Modifier.width(210.dp)) { FinancialPaymentPurposeBadge(row.act.recordType, row.act.paymentPurpose) }
                                if (WorkspaceBrand.legacySources) Text(row.trancheNumber.financialTrancheCode(), Modifier.width(95.dp))
                                ExpandableTableText(row.subprojectName, Modifier.width(200.dp))
                                ExpandableTableText(row.subprojectPartName ?: "—", Modifier.width(200.dp))
                                Text(row.act.recordDate.toOmsDate(), Modifier.width(105.dp),
                                    style = androidx.compose.material3.LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
                                Text(displayCents(row.act)?.let { (it / 100.0).toMoney("").trim() } ?: "—", Modifier.width(ledgerAmountWidth).padding(horizontal = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                    style = androidx.compose.material3.LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
                                ExpandableTableText(row.act.description ?: row.act.milestone ?: "—", Modifier.width(250.dp).padding(end = 8.dp), maxLines = 2)
                                if (canManageFinancials) {
                                    TableActionIconButton(LocalizationManager.t("edit_financial_record_tooltip"), Icons.Default.Edit) { errorMessage = null; editAct = row }
                                    TableActionIconButton(LocalizationManager.t("delete_financial_record_tooltip"), Icons.Default.Delete) {
                                        val record = row.act
                                        val type = LocalizationManager.t("record_type_${record.recordType}")
                                        val details = listOfNotNull(
                                            "${record.recordDate.toOmsDate()} · ${record.amount.toMoney(record.currency)}",
                                            listOfNotNull(row.subprojectCode, row.subprojectName)
                                                .filter { it.isNotBlank() }.distinct().joinToString(" — "),
                                            row.subprojectPartName
                                        ).filter { it.isNotBlank() }.joinToString("\n")
                                        deletion.showWithDetails("$type ${record.referenceNumber}".trim(), details, null) {
                                            scope.launch {
                                                if (OmsApiClient.deleteFinancialRecord(row.projectUuid, record.uuid)) reloadKey++
                                                else errorMessage = LocalizationManager.t("error_delete_act")
                                            }
                                        }
                                    }
                                }
                            }
                            HorizontalDivider()
                        }
            }

            if (pageCount > 1) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    FinancialPagination(pageSize, currentPage, pageCount, visibleActs.size, { currentPage = oms.components.pageAfterResize(currentPage, pageSize, it); pageSize = it }) {
                        currentPage = it.coerceIn(0, pageCount - 1)
                    }
                }
            }

            errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }
    if (addAct || editAct != null) {
        var savingAct by remember { mutableStateOf(false) }
        val dismissEditor: () -> Unit = {
            if (!savingAct) {
                addAct = false
                editAct = null
            }
        }
        WasmSafeOverlay(onDismiss = if (savingAct) null else dismissEditor, errorMessage = errorMessage) {
            ActEditorDialog(editAct, ProjectRepository.projects, acts, {
                ProjectRepository.refresh(force = ProjectRepository.projects.isEmpty())
                ProjectRepository.projects
            }, dismissEditor, savingAct) { projectUuid, request ->
                if (savingAct) return@ActEditorDialog
                val existing = editAct
                savingAct = true
                errorMessage = null
                scope.launch {
                    try {
                        if (existing == null) OmsApiClient.createFinancialRecord(projectUuid, request)
                        else OmsApiClient.updateFinancialRecord(existing.projectUuid, existing.act.uuid, projectUuid, request)
                        addAct = false
                        editAct = null
                        reloadKey++
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (exception: Exception) {
                        errorMessage = LocalizationManager.t("error_save_act")
                            .replace("{message}", exception.message ?: LocalizationManager.t("unknown_error"))
                    } finally {
                        savingAct = false
                    }
                }
            }
        }
    }
    if (showTransferDialog) { WasmSafeOverlay(onDismiss = { showTransferDialog = false }, errorMessage = errorMessage) {
            FinancialTransferDialog(
                projects = ProjectRepository.projects,
                loadProjectsOnOpen = {
                    ProjectRepository.refresh(force = ProjectRepository.projects.isEmpty())
                    ProjectRepository.projects
                },
                onDismiss = { showTransferDialog = false },
                onImport = { projectUuid ->
                    openFinancialImport(projectUuid) { importError ->
                        if (importError.isBlank()) reloadKey++
                        else errorMessage = LocalizationManager.t("error_import_financial_records").replace("{message}", importError)
                    }
                    showTransferDialog = false
                },
                onExport = { projectUuid -> downloadFinancialExport(projectUuid); showTransferDialog = false }
            )
        }
        }
    if (paymentMonitoringRefreshConfirmationOpen) { WasmSafeOverlay(onDismiss = { paymentMonitoringRefreshConfirmationOpen = false }) {
            Card(Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(LocalizationManager.t("payment_monitoring_refresh_confirm_title"), style = MaterialTheme.typography.titleLarge)
                    if (WorkspaceBrand.legacySources) Text(LocalizationManager.t("payment_monitoring_refresh_confirm_message"), style = MaterialTheme.typography.bodyMedium)
                    oms.components.WrappingActions(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        oms.components.WorkspaceOutlinedButton(onClick = { paymentMonitoringRefreshConfirmationOpen = false }) { Text(LocalizationManager.t("cancel")) }
                        oms.components.WorkspaceOutlinedButton(onClick = {
                            paymentMonitoringRefreshConfirmationOpen = false
                            openPaymentMonitoringWorkbookUpload { uploadError, refreshJson ->
                                if (uploadError.isNotBlank()) {
                                    paymentMonitoringMessage = LocalizationManager.t("error_payment_monitoring_import").replace("{message}", uploadError)
                                    paymentMonitoringMessageIsError = true
                                } else {
                                    runCatching { Json { ignoreUnknownKeys = true }.decodeFromString<ApiPaymentMonitoringRefresh>(refreshJson) }
                                        .onSuccess { paymentMonitoringRefreshJob = it }
                                        .onFailure { error ->
                                            paymentMonitoringMessage = LocalizationManager.t("error_payment_monitoring_import").replace("{message}", error.message.orEmpty())
                                            paymentMonitoringMessageIsError = true
                                        }
                                }
                            }
                        }) { Text(LocalizationManager.t("payment_monitoring_refresh_manual")) }
                    }
                    if (WorkspaceBrand.legacySources) oms.components.WorkspaceButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        paymentMonitoringRefreshConfirmationOpen = false
                        openGooglePaymentMonitoringRefresh { connectionError, refreshJson ->
                            if (connectionError.isNotBlank()) {
                                paymentMonitoringMessage = LocalizationManager.t("error_payment_monitoring_import").replace("{message}", connectionError)
                                paymentMonitoringMessageIsError = true
                            } else {
                                runCatching { Json { ignoreUnknownKeys = true }.decodeFromString<ApiPaymentMonitoringRefresh>(refreshJson) }
                                    .onSuccess { paymentMonitoringRefreshJob = it }
                                    .onFailure { error ->
                                        paymentMonitoringMessage = LocalizationManager.t("error_payment_monitoring_import").replace("{message}", error.message.orEmpty())
                                        paymentMonitoringMessageIsError = true
                                    }
                            }
                        }
                    }) { Text(LocalizationManager.t("payment_monitoring_refresh_direct")) }
                }
            }
        } }
    paymentMonitoringRefreshJob?.takeIf { it.status in setOf("RUNNING", "CANCELLING") }?.let { job ->
        WasmSafeOverlay(onDismiss = {}) {
            Card(Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(LocalizationManager.t("payment_monitoring_refresh_progress_title"), style = MaterialTheme.typography.titleLarge)
                    Text(paymentMonitoringRefreshPhaseLabel(job.phase), style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(progress = { (job.progress / 100f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    Text("${job.progress}% · ${formatPaymentMonitoringRefreshElapsed(paymentMonitoringRefreshElapsedSeconds)}", style = MaterialTheme.typography.bodySmall)
                    oms.components.WorkspaceOutlinedButton(
                        enabled = job.status == "RUNNING",
                        onClick = { scope.launch { runCatching { OmsApiClient.cancelPaymentMonitoringRefresh(job.id) }.onSuccess { paymentMonitoringRefreshJob = it } } },
                        modifier = Modifier.align(Alignment.End)
                    ) { Text(LocalizationManager.t("payment_monitoring_refresh_cancel")) }
                }
            }
        }
    }
    }
}

private fun formatPaymentMonitoringRefreshElapsed(seconds: Int): String =
    "${(seconds / 60).toString().padStart(2, '0')}:${(seconds % 60).toString().padStart(2, '0')}"

private fun paymentMonitoringRefreshPhaseLabel(phase: String): String =
    LocalizationManager.t("payment_monitoring_refresh_phase_$phase")
        .takeUnless { it == "payment_monitoring_refresh_phase_$phase" }
        ?: phase

@Composable
private fun FinancialTransferDialog(
    projects: List<oms.model.Project>,
    loadProjectsOnOpen: suspend () -> List<oms.model.Project>,
    onDismiss: () -> Unit,
    onImport: (String) -> Unit,
    onExport: (String) -> Unit
) {
    var availableProjects by remember { mutableStateOf(projects) }
    var projectUuid by remember { mutableStateOf(projects.firstOrNull { it.projectType.equals("project", true) }?.id) }
    val target = availableProjects.firstOrNull { it.id == projectUuid }
    LaunchedEffect(availableProjects) {
        if (projectUuid == null) {
            projectUuid = availableProjects.singleOrNull { it.projectType.equals("project", true) }?.id
        }
    }
    val mobile = oms.layout.LocalMobileLayout.current
    Card(Modifier.widthIn(max = 620.dp).fillMaxWidth()) {
        Column(Modifier.padding(if (mobile) 12.dp else 20.dp),
            verticalArrangement = Arrangement.spacedBy(if (mobile) 8.dp else 12.dp)) {
            Text(LocalizationManager.t("financial_transfer_title"),
                style = if (mobile) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
            FinancialProjectTargetSelector(availableProjects, projectUuid, {
                loadProjectsOnOpen().also { availableProjects = it }
            }, allowRootTarget = true) { projectUuid = it }
            Text(LocalizationManager.t("financial_import_hint"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (target != null) {
                val level = when {
                    target.projectType.equals("subproject_part", true) -> "subproject_part"
                    target.projectType.equals("subproject", true) -> "subproject"
                    else -> "project"
                }
                val title = if (target.siteNumber.isBlank() || target.siteNumber.equals(target.name, true))
                    target.name else "${target.siteNumber} — ${target.name}"
                Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
                    Text("${LocalizationManager.t(level)} · $title",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelLarge)
                }
            }
            oms.components.WrappingActions(Modifier.fillMaxWidth()) {
                oms.components.WorkspaceOutlinedButton(onClick = onDismiss) { Text(LocalizationManager.t("cancel")) }
                oms.components.WorkspaceOutlinedButton(onClick = { target?.id?.let(onExport) }, enabled = target != null) {
                    Text(LocalizationManager.t("export_to_excel"))
                }
                oms.components.WorkspaceButton(onClick = { target?.id?.let(onImport) }, enabled = target != null) {
                    Text(LocalizationManager.t("import_xls"))
                }
            }
        }
    }
}

private suspend fun loadFinancialRows(): List<ProjectActRow> {
    val projectsById = ProjectRepository.projects.associateBy { it.id }
    return OmsApiClient.allFinancialRecords().mapNotNull { item ->
        projectsById[item.projectUuid]?.let { project ->
            val ancestry = generateSequence(project) { current -> current.parentProjectUuid?.let(projectsById::get) }.toList().asReversed()
            val subproject = ancestry.firstOrNull { it.projectType == "subproject" }
            val subprojectPart = ancestry.firstOrNull { it.projectType == "subproject_part" }
            ProjectActRow(project.id, subproject?.id, subproject?.name ?: project.name,
                subproject?.siteNumber ?: project.siteNumber, subprojectPart?.name,
                subproject?.trancheNumber ?: project.trancheNumber,
                canonicalUkraineRegion(subproject?.region ?: project.region), item.record)
        }
    }.sortedByDescending { it.act.recordDate }
}

/** Keep the project draft mounted while editing the source records for the works total. */
@Composable
internal fun RegistryPayments(project: oms.model.Project, form: ProjectFormState) {
    val scope = rememberCoroutineScope()
    var attempt by remember { mutableStateOf(0) }
    var rows by remember { mutableStateOf<List<ProjectActRow>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var existing by remember { mutableStateOf<ProjectActRow?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val projects = ProjectRepository.projects
    val targets = projects.filter { it.id == project.id || it.parentProjectUuid == project.id }
    LaunchedEffect(attempt) {
        failed = false
        rows = null
        try {
            if (attempt > 0) {
                ProjectRepository.refresh(force = true)
                check(ProjectRepository.errorMessage == null)
                form.paidConstruction = ProjectRepository.projects.first { it.id == project.id }.registry["paidConstructionEur"].orEmpty()
            }
            rows = loadFinancialRows()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val dismiss: () -> Unit = {
        if (editing) { editing = false; existing = null; error = null }
        else form.showPayments = false
    }
    WasmSafeOverlay(onDismiss = if (saving) null else dismiss, errorMessage = error) {
        if (editing) {
            ActEditorDialog(existing, projects, rows.orEmpty(), { projects }, dismiss, saving, targets) { target, request ->
                if (saving) return@ActEditorDialog
                val row = existing
                saving = true
                error = null
                scope.launch {
                    try {
                        if (row == null) OmsApiClient.createFinancialRecord(target, request)
                        else OmsApiClient.updateFinancialRecord(row.projectUuid, row.act.uuid, target, request)
                        existing = null
                        editing = false
                        rows = null
                        form.paidConstruction = ""
                        attempt++
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        error = LocalizationManager.t("registry_payment_error")
                    } finally { saving = false }
                }
            }
        } else {
            Card(Modifier.widthIn(max = 720.dp).fillMaxWidth()) {
                Column(Modifier.padding(16.dp).heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(project.siteNumber + " · " + LocalizationManager.t("paid_construction_uah"), style = MaterialTheme.typography.titleMedium)
                    Text(form.paidConstruction.ifBlank { "—" }, style = MaterialTheme.typography.headlineSmall)
                    Text(LocalizationManager.t("registry_payment_hint"), style = MaterialTheme.typography.bodySmall)
                    if (failed) {
                        oms.components.ContentState(LocalizationManager.t("registry_payment_load_error"), error = true, onRetry = { attempt++ })
                    } else if (rows == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else {
                        val payments = rows.orEmpty().filter { row ->
                            targets.any { it.id == row.projectUuid } && row.act.recordType in setOf("payment", "advance") &&
                                row.act.paymentPurpose == "works"
                        }
                        if (payments.isEmpty()) Text(LocalizationManager.t("no_financial_records"))
                        payments.forEach { row ->
                            HorizontalDivider()
                            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(targets.first { it.id == row.projectUuid }.siteNumber + " · " +
                                        LocalizationManager.t("record_type_" + row.act.recordType) + " № " + row.act.referenceNumber)
                                    Text((row.act.paymentDate ?: row.act.recordDate).toOmsDate() + " · " + row.act.amount.toMoney(row.act.currency))
                                }
                                oms.components.WorkspaceTextButton(onClick = { existing = row; editing = true }) {
                                    Text(LocalizationManager.t("edit"))
                                }
                            }
                        }
                    }
                    oms.components.WrappingActions(Modifier.fillMaxWidth()) {
                        oms.components.WorkspaceOutlinedButton(onClick = dismiss) { Text(LocalizationManager.t("close")) }
                        oms.components.WorkspaceButton(enabled = rows != null && targets.isNotEmpty(), onClick = { editing = true }) {
                            Text(LocalizationManager.t("add_record"))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActEditorDialog(
    existing: ProjectActRow?,
    projects: List<oms.model.Project>,
    knownFinancialRows: List<ProjectActRow>,
    loadProjectsOnOpen: suspend () -> List<oms.model.Project>,
    onDismiss: () -> Unit,
    saving: Boolean,
    paymentTargets: List<oms.model.Project>? = null,
    onSave: (String, oms.data.FinancialRecordRequest) -> Unit
) {
    var availableProjects by remember { mutableStateOf(projects) }
    var projectUuid by remember { mutableStateOf(existing?.projectUuid ?: paymentTargets?.firstOrNull { it.projectType == "subproject" }?.id ?: paymentTargets?.firstOrNull()?.id) }
    var reference by remember { mutableStateOf(existing?.act?.referenceNumber ?: "") }
    var recordType by remember { mutableStateOf(existing?.act?.recordType ?: if (paymentTargets != null) "payment" else "act") }
    var amount by remember { mutableStateOf(existing?.act?.amount?.toString() ?: "") }
    var currency by remember { mutableStateOf(existing?.act?.currency ?: "EUR") }
    var date by remember { mutableStateOf(existing?.act?.paymentDate ?: existing?.act?.recordDate ?: currentIsoDate()) }
    var description by remember { mutableStateOf(existing?.act?.description ?: existing?.act?.milestone ?: "") }
    var paymentPurpose by remember { mutableStateOf(existing?.act?.paymentPurpose ?: "works") }
    var originalPayment by remember(projectUuid, recordType) {
        mutableStateOf<Pair<String, String>?>(null)
    }
    var basisActs by remember(projectUuid, recordType) { mutableStateOf<List<ApiFinancialRecord>>(emptyList()) }
    var loadingBasisActs by remember(projectUuid, recordType) { mutableStateOf(false) }
    var basisLoadFailed by remember(projectUuid, recordType) { mutableStateOf(false) }
    var basisAttempt by remember(projectUuid, recordType) { mutableStateOf(0) }
    LaunchedEffect(recordType, projectUuid, availableProjects, knownFinancialRows, basisAttempt) {
        basisLoadFailed = false
        val selectedTargetUuid = projectUuid
        if (recordType !in setOf("payment", "advance") || selectedTargetUuid == null) {
            basisActs = emptyList()
            loadingBasisActs = false
            return@LaunchedEffect
        }
        loadingBasisActs = true
        // A payment for a subproject part can be based on an act recorded on
        // that part or directly on its parent subproject.  Read the register
        // already loaded for this screen first (instant UI); fall back to the
        // narrowly scoped API calls only when it has no matching act.
        val selectedTarget = availableProjects.firstOrNull { it.id == selectedTargetUuid }
        val basisTargetUuids = buildSet {
            add(selectedTargetUuid)
            selectedTarget?.takeIf { it.projectType.equals("subproject_part", true) }
                ?.parentProjectUuid?.let(::add)
        }
        val localActs = knownFinancialRows.asSequence()
            .filter { it.projectUuid in basisTargetUuids && it.act.recordType.equals("act", true) }
            .map { it.act }
            .toList()
        basisActs = if (localActs.isNotEmpty()) {
            localActs
        } else {
            basisTargetUuids.flatMap { targetUuid ->
                try {
                    OmsApiClient.financials(targetUuid).data
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    basisLoadFailed = true
                    emptyList()
                }
            }.filter { it.recordType.equals("act", true) }
        }.distinctBy { it.uuid }
        loadingBasisActs = false
    }
    val parsedAmount = amount.replace(',', '.').toDoubleOrNull()
    val amountValid = parsedAmount != null && parsedAmount.isFinite() && parsedAmount > 0
    val pendingFields = buildList {
        if (projectUuid == null) add(LocalizationManager.t("project"))
        if (reference.isBlank()) add(LocalizationManager.t("reference_number"))
        if (!amountValid) add(LocalizationManager.t("amount"))
        if (!oms.components.isValidIsoDate(date)) add(LocalizationManager.t("date"))
    }
    val valid = pendingFields.isEmpty()
    val compactRecord = oms.layout.LocalMobileLayout.current
    Card(Modifier.widthIn(max = 720.dp).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(
            Modifier.padding(if (compactRecord) 12.dp else 20.dp).heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(if (existing == null) LocalizationManager.t("add_financial_record") else LocalizationManager.t("edit_financial_record"), style = if (compactRecord) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
            if (paymentTargets != null) {
                InlineOptionPicker(options = paymentTargets.map { it.id }, selected = projectUuid,
                    prompt = LocalizationManager.t("subproject"), onSelect = { projectUuid = it },
                    itemLabel = { id -> paymentTargets.first { it.id == id }.siteNumber })
            } else FinancialProjectTargetSelector(availableProjects, projectUuid, {
                loadProjectsOnOpen().also { availableProjects = it }
            }) { projectUuid = it }
            OutlinedTextField(reference, { reference = it.safeTextInput(500) }, label = { Text(LocalizationManager.t("reference_number") + " *") }, modifier = Modifier.fillMaxWidth())
            val recordTypes = if (paymentTargets != null) listOf("payment", "advance") else listOf("invoice", "act", "payment", "advance")
            if (compactRecord) {
                InlineOptionPicker(
                    options = recordTypes, selected = recordType,
                    prompt = LocalizationManager.t("record_type"), showSelectionContext = true,
                    onSelect = { recordType = it },
                    itemLabel = { LocalizationManager.t("record_type_$it") }
                )
            } else oms.components.WrappingActions(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                recordTypes.forEach { type ->
                    oms.components.WorkspaceFilterChip(selected = recordType == type, onClick = { recordType = type },
                        label = { Text(LocalizationManager.t("record_type_$type")) })
                }
            }
            if (paymentTargets == null && recordType in setOf("payment", "advance")) {
                if (!compactRecord) Text(LocalizationManager.t("payment_purpose"), style = MaterialTheme.typography.labelLarge)
                InlineOptionPicker(options = listOf("works", "equipment", "technical_supervision", "engineer_consultant"),
                    selected = paymentPurpose, showSelectionContext = compactRecord, prompt = LocalizationManager.t("payment_purpose"), onSelect = { paymentPurpose = it },
                    itemLabel = { LocalizationManager.t("payment_purpose_$it") })
            }
            if (basisLoadFailed && !loadingBasisActs) {
                oms.components.ContentState(
                    LocalizationManager.t("payment_basis_load_failed"),
                    onRetry = { basisAttempt++ }
                )
            }
            if (loadingBasisActs && basisActs.isNotEmpty()) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            if (recordType in setOf("payment", "advance") && basisActs.isNotEmpty()) {
                var chosenActId by remember(projectUuid, recordType) { mutableStateOf<String?>(null) }
                var changingAct by remember(projectUuid, recordType) { mutableStateOf(false) }
                val matchedAct = basisActs.firstOrNull { it.uuid == chosenActId && it.referenceNumber == description }
                    ?: basisActs.singleOrNull { it.referenceNumber == description }
                var manualBasis by remember(projectUuid, recordType) {
                    mutableStateOf(matchedAct == null && description.isNotBlank())
                }
                val selectedBasis = matchedAct.takeUnless { manualBasis }
                if (manualBasis) {
                    OutlinedTextField(
                        value = description,
                        onValueChange = {
                            chosenActId = null
                            description = it.safeTextInput(2_000)
                        },
                        label = { Text(LocalizationManager.t("payment_basis")) },
                        placeholder = { Text(LocalizationManager.t("payment_basis_hint")) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    oms.components.WorkspaceTextButton(onClick = {
                        manualBasis = false
                        changingAct = true
                    }) { Text(LocalizationManager.t("payment_choose_act")) }
                } else if (compactRecord && selectedBasis != null && !changingAct) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${LocalizationManager.t("record_type_act")} ${selectedBasis.referenceNumber}",
                                    style = MaterialTheme.typography.labelLarge)
                                Text("${selectedBasis.recordDate.toOmsDate()} · ${selectedBasis.amount.toMoney(selectedBasis.currency)}",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TableActionIconButton(LocalizationManager.t("edit") + " · " + LocalizationManager.t("payment_basis"),
                                Icons.Default.Edit) { changingAct = true }
                        }
                    }
                } else {
                    val hasManualText = selectedBasis == null && description.isNotBlank()
                    if (hasManualText) {
                        Text("${LocalizationManager.t("payment_basis")} — $description",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    SearchableOptionPicker(
                        options = basisActs,
                        selected = selectedBasis,
                        label = LocalizationManager.t(if (hasManualText)
                            "payment_choose_act" else "payment_basis"),
                        restoreSelectionOnDismiss = true,
                        onSelect = { act ->
                            manualBasis = false
                            chosenActId = act.uuid
                            changingAct = false
                            description = act.referenceNumber
                            // Keep the original payment through successive act selections.
                            if (originalPayment == null && parsedAmount != null && amountValid &&
                                (parsedAmount != act.amount || currency != act.currency)) {
                                originalPayment = amount to currency
                            }
                            amount = act.amount.toString()
                            currency = act.currency
                        },
                        itemLabel = { act -> "${LocalizationManager.t("record_type_act")} ${act.referenceNumber} · ${act.recordDate.toOmsDate()} · ${act.amount.toMoney(act.currency)}" }
                    )
                    oms.components.WrappingActions(Modifier.fillMaxWidth()) {
                        oms.components.WorkspaceTextButton(onClick = {
                            manualBasis = true
                            changingAct = false
                        }) { Text(LocalizationManager.t("payment_manual_basis")) }
                        if (compactRecord && changingAct && selectedBasis != null) {
                            oms.components.WorkspaceTextButton(onClick = { changingAct = false }) {
                                Text(LocalizationManager.t("cancel"))
                            }
                        }
                    }
                }
            } else if (recordType in setOf("payment", "advance")) {
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it.safeTextInput(2_000) },
                    label = { Text(LocalizationManager.t("payment_basis")) },
                    placeholder = { Text(LocalizationManager.t("payment_basis_hint")) },
                    supportingText = if (loadingBasisActs) { { Text(LocalizationManager.t("loading_records")) } } else null,
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2
                )
            }
            OutlinedTextField(
                value = amount,
                onValueChange = { entered ->
                    val filtered = entered.take(32)
                        .filter { it.isDigit() || it == '.' || it == ',' }
                        .replace(',', '.')
                    if (filtered != amount && filtered.matches(Regex("\\d{0,13}(\\.\\d{0,2})?"))) {
                        originalPayment = null
                        amount = filtered
                    }
                },
                label = { Text("${LocalizationManager.t("amount")}, $currency *") },
                modifier = Modifier.fillMaxWidth(),
                isError = amount.isNotBlank() && !amountValid,
                supportingText = if (amount.isNotBlank() && !amountValid) {
                    { Text(LocalizationManager.t("financial_positive_amount")) }
                } else null,
                visualTransformation = oms.components.amountDisplay,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal
                ),
                singleLine = true
            )
            originalPayment?.let { (previousAmount, previousCurrency) ->
                val previousValue = previousAmount.replace(',', '.').toDouble()
                if (previousValue != parsedAmount || previousCurrency != currency) {
                    oms.components.WorkspaceTextButton(onClick = {
                        amount = previousAmount
                        currency = previousCurrency
                        originalPayment = null
                    }) {
                        Text(LocalizationManager.t("payment_restore_amount")
                            .replace("{amount}", previousValue.toMoney(previousCurrency)))
                    }
                }
            }
            if (compactRecord) {
                InlineOptionPicker(
                    options = listOf("EUR", "UAH"), selected = currency,
                    prompt = LocalizationManager.t("record_currency_short"), showSelectionContext = true,
                    onSelect = { if (currency != it) originalPayment = null; currency = it }, itemLabel = { it }
                )
            } else {
                Text(LocalizationManager.t("original_record_currency"), style = MaterialTheme.typography.labelLarge)
                oms.components.WrappingActions(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("EUR", "UAH").forEach { code ->
                        oms.components.WorkspaceFilterChip(
                            selected = currency == code,
                            onClick = { if (currency != code) originalPayment = null; currency = code },
                            label = { Text(LocalizationManager.t("currency_${code.lowercase()}")) }
                        )
                    }
                }
            }
            OmsDateField(date, { date = it }, LocalizationManager.t("date"), Modifier.fillMaxWidth(), true)
            if (recordType !in setOf("payment", "advance")) {
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it.safeTextInput(8_000) },
                    label = { Text(LocalizationManager.t("description")) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 1
                )
            }
            if (!valid) {
                Text(
                    LocalizationManager.t("financial_pending_fields").replace("{fields}", pendingFields.joinToString(", ")),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            oms.components.WrappingActions(Modifier.fillMaxWidth()) {
                oms.components.WorkspaceOutlinedButton(onClick = onDismiss, enabled = !saving) { Text(LocalizationManager.t("cancel")) }
                oms.components.WorkspaceButton(onClick = { onSave(projectUuid!!, oms.data.FinancialRecordRequest(recordType, reference, parsedAmount!!, currency, date, description = description.ifBlank { null }, milestone = null, paymentPurpose = paymentPurpose)) }, enabled = valid && !saving) {
                    oms.components.FormSubmitLabel(LocalizationManager.t("save"), saving)
                }
            }
        }
    }
}

/** A financial record may be attached to any hierarchy level; the deepest selected level is saved. */
@Composable
private fun FinancialProjectTargetSelector(
    projects: List<oms.model.Project>,
    selectedTargetUuid: String?,
    loadProjectsOnOpen: suspend () -> List<oms.model.Project>,
    allowRootTarget: Boolean = false,
    onTargetSelect: (String?) -> Unit
) {
    var availableProjects by remember { mutableStateOf(projects) }
    var rootUuid by remember { mutableStateOf<String?>(null) }
    var subprojectUuid by remember { mutableStateOf<String?>(null) }
    var partUuid by remember { mutableStateOf<String?>(null) }

    fun restoreHierarchy(targetUuid: String?, source: List<oms.model.Project>) {
        val byId = source.associateBy { it.id }
        val selected = byId[targetUuid] ?: return
        val ancestry = generateSequence(selected) { current -> current.parentProjectUuid?.let(byId::get) }.toList().asReversed()
        rootUuid = ancestry.firstOrNull { it.projectType.equals("project", true) }?.id
        subprojectUuid = ancestry.firstOrNull { it.projectType.equals("subproject", true) }?.id
        partUuid = ancestry.firstOrNull { it.projectType.equals("subproject_part", true) }?.id
    }

    LaunchedEffect(projects) {
        if (projects.isNotEmpty()) {
            availableProjects = projects
            if (rootUuid == null) {
                restoreHierarchy(selectedTargetUuid, projects)
                if (rootUuid == null) {
                    rootUuid = projects.filter { it.projectType.equals("project", true) }.singleOrNull()?.id
                }
            }
        }
    }

    val rootProjects = availableProjects.filter { it.projectType.equals("project", true) }
    fun subprojectsForRoot(source: List<oms.model.Project>, selectedRoot: String?): List<oms.model.Project> {
        if (selectedRoot == null) return source.filter { it.projectType.equals("subproject", true) }
        val onlyRootUuid = source.filter { it.projectType.equals("project", true) }.singleOrNull()?.id
        return source.filter {
            it.projectType.equals("subproject", true) &&
                (it.parentProjectUuid == selectedRoot || (onlyRootUuid == selectedRoot && it.parentProjectUuid == null))
        }
    }
    val subprojects = subprojectsForRoot(availableProjects, rootUuid)
    val parts = availableProjects.filter { it.projectType.equals("subproject_part", true) && it.parentProjectUuid == subprojectUuid }
    suspend fun loadAndRemember(): List<oms.model.Project> = loadProjectsOnOpen().also { loaded ->
        availableProjects = loaded
        if (rootUuid == null) restoreHierarchy(selectedTargetUuid, loaded)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FinancialProjectLevelDropdown(
            LocalizationManager.t("select_project"), rootProjects, rootUuid,
            onSelect = { selected ->
                if (selected != rootUuid || (allowRootTarget && selectedTargetUuid == null)) {
                    rootUuid = selected
                    subprojectUuid = null
                    partUuid = null
                    onTargetSelect(if (allowRootTarget) selected else null)
                }
            },
            loadOptionsOnOpen = { loadAndRemember().filter { it.projectType.equals("project", true) } }
        )
        FinancialProjectLevelDropdown(
            LocalizationManager.t("select_subproject"), subprojects, subprojectUuid,
            onSelect = { selected ->
                if (selected == subprojectUuid && partUuid != null) return@FinancialProjectLevelDropdown
                subprojectUuid = selected
                partUuid = null
                availableProjects.firstOrNull { it.id == selected }?.parentProjectUuid?.let { rootUuid = it }
                onTargetSelect(selected)
            },
            // Keep this field interactive even while the hierarchy is not in
            // memory yet. Opening it loads the projects and can infer the root
            // from the selected subproject.
            enabled = true,
            searchable = true,
            loadOptionsOnOpen = {
                val loaded = loadAndRemember()
                val selectedRoot = rootUuid ?: loaded
                    .filter { it.projectType.equals("project", true) }
                    .singleOrNull()?.id
                if (rootUuid == null && selectedRoot != null) rootUuid = selectedRoot
                subprojectsForRoot(loaded, selectedRoot)
            }
        )
        FinancialProjectLevelDropdown(
            LocalizationManager.t("select_subproject_part"), parts, partUuid,
            onSelect = { selected -> partUuid = selected; onTargetSelect(selected) },
            enabled = subprojectUuid != null,
            searchable = parts.size > 8,
            loadOptionsOnOpen = {
                loadAndRemember().filter {
                    it.projectType.equals("subproject_part", true) && it.parentProjectUuid == subprojectUuid
                }
            }
        )
        val wholeProject = rootUuid?.takeIf { id -> allowRootTarget && rootProjects.any { it.id == id } }
        if (subprojectUuid != null && (partUuid != null || wholeProject != null)) {
            oms.components.WrappingActions(Modifier.fillMaxWidth()) {
                if (partUuid != null) {
                    oms.components.WorkspaceTextButton(onClick = {
                        partUuid = null
                        onTargetSelect(subprojectUuid)
                    }) {
                        Text(LocalizationManager.t("select_whole_subproject"))
                    }
                }
                if (wholeProject != null) {
                    oms.components.WorkspaceTextButton(onClick = {
                        partUuid = null
                        subprojectUuid = null
                        onTargetSelect(wholeProject)
                    }) {
                        Text(LocalizationManager.t("select_whole_project"))
                    }
                }
            }
        }
    }
}

@Composable
private fun FinancialProjectLevelDropdown(
    label: String,
    options: List<oms.model.Project>,
    selectedUuid: String?,
    onSelect: (String?) -> Unit,
    enabled: Boolean = true,
    searchable: Boolean = false,
    loadOptionsOnOpen: (suspend () -> List<oms.model.Project>)? = null
) {
    val selected = options.firstOrNull { it.id == selectedUuid }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!searchable && selected != null) Text(label, style = MaterialTheme.typography.labelLarge)
        val itemLabel: (oms.model.Project) -> String = { project ->
                if (project.siteNumber.equals(project.name, ignoreCase = true)) project.name
                else "${project.siteNumber} — ${project.name}"
            }
        if (searchable) {
            SearchableOptionPicker(
                options, selected, label, { onSelect(it.id) }, itemLabel,
                enabled = enabled,
                restoreSelectionOnDismiss = true,
                loadOptionsOnInput = if (options.isEmpty()) loadOptionsOnOpen else null
            )
        } else {
            InlineOptionPicker(
                options = options, selected = selected, prompt = label, onSelect = { onSelect(it.id) },
                itemLabel = itemLabel, enabled = enabled, loadOptionsOnOpen = loadOptionsOnOpen
            )
        }
    }
}

@Composable
private fun FinancialRecordIdentity(row: ProjectActRow, query: String, onReference: (String) -> Unit) {
    Column(Modifier.width(160.dp).padding(end = 8.dp)) {
        ExpandableTableText(row.subprojectCode ?: "—", Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis)
        row.act.referenceNumber.trim().takeIf { it.isNotEmpty() }?.let { reference ->
            val number = reference.removePrefix("№").trim()
            val label = "№ $number"
            val exact = query.isNotEmpty() && oms.urp3.financialReferenceKey(number).equals(query, ignoreCase = true)
            val action = LocalizationManager.t(if (exact) "clear_search" else "financial_find_reference")
            val hint = "$action - $label"
            oms.components.OmsTooltipBox(tooltip = { Text(hint) }) {
                Text(
                    label,
                    Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand)
                        .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = hint) {
                            onReference(number)
                        }.padding(vertical = 2.dp),
                    fontWeight = if (exact) FontWeight.Bold else FontWeight.Normal,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis,
                    textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun FinancialTableHeader(sort: FinancialSort, ascending: Boolean, displayCurrency: String, showActions: Boolean, onSort: (FinancialSort) -> Unit) {
    Row(Modifier.width(ledgerWidth(showActions)).padding(vertical = 6.dp)) {
        SortableTableHeader(LocalizationManager.t("subproject_code"), sort == FinancialSort.SubprojectCode, ascending, { onSort(FinancialSort.SubprojectCode) }, Modifier.width(160.dp))
        SortableTableHeader(LocalizationManager.t("type"), sort == FinancialSort.Type, ascending, { onSort(FinancialSort.Type) }, Modifier.width(95.dp))
        SortableTableHeader(LocalizationManager.t("payment_purpose"), sort == FinancialSort.Purpose, ascending, { onSort(FinancialSort.Purpose) }, Modifier.width(210.dp))
        if (WorkspaceBrand.legacySources) SortableTableHeader(LocalizationManager.t("tranche"), sort == FinancialSort.Tranche, ascending, { onSort(FinancialSort.Tranche) }, Modifier.width(95.dp))
        SortableTableHeader(LocalizationManager.t("subproject"), sort == FinancialSort.Subproject, ascending, { onSort(FinancialSort.Subproject) }, Modifier.width(200.dp))
        SortableTableHeader(LocalizationManager.t("subproject_part"), sort == FinancialSort.SubprojectPart, ascending, { onSort(FinancialSort.SubprojectPart) }, Modifier.width(200.dp))
        SortableTableHeader(LocalizationManager.t("date"), sort == FinancialSort.ActDate, ascending, { onSort(FinancialSort.ActDate) }, Modifier.width(105.dp))
        SortableTableHeader("${LocalizationManager.t("amount")}, $displayCurrency", sort == FinancialSort.Amount, ascending, { onSort(FinancialSort.Amount) }, Modifier.width(ledgerAmountWidth), numeric = true)
        SortableTableHeader(LocalizationManager.t("description"), sort == FinancialSort.Description, ascending, { onSort(FinancialSort.Description) }, Modifier.width(250.dp))
        if (showActions) Box(Modifier.width(ledgerActionsWidth).height(oms.theme.OmsDimensions.TableHeaderHeight), contentAlignment = androidx.compose.ui.Alignment.Center) { Text(LocalizationManager.t("actions"), style = MaterialTheme.typography.labelMedium) }
    }
}

/** Mirrors the leading code cell only after horizontal movement in ScrollableTable. */
@Composable
private fun FinancialFrozenCodeHeader(sort: FinancialSort, ascending: Boolean, onSort: (FinancialSort) -> Unit) {
    Row(Modifier.width(160.dp).padding(vertical = 6.dp)) {
        SortableTableHeader(
            LocalizationManager.t("subproject_code"),
            sort == FinancialSort.SubprojectCode,
            ascending,
            { onSort(FinancialSort.SubprojectCode) },
            Modifier.width(160.dp)
        )
    }
    HorizontalDivider()
}

@Composable
private fun FinancialPagination(
    pageSize: Int,
    currentPage: Int,
    pageCount: Int,
    total: Int,
    onPageSize: (Int) -> Unit,
    onPage: (Int) -> Unit
) {
    oms.components.AdaptivePagination(sizeControls = {
        oms.components.PageSizePicker(pageSize, onPageSize)
    }, navigation = {
        oms.components.PageNavigation(
            currentPage = currentPage,
            pageCount = pageCount,
            summary = oms.components.pageSummary(currentPage, pageCount, pageSize, total),
            onPage = onPage
        )
    })
}

private fun Int.isFinancialTranche(filter: Int): Boolean = when (filter) {
    1 -> this == 1 || this == 8
    2 -> this == 2 || this == 9
    else -> this == filter
}

/** The database stores the tranche as a number; the register deliberately exposes only its A/B code. */
private fun Int.financialTrancheCode(): String = if (this == 2 || this == 9) "B" else "A"

/** Compact, source-backed payment totals shown above the read-only register. */
@Composable
private fun PaymentSummaryCards(works: Double?, supervision: Double?, consultant: Double?, scopeLabel: String? = null, currency: String = "UAH") {
    val entries = listOf(
        "payment_purpose_works" to works,
        "payment_purpose_technical_supervision" to supervision,
        "payment_purpose_engineer_consultant" to consultant
    )
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        entries.forEach { (labelKey, amount) ->
            Card(
                modifier = Modifier.widthIn(min = 220.dp).weight(1f, fill = true),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Text(
                        listOfNotNull(LocalizationManager.t(labelKey), scopeLabel).joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        amount?.let { "${it.formatUiAmount()} ${LocalizationManager.currencyLabel(currency)}" } ?: "—",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }
    }
}

@Composable
private fun FinancialProgressCard(
    titleKey: String,
    items: List<ApiFinancialProgressItem>,
    titleSuffix: String? = null,
    compactInitially: Boolean = false,
    onCollapsed: () -> Unit = {}
) {
    var expanded by remember { mutableStateOf(true) }
    var showAllItems by remember { mutableStateOf(!compactInitially) }
    val sortedItems = oms.charts.sortChartCategories(
        items, oms.charts.ChartSortCriterion.Label, true,
        labelOf = { financialProgressLabel(it.label, titleKey) }, valueOf = { it.completionPct }
    )
    // The compact sector card must still give a meaningful overview. Four
    // sectors fit without making its paired row taller, while the remaining
    // items stay available through the existing expand control.
    val initialItemCount = if (titleKey == "financial_progress_by_sector") {
        minOf(4, sortedItems.size)
    } else {
        maxOf(1, (sortedItems.size + 5) / 6)
    }
    val visibleItems = if (compactInitially && !showAllItems) sortedItems.take(initialItemCount) else sortedItems
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    listOfNotNull(LocalizationManager.t(titleKey), titleSuffix).joinToString(" — "),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium
                )
                TableActionIconButton(
                    tooltip = LocalizationManager.t(if (expanded) "collapse" else "expand"),
                    icon = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown
                ) {
                    val wasExpanded = expanded
                    expanded = !expanded
                    if (wasExpanded) onCollapsed()
                }
            }
            if (expanded && items.isEmpty()) {
                Text(LocalizationManager.t("no_chart_data"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else if (expanded) visibleItems.forEach { item ->
                val label = financialProgressLabel(item.label, titleKey)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(label, Modifier.weight(1f), maxLines = 2, style = MaterialTheme.typography.bodySmall)
                        Text(if (item.hasCompleteAmounts) "${item.completionPct.roundToInt()}%" else "—", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                    }
                    if (item.hasCompleteAmounts) LinearProgressIndicator(
                        progress = { (item.completionPct / 100.0).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                        color = if (titleKey.contains("sector")) oms.components.priorityDirectionColor(item.label) else oms.components.constructionTypeColor(item.label)
                    )
                    Text(
                        if (!WorkspaceBrand.legacySources) (item.completedAmountEur?.toMoney("EUR") ?: "—") + " / " +
                            (item.contractAmountEur?.toMoney("EUR") ?: "—")
                        else "${if (item.hasCompleteAmounts) item.completedAmountUah.formatUiAmount() else "—"} ${LocalizationManager.currencyLabel("UAH")} / ${item.contractAmountUah.formatUiAmount()} ${LocalizationManager.currencyLabel("UAH")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!item.hasCompleteAmounts) Text(LocalizationManager.t("financial_progress_incomplete_amount"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
            if (expanded && compactInitially && sortedItems.size > initialItemCount) {
                oms.components.WorkspaceTextButton(onClick = { showAllItems = !showAllItems }) {
                    Text(LocalizationManager.t(if (showAllItems) "collapse" else "expand"))
                }
            }
        }
    }
}

private fun financialProgressLabel(label: String, titleKey: String): String = when (titleKey) {
    "financial_progress_by_region" -> label.takeUnless { it.equals("Unspecified", true) }
        ?.let(::localizedUkraineRegion) ?: LocalizationManager.t("construction_unspecified")
    "financial_progress_by_sector" -> label.takeUnless { it.equals("Unspecified", true) }
        ?.sectorLabel() ?: LocalizationManager.t("construction_unspecified")
    else -> if (label.equals("Unspecified", true)) LocalizationManager.t("construction_unspecified")
        else LocalizationManager.t("construction_$label").takeUnless { it == "construction_$label" } ?: label
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaymentMonitoringCard(
    registerRequest: Int,
    onRegisterPosition: (Float) -> Unit,
    onScrollToSection: (Float) -> Unit,
    snapshot: ApiPaymentMonitoring,
    selectedMonth: String?,
    projects: List<PaymentProjectContext>,
    context: PaymentMonitoringScope,
    exactCode: Boolean,
    onExactChange: (Boolean) -> Unit,
    codeQuery: String,
    onFindPayments: (String) -> Unit,
    onCodeQueryChange: (String) -> Unit,
    resetRevision: Int,
    message: String?,
    messageIsError: Boolean
) {
    // This is an independent source table, not an optional chart. Keep it
    // visible on opening Financial Monitoring so users can immediately see
    // the UR III subproject payment-monitoring data above financial records.
    var expanded by remember(registerRequest) { mutableStateOf(true) }
    var page by remember(snapshot.items, resetRevision) { mutableStateOf(0) }
    var sort by rememberTableSetting("financial.monitoring.sort", PaymentMonitoringSort.Code) { PaymentMonitoringSort.valueOf(it) }
    var ascending by rememberTableSetting("financial.monitoring.ascending", true) { it.toBooleanStrict() }
    fun selectSort(column: PaymentMonitoringSort) {
        if (sort == column) ascending = !ascending else { sort = column; ascending = true }
        page = 0
    }
    val normalizedQuery = codeQuery.trim().lowercase()
    val scopedItems = remember(snapshot.items, projects, context.tranche, context.subproject, context.region) {
        scopePaymentItems(snapshot.items, projects, context)
    }
    val filteredRows = remember(scopedItems, normalizedQuery, exactCode) {
        scopedItems.filter { row ->
            if (exactCode) row.code.trim().equals(normalizedQuery, ignoreCase = true)
            else normalizedQuery.isBlank() || row.code.lowercase().contains(normalizedQuery)
        }
    }
    val codeOrder = rememberFinancialTextOrder(ascending)
    val rows = remember(filteredRows, sort, ascending, codeOrder) {
        filteredRows.sortedWith { left, right -> comparePaymentMonitoringRows(left, right, sort, ascending, codeOrder) }
    }
    val totals = remember(filteredRows) { paymentMonitoringTotals(filteredRows) }
    LaunchedEffect(normalizedQuery, exactCode, context) { page = 0 }
    var pageSize by rememberTablePageSize("financial.monitoring")
    val pageCount = if (rows.isEmpty()) 1 else (rows.size - 1) / pageSize + 1
    val safePage = page.coerceIn(0, pageCount - 1)
    val visibleRows = rows.drop(safePage * pageSize).take(pageSize)
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                oms.components.ExpandableTableText(paymentMonitoringTitle(context, projects, codeQuery),
                    modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 3)
                oms.components.WorkspaceOutlinedButton(onClick = {
                    oms.data.openOmsDownload(
                        OmsApiClient.paymentMonitoringPdfExportUrl(
                            if (LocalizationManager.currentLanguage == oms.localization.Language.EN) "en" else "uk",
                            code = codeQuery.trim(), sort = sort.name, ascending = ascending,
                            selectedCodes = (if (exactCode) filteredRows else scopedItems).map { it.code },
                            month = context.month, year = context.year, purpose = context.purpose
                        )
                    )
                }, enabled = rows.isNotEmpty()) {
                    val compact = oms.layout.LocalMobileLayout.current
                    Icon(Icons.Default.PictureAsPdf, if (compact) LocalizationManager.t("export_pdf") else null)
                    if (!compact) {
                        Spacer(Modifier.width(6.dp))
                        Text(LocalizationManager.t("export_pdf"))
                    }
                }
                TableActionIconButton(
                    tooltip = LocalizationManager.t(if (expanded) "collapse" else "expand"),
                    icon = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown
                ) { expanded = !expanded }
            }
            message?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (messageIsError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                )
            }
            if (expanded) {
                var searchTop by remember { mutableStateOf(0f) }
                PaymentMonitoringCodeSearch(
                    modifier = Modifier.onGloballyPositioned { searchTop = it.positionInRoot().y },
                    exactCode = exactCode,
                    onExactChange = onExactChange,
                    codeQuery = codeQuery,
                    onCodeQueryChange = { onCodeQueryChange(it.safeTextInput(100)) },
                    filteredCount = rows.size,
                    totalCount = scopedItems.size
                )
                if (rows.isEmpty()) {
                    Text(
                        LocalizationManager.t(if (scopedItems.isNotEmpty() && normalizedQuery.isNotBlank()) "payment_code_no_match" else "payment_monitoring_empty_scope"),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        if (maxWidth < 600.dp) {
                            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    InlineOptionPicker(
                                        options = PaymentMonitoringSort.entries.toList(), selected = sort,
                                        prompt = LocalizationManager.t("documents_sort"),
                                        itemLabel = { LocalizationManager.t(it.labelKey) },
                                        onSelect = { if (it != sort) selectSort(it) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    oms.components.MobileSortDirectionButton(ascending) { selectSort(sort) }
                                }
                                visibleRows.forEach { item ->
                                    MobileMonitoringItem(item, sort, onFindPayments = onFindPayments)
                                }
                                MobileMonitoringItem(totals, sort, total = true)
                            }
                        } else {
                            val paymentHover = rememberTableRowHover(visibleRows)
                            val density = LocalDensity.current
                            val rowHeights = remember(visibleRows, density) {
                                List(visibleRows.size) { mutableStateOf(0) }
                            }
                            oms.components.ScrollableTable(
                                modifier = Modifier.fillMaxWidth(),
                                pinnedStartWidth = 130.dp,
                                pinnedStartHeader = { PaymentMonitoringHeaderCell("subproject_code", 130.dp, PaymentMonitoringSort.Code, sort, ascending, ::selectSort) },
                                pinnedStartContent = {
                                    visibleRows.forEachIndexed { index, row ->
                                        val heightPx = rowHeights[index].value
                                        Row(
                                            Modifier.width(130.dp)
                                                .then(if (heightPx > 0) Modifier.height(with(density) { heightPx.toDp() }) else Modifier)
                                                .tableRowHover(paymentHover[index])
                                                .padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) { MonitoringCodeLink(row.code, onFindPayments) }
                                        HorizontalDivider()
                                    }
                                    Row(Modifier.width(130.dp).height(44.dp).background(MaterialTheme.colorScheme.surfaceContainerLow),
                                        verticalAlignment = Alignment.CenterVertically) { PaymentMonitoringTotalLabel(130.dp) }
                                    HorizontalDivider()
                                },
                                header = { PaymentMonitoringHeader(sort, ascending, ::selectSort) }
                            ) {
                                visibleRows.forEachIndexed { index, row ->
                                    Box(Modifier.tableRowHover(paymentHover[index]).onSizeChanged {
                                        rowHeights[index].value = it.height
                                    }) { PaymentMonitoringRow(row, onFindPayments) }
                                    HorizontalDivider()
                                }
                                PaymentMonitoringRow(totals, onFindPayments, heading = true)
                                HorizontalDivider()
                            }
                        }
                    }
                    PaymentTablePagination(safePage, pageCount, rows.size, pageSize,
                        onNavigate = { onScrollToSection(searchTop) },
                        onPageSize = { page = oms.components.pageAfterResize(safePage, pageSize, it); pageSize = it }, onPage = { page = it })
                }
                var registerTop by remember { mutableStateOf(0f) }
                Column(Modifier.fillMaxWidth().onGloballyPositioned {
                    registerTop = it.positionInRoot().y
                    onRegisterPosition(registerTop)
                },
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PaymentMonitoringTransactionTable(scopePaymentTransactions(snapshot.transactions, projects, context), selectedMonth, exactCode, codeQuery,
                        onReturnToSearch = { onScrollToSection(searchTop) },
                        onReturnToRegister = { onScrollToSection(registerTop) },
                        title = paymentMonitoringTitle(context.copy(month = selectedMonth ?: context.month), projects, codeQuery, includePeriod = true),
                        resetRevision = resetRevision)
                }
            }
        }
    }
}

/** Cumulative indicators have no period/purpose grain; only transaction captions include those cuts. */
private fun paymentMonitoringTitle(
    context: PaymentMonitoringScope,
    projects: List<PaymentProjectContext>,
    codeQuery: String,
    includePeriod: Boolean = false
): String = buildList {
    add(LocalizationManager.t(if (includePeriod) "payment_register_title" else "payment_monitoring_title"))
    context.region?.let { add(localizedUkraineRegion(it)) }
    context.tranche?.let { add("${LocalizationManager.t("tranche")} ${it.financialTrancheCode()}") }
    val projectCode = projects.firstOrNull { it.uuid == context.subproject }?.code
    projectCode?.let(::add)
    codeQuery.trim().takeIf { it.isNotEmpty() && !it.equals(projectCode, ignoreCase = true) }
        ?.let { add("${LocalizationManager.t("subproject_code")}: $it") }
    if (includePeriod) {
        if (context.month != null) add("${context.month.toMonthName()} ${context.month.take(4)}")
        else context.year?.let { add(it.toString()) }
        context.purpose?.let { add(LocalizationManager.t("payment_purpose_$it")) }
    }
}.joinToString(" · ")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PaymentMonitoringCodeSearch(
    modifier: Modifier,
    exactCode: Boolean,
    onExactChange: (Boolean) -> Unit,
    codeQuery: String,
    onCodeQueryChange: (String) -> Unit,
    filteredCount: Int,
    totalCount: Int
) {
    val shown = oms.components.formatGroupedNumber(filteredCount.toLong())
    val total = oms.components.formatGroupedNumber(totalCount.toLong())
    val description = LocalizationManager.t("payment_monitoring_filtered_count")
        .replace("{shown}", shown).replace("{total}", total)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val compact = maxWidth < 480.dp
        val fieldWidth = when {
            maxWidth < 260.dp -> maxWidth
            compact -> (maxWidth - 92.dp).coerceAtMost(240.dp)
            else -> 240.dp
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            oms.components.WorkspaceSearchField(
                value = codeQuery,
                onValueChange = onCodeQueryChange,
                label = LocalizationManager.t("subproject_code"),
                modifier = Modifier.width(fieldWidth)
            )
            if (codeQuery.isNotBlank()) {
                oms.components.WorkspaceFilterChip(
                    selected = exactCode,
                    onClick = { onExactChange(!exactCode) },
                    label = { Text(LocalizationManager.t("payment_exact_match")) },
                    leadingIcon = if (exactCode) {
                        { Icon(Icons.Default.Check, null, Modifier.size(16.dp)) }
                    } else null
                )
            }
            Text(
                if (compact) "$shown / $total" else description,
                modifier = Modifier.clearAndSetSemantics { contentDescription = description },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Nulls consistently remain at the end in both ascending and descending views. */
private fun compareOptionalNumber(left: Double?, right: Double?, ascending: Boolean): Int = when {
    left == null && right == null -> 0
    left == null -> 1
    right == null -> -1
    else -> left.compareTo(right).let { if (ascending) it else -it }
}

private fun compareOptionalInt(left: Int?, right: Int?, ascending: Boolean): Int = when {
    left == null && right == null -> 0
    left == null -> 1
    right == null -> -1
    else -> left.compareTo(right).let { if (ascending) it else -it }
}

private fun compareText(left: String, right: String, ascending: Boolean): Int =
    left.lowercase().compareTo(right.lowercase()).let { if (ascending) it else -it }

private fun compareOptionalText(left: String?, right: String?, ascending: Boolean): Int = when {
    left.isNullOrBlank() && right.isNullOrBlank() -> 0
    left.isNullOrBlank() -> 1
    right.isNullOrBlank() -> -1
    else -> compareText(left, right, ascending)
}

@Composable
private fun rememberFinancialTextOrder(ascending: Boolean): Comparator<String> {
    val language = LocalizationManager.currentLanguage
    val order = remember(language) {
        oms.components.registryTextOrder(if (language == oms.localization.Language.EN) "en" else "uk-UA")
    }
    return remember(order, ascending) {
        val direction = if (ascending) order else order.reversed()
        compareBy(nullsLast(direction)) { code: String -> code.trim().takeIf(String::isNotBlank) }
    }
}

private fun comparePaymentMonitoringRows(
    left: ApiPaymentMonitoringItem,
    right: ApiPaymentMonitoringItem,
    sort: PaymentMonitoringSort,
    ascending: Boolean,
    codeOrder: Comparator<String>
): Int = when (sort) {
    PaymentMonitoringSort.Code -> codeOrder.compare(left.code, right.code)
    PaymentMonitoringSort.Total -> compareOptionalNumber(left.totalInvestmentUah, right.totalInvestmentUah, ascending)
    PaymentMonitoringSort.Eib -> compareOptionalNumber(left.eibInvestmentUah, right.eibInvestmentUah, ascending)
    PaymentMonitoringSort.Local -> compareOptionalNumber(left.localCoFinancingUah, right.localCoFinancingUah, ascending)
    PaymentMonitoringSort.PaidAndInProgress -> compareOptionalNumber(left.paidAndInProgressUah, right.paidAndInProgressUah, ascending)
    PaymentMonitoringSort.Paid -> compareOptionalNumber(left.paidUah, right.paidUah, ascending)
    PaymentMonitoringSort.Remaining -> compareOptionalNumber(left.remainingUah, right.remainingUah, ascending)
    PaymentMonitoringSort.PlannedShare -> compareOptionalNumber(left.plannedEibSharePct, right.plannedEibSharePct, ascending)
    PaymentMonitoringSort.FactualShare -> compareOptionalNumber(left.factualEibSharePct, right.factualEibSharePct, ascending)
    PaymentMonitoringSort.Compliance -> compareOptionalText(left.eibShareCompliance, right.eibShareCompliance, ascending)
}

private fun comparePaymentTransactions(
    left: ApiPaymentMonitoringTransaction,
    right: ApiPaymentMonitoringTransaction,
    sort: PaymentMonitoringTransactionSort,
    ascending: Boolean,
    codeOrder: Comparator<String>
): Int = when (sort) {
    PaymentMonitoringTransactionSort.Date -> compareText(left.paymentDate, right.paymentDate, ascending)
    PaymentMonitoringTransactionSort.Code -> codeOrder.compare(left.code, right.code)
    PaymentMonitoringTransactionSort.Tranche -> compareOptionalInt(left.batchId, right.batchId, ascending)
    PaymentMonitoringTransactionSort.Uah -> compareOptionalNumber(left.amountUah, right.amountUah, ascending)
    PaymentMonitoringTransactionSort.Eur -> compareOptionalNumber(left.amountEur, right.amountEur, ascending)
}

/**
 * The source worksheet contains the auditable transactions behind the monthly
 * chart.  It is shown below the cumulative register and follows a month click
 * from the Dashboard without converting those rows into editable documents.
 */
@Composable
private fun PaymentMonitoringTransactionTable(
    transactions: List<ApiPaymentMonitoringTransaction>,
    selectedMonth: String?,
    exactCode: Boolean,
    codeQuery: String,
    title: String,
    onReturnToSearch: () -> Unit,
    onReturnToRegister: () -> Unit,
    resetRevision: Int
) {
    var sort by rememberTableSetting("financial.transactions.sort", PaymentMonitoringTransactionSort.Date) { PaymentMonitoringTransactionSort.valueOf(it) }
    var ascending by rememberTableSetting("financial.transactions.ascending", true) { it.toBooleanStrict() }
    var page by remember(transactions, selectedMonth, resetRevision) { mutableStateOf(0) }
    fun selectSort(column: PaymentMonitoringTransactionSort) {
        if (sort == column) ascending = !ascending else { sort = column; ascending = true }
        page = 0
    }
    val normalizedQuery = codeQuery.trim().lowercase()
    val scopedTransactions = remember(transactions, selectedMonth) {
        transactions.filter { row -> selectedMonth == null || row.paymentDate.startsWith(selectedMonth) }
    }
    val filteredRows = remember(scopedTransactions, normalizedQuery, exactCode) {
        scopedTransactions.filter { row ->
            if (exactCode) row.code.trim().equals(normalizedQuery, ignoreCase = true)
            else normalizedQuery.isBlank() || row.code.lowercase().contains(normalizedQuery)
        }
    }
    val codeOrder = rememberFinancialTextOrder(ascending)
    val rows = remember(filteredRows, sort, ascending, codeOrder) {
        filteredRows.sortedWith { left, right -> comparePaymentTransactions(left, right, sort, ascending, codeOrder) }
    }
    val totals = remember(filteredRows) { paymentTransactionTotals(filteredRows) }
    LaunchedEffect(normalizedQuery, exactCode, selectedMonth) { page = 0 }
    if (transactions.isEmpty() && normalizedQuery.isBlank()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val totalsMaxWidth = maxWidth * 0.5f
        val showTotals = rows.size > 8 && maxWidth >= 900.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (showTotals) {
                oms.components.ExpandableTableText(
                    title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 2
                )
            } else {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            }
            if (showTotals) {
                val amounts = listOfNotNull(
                    totals.amountUah?.toMoney(LocalizationManager.currencyLabel("UAH")),
                    totals.amountEur?.toMoney("EUR")
                )
                if (amounts.isNotEmpty()) {
                    oms.components.OmsTooltipBox(
                        modifier = Modifier.widthIn(max = totalsMaxWidth),
                        tooltip = { Text(LocalizationManager.t("table_totals_hint")) }
                    ) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(LocalizationManager.t("table_total"), style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                @OptIn(ExperimentalLayoutApi::class)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    amounts.forEach { amount ->
                                        Text(
                                            amount.replace(' ', '\u00A0'),
                                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            val backLabel = LocalizationManager.t("payment_back_to_search")
            oms.components.OmsTooltipBox(tooltip = { Text(backLabel) }) {
                oms.components.WorkspaceIconButton(onClick = onReturnToSearch, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.KeyboardArrowUp, backLabel, Modifier.size(20.dp))
                }
            }
        }
    }
    if (rows.isEmpty()) {
        Text(
            LocalizationManager.t(if (scopedTransactions.isNotEmpty() && normalizedQuery.isNotBlank()) "payment_code_no_match" else "no_payments"),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    var pageSize by rememberTablePageSize("financial.transactions")
    val pageCount = if (rows.isEmpty()) 1 else (rows.size - 1) / pageSize + 1
    val safePage = page.coerceIn(0, pageCount - 1)
    val visibleRows = rows.drop(safePage * pageSize).take(pageSize)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 600.dp) {
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    InlineOptionPicker(
                        options = PaymentMonitoringTransactionSort.entries.toList(),
                        selected = sort,
                        prompt = LocalizationManager.t("documents_sort"),
                        onSelect = { if (it != sort) selectSort(it) },
                        itemLabel = {
                            when (it) {
                                PaymentMonitoringTransactionSort.Date -> LocalizationManager.t("date")
                                PaymentMonitoringTransactionSort.Code -> LocalizationManager.t("subproject_code")
                                PaymentMonitoringTransactionSort.Tranche -> LocalizationManager.t("tranche")
                                PaymentMonitoringTransactionSort.Uah -> LocalizationManager.currencyLabel("UAH")
                                PaymentMonitoringTransactionSort.Eur -> "EUR"
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                    oms.components.MobileSortDirectionButton(ascending) { selectSort(sort) }
                }
                visibleRows.forEach { row ->
                    val tranche = row.batchId?.let { if (it == 8) "A" else "B" } ?: "—"
                    Column(Modifier.fillMaxWidth().padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(row.code, style = MaterialTheme.typography.titleSmall)
                        Text("${row.paymentDate.toOmsDate()} · ${LocalizationManager.t("tranche")} $tranche",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        MobilePaymentAmounts(row.amountUah.asUahTableValue(), row.amountEur?.formatUiAmount() ?: "—")
                    }
                    HorizontalDivider()
                }
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(LocalizationManager.t("table_total"), style = MaterialTheme.typography.titleSmall)
                    MobilePaymentAmounts(totals.amountUah.asUahTableValue(), totals.amountEur.asUahTableValue())
                }
            }
        } else {
            val tableWidth = maxWidth
            val extra = tableWidth - 600.dp
            val dateWidth = 110.dp + extra * 0.15f
            val codeWidth = 160.dp + extra * 0.30f
            val trancheWidth = 90.dp + extra * 0.10f
            val uahWidth = 130.dp + extra * 0.23f
            val eurWidth = tableWidth - dateWidth - codeWidth - trancheWidth - uahWidth
            oms.components.ScrollableTable(
                modifier = Modifier.fillMaxWidth(),
                header = {
                    Row(Modifier.width(tableWidth)) {
                        PaymentSourceHeader(LocalizationManager.t("date"), dateWidth, PaymentMonitoringTransactionSort.Date, sort, ascending, ::selectSort)
                        PaymentSourceHeader(LocalizationManager.t("subproject_code"), codeWidth, PaymentMonitoringTransactionSort.Code, sort, ascending, ::selectSort)
                        PaymentSourceHeader(LocalizationManager.t("tranche"), trancheWidth, PaymentMonitoringTransactionSort.Tranche, sort, ascending, ::selectSort)
                        PaymentSourceHeader(LocalizationManager.currencyLabel("UAH"), uahWidth, PaymentMonitoringTransactionSort.Uah, sort, ascending, ::selectSort, true)
                        PaymentSourceHeader("EUR", eurWidth, PaymentMonitoringTransactionSort.Eur, sort, ascending, ::selectSort, true)
                    }
                }
            ) {
                visibleRows.forEach { row ->
                    Row(Modifier.width(tableWidth).tableRowHover().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        PaymentMonitoringCell(row.paymentDate.toOmsDate(), dateWidth)
                        PaymentMonitoringCell(row.code, codeWidth)
                        PaymentMonitoringCell(row.batchId?.let { if (it == 8) "A" else "B" } ?: "—", trancheWidth)
                        PaymentMonitoringCell(row.amountUah.asUahTableValue(), uahWidth, numeric = true)
                        PaymentMonitoringCell(row.amountEur?.formatUiAmount() ?: "—", eurWidth, numeric = true)
                    }
                    HorizontalDivider()
                }
                Row(Modifier.width(tableWidth).height(44.dp).background(MaterialTheme.colorScheme.surfaceContainerLow),
                    verticalAlignment = Alignment.CenterVertically) {
                    PaymentMonitoringTotalLabel(dateWidth)
                    PaymentMonitoringCell("—", codeWidth, heading = true)
                    PaymentMonitoringCell("—", trancheWidth, heading = true)
                    PaymentMonitoringCell(totals.amountUah.asUahTableValue(), uahWidth, heading = true, numeric = true)
                    PaymentMonitoringCell(totals.amountEur.asUahTableValue(), eurWidth, heading = true, numeric = true)
                }
                HorizontalDivider()
            }
        }
    }
    PaymentTablePagination(safePage, pageCount, rows.size, pageSize,
        onNavigate = onReturnToRegister,
        onPageSize = { page = oms.components.pageAfterResize(safePage, pageSize, it); pageSize = it }, onPage = { page = it })
}

@Composable
private fun MobilePaymentAmounts(uah: String, eur: String) {
    val local = "$uah ${LocalizationManager.currencyLabel("UAH")}"
    val euro = "$eur EUR"
    val style = MaterialTheme.typography.labelLarge
    val end = androidx.compose.ui.text.style.TextAlign.End
    androidx.compose.ui.layout.Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            Text(local, style = style, textAlign = end)
            Text(euro, style = style, textAlign = end, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    ) { amounts, constraints ->
        val width = constraints.maxWidth
        val half = ((width - 12.dp.roundToPx()) / 2).coerceAtLeast(0)
        val stacked = amounts.any { it.maxIntrinsicWidth(androidx.compose.ui.unit.Constraints.Infinity) > half }
        val cellWidth = if (stacked) width else half
        val cells = amounts.map { it.measure(androidx.compose.ui.unit.Constraints.fixedWidth(cellWidth)) }
        val gap = 4.dp.roundToPx()
        val height = if (stacked) cells[0].height + gap + cells[1].height else maxOf(cells[0].height, cells[1].height)
        layout(width, height) {
            cells[0].placeRelative(0, 0)
            cells[1].placeRelative(width - cellWidth, if (stacked) cells[0].height + gap else 0)
        }
    }
}

@Composable
private fun PaymentSourceHeader(
    title: String,
    width: androidx.compose.ui.unit.Dp,
    column: PaymentMonitoringTransactionSort,
    sort: PaymentMonitoringTransactionSort,
    ascending: Boolean,
    onSort: (PaymentMonitoringTransactionSort) -> Unit,
    numeric: Boolean = false
) = SortableTableHeader(title, sort == column, ascending, { onSort(column) }, Modifier.width(width), numeric = numeric)

@Composable
private fun PaymentMonitoringHeader(
    sort: PaymentMonitoringSort,
    ascending: Boolean,
    selectSort: (PaymentMonitoringSort) -> Unit
) {
    Row(Modifier.width(1_565.dp)) {
        PaymentMonitoringHeaderCell("subproject_code", 130.dp, PaymentMonitoringSort.Code, sort, ascending, selectSort)
        PaymentMonitoringHeaderCell("payment_monitoring_total_cost", 165.dp, PaymentMonitoringSort.Total, sort, ascending, selectSort, true)
        PaymentMonitoringHeaderCell("payment_monitoring_eib_cost", 180.dp, PaymentMonitoringSort.Eib, sort, ascending, selectSort, true)
        PaymentMonitoringHeaderCell("payment_monitoring_local_cost", 170.dp, PaymentMonitoringSort.Local, sort, ascending, selectSort, true)
        PaymentMonitoringHeaderCell("payment_monitoring_paid_progress", 190.dp, PaymentMonitoringSort.PaidAndInProgress, sort, ascending, selectSort, true)
        PaymentMonitoringHeaderCell("payment_monitoring_paid", 150.dp, PaymentMonitoringSort.Paid, sort, ascending, selectSort, true)
        PaymentMonitoringHeaderCell("remaining", 160.dp, PaymentMonitoringSort.Remaining, sort, ascending, selectSort, true)
        PaymentMonitoringHeaderCell("payment_monitoring_eib_planned", 130.dp, PaymentMonitoringSort.PlannedShare, sort, ascending, selectSort, true)
        PaymentMonitoringHeaderCell("payment_monitoring_eib_factual", 130.dp, PaymentMonitoringSort.FactualShare, sort, ascending, selectSort, true)
        PaymentMonitoringHeaderCell("payment_monitoring_eib_compliance", 160.dp, PaymentMonitoringSort.Compliance, sort, ascending, selectSort)
    }
}

@Composable
private fun MobileMonitoringItem(
    item: oms.data.ApiPaymentMonitoringItem,
    sort: PaymentMonitoringSort,
    total: Boolean = false,
    onFindPayments: ((String) -> Unit)? = null
) {
    var expanded by remember(item.code, total) { mutableStateOf(false) }
    val title = if (total) LocalizationManager.t("table_total") else item.code
    val action = LocalizationManager.t(if (expanded) "collapse" else "expand")
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (total) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(Modifier.fillMaxWidth().clickable(onClickLabel = action) { expanded = !expanded }
            .padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Icon(if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    null, Modifier.size(20.dp))
            }
            for (field in PaymentMonitoringSort.entries) {
                if (field == PaymentMonitoringSort.Code) continue
                if (!expanded && field != sort && field != PaymentMonitoringSort.Total &&
                    field != PaymentMonitoringSort.Paid && field != PaymentMonitoringSort.Remaining) continue
                val value = when (field) {
                    PaymentMonitoringSort.Code -> item.code
                    PaymentMonitoringSort.Total -> item.totalInvestmentUah.asUahTableValue()
                    PaymentMonitoringSort.Eib -> item.eibInvestmentUah.asUahTableValue()
                    PaymentMonitoringSort.Local -> item.localCoFinancingUah.asUahTableValue()
                    PaymentMonitoringSort.PaidAndInProgress -> item.paidAndInProgressUah.asUahTableValue()
                    PaymentMonitoringSort.Paid -> item.paidUah.asUahTableValue()
                    PaymentMonitoringSort.Remaining -> item.remainingUah.asUahTableValue()
                    PaymentMonitoringSort.PlannedShare -> item.plannedEibSharePct.asPercent()
                    PaymentMonitoringSort.FactualShare -> item.factualEibSharePct.asPercent()
                    PaymentMonitoringSort.Compliance -> item.eibShareCompliance.asReadableComplianceStatus()
                }
                val label = LocalizationManager.t(field.labelKey).removeSuffix(", %")
                val selected = field == sort
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top) {
                    Text(label, Modifier.weight(1f),
                        style = if (selected) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodySmall,
                        color = if (selected && !total) MaterialTheme.colorScheme.primary else androidx.compose.material3.LocalContentColor.current)
                    Text(value, Modifier.widthIn(max = 148.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected || total) FontWeight.Bold else FontWeight.Medium)
                }
            }
            if (expanded && onFindPayments != null && item.code.isNotBlank()) {
                oms.components.WorkspaceOutlinedButton(
                    onClick = { onFindPayments(item.code) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(LocalizationManager.t("payment_register_title"))
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun MonitoringCodeLink(code: String, onFindPayments: (String) -> Unit) {
    if (code.isBlank()) {
        PaymentMonitoringCell(code, 130.dp)
        return
    }
    val action = "${LocalizationManager.t("payment_register_title")} - $code"
    oms.components.OmsTooltipBox(modifier = Modifier.width(130.dp), tooltip = { Text(action) }) {
        Row(
            Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand)
                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = action) {
                    onFindPayments(code)
                }.padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                code, Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
            Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun PaymentMonitoringRow(
    row: oms.data.ApiPaymentMonitoringItem,
    onFindPayments: (String) -> Unit,
    heading: Boolean = false
) {
    Row(Modifier.width(1_565.dp).then(if (heading) Modifier.height(44.dp).background(MaterialTheme.colorScheme.surfaceContainerLow)
        else Modifier.padding(vertical = 4.dp)), verticalAlignment = Alignment.CenterVertically) {
        if (heading) PaymentMonitoringTotalLabel(130.dp) else MonitoringCodeLink(row.code, onFindPayments)
        PaymentMonitoringCell(row.totalInvestmentUah.asUahTableValue(), 165.dp, heading, numeric = true)
        PaymentMonitoringCell(row.eibInvestmentUah.asUahTableValue(), 180.dp, heading, numeric = true)
        PaymentMonitoringCell(row.localCoFinancingUah.asUahTableValue(), 170.dp, heading, numeric = true)
        PaymentMonitoringCell(row.paidAndInProgressUah.asUahTableValue(), 190.dp, heading, numeric = true)
        PaymentMonitoringCell(row.paidUah.asUahTableValue(), 150.dp, heading, numeric = true)
        PaymentMonitoringCell(row.remainingUah.asUahTableValue(), 160.dp, heading, numeric = true)
        PaymentMonitoringCell(row.plannedEibSharePct.asPercent(), 130.dp, heading, numeric = true)
        PaymentMonitoringCell(row.factualEibSharePct.asPercent(), 130.dp, heading, numeric = true)
        PaymentMonitoringCell(row.eibShareCompliance.asReadableComplianceStatus(), 160.dp, heading)
    }
}

@Composable
private fun PaymentMonitoringHeaderCell(
    labelKey: String,
    width: androidx.compose.ui.unit.Dp,
    column: PaymentMonitoringSort,
    sort: PaymentMonitoringSort,
    ascending: Boolean,
    selectSort: (PaymentMonitoringSort) -> Unit,
    numeric: Boolean = false
) {
    SortableTableHeader(
        title = LocalizationManager.t(labelKey),
        selected = sort == column,
        ascending = ascending,
        onClick = { selectSort(column) },
        modifier = Modifier.width(width),
        numeric = numeric,
        // Payment-monitoring captions are intentionally explicit.  Give the
        // header an extra line rather than truncating their meaning.
        height = 96.dp,
        maxLines = 5
    )
}

@Composable
private fun PaymentMonitoringTotalLabel(width: androidx.compose.ui.unit.Dp) {
    oms.components.OmsTooltipBox(tooltip = { Text(LocalizationManager.t("table_totals_hint")) }) {
        PaymentMonitoringCell(LocalizationManager.t("table_total"), width, heading = true)
    }
}

@Composable
private fun PaymentMonitoringCell(
    value: String,
    width: androidx.compose.ui.unit.Dp,
    heading: Boolean = false,
    numeric: Boolean = false
) {
    val style = if (heading) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodySmall
    Text(
        value,
        modifier = Modifier.width(width).padding(horizontal = 6.dp),
        style = if (numeric) style.copy(fontFeatureSettings = "tnum") else style,
        textAlign = if (numeric) androidx.compose.ui.text.style.TextAlign.End else androidx.compose.ui.text.style.TextAlign.Start,
        fontWeight = if (heading) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = if (heading) 3 else 2
    )
}

/** The column header already identifies these values as UAH. */
private fun Double?.asUahTableValue(): String = this?.let(Double::formatUiAmount) ?: "—"
private fun Double?.asPercent(): String = this?.let { "${it.formatUiAmount()}%" } ?: "—"

/** Imported workbook statuses may start with emoji that are not supported by every browser font. */
private fun String?.asReadableComplianceStatus(): String = this
    ?.replace("✓", "")
    ?.replace("✅", "")
    ?.replace("🔴", "")
    ?.trim()
    ?.takeIf(String::isNotBlank)
    ?: "—"

private fun paymentPurposeLabel(recordType: String, purpose: String): String? {
    if (recordType != "payment" && recordType != "advance") return null
    val labelKey = when (purpose) {
        "equipment" -> "payment_purpose_equipment"
        "technical_supervision" -> "payment_purpose_technical_supervision"
        "engineer_consultant" -> "payment_purpose_engineer_consultant"
        else -> "payment_purpose_works"
    }
    return LocalizationManager.t(labelKey)
}

@Composable
private fun FinancialPaymentPurposeBadge(recordType: String, purpose: String) {
    val label = paymentPurposeLabel(recordType, purpose)
    if (label == null) {
        Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        oms.components.OmsBadge(label, oms.theme.paymentPurposeColor(purpose))
    }
}

@Composable
private fun FinancialAccessDenied() {
    Box(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        contentAlignment = androidx.compose.ui.Alignment.Center
    ) {
        Card(Modifier.widthIn(max = 520.dp)) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(LocalizationManager.t("access_restricted"), style = MaterialTheme.typography.headlineSmall)
                Text(LocalizationManager.t("financial_access_restricted"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private fun Double.toMoney(currency: String): String = "${formatUiAmount()} $currency"

/** Locale-independent formatter that also works in Kotlin/Wasm. */
private fun Double.formatUiAmount(): String {
    val scaled = (this * 100).roundToLong()
    val sign = if (scaled < 0) "-" else ""
    val absolute = kotlin.math.abs(scaled)
    val whole = absolute / 100
    val fraction = absolute % 100
    val groupedWhole = whole.toString().reversed().chunked(3).joinToString(" ").reversed()
    return if (fraction == 0L) "$sign$groupedWhole" else "$sign$groupedWhole,${fraction.toString().padStart(2, '0').trimEnd('0')}"
}

@Composable
private fun PaymentTablePagination(
    page: Int, pageCount: Int, total: Int, pageSize: Int,
    onNavigate: () -> Unit, onPageSize: (Int) -> Unit, onPage: (Int) -> Unit
) {
    oms.components.AdaptivePagination(sizeControls = {
        oms.components.PageSizePicker(pageSize, { size ->
            if (size != pageSize) {
                onPageSize(size)
                onNavigate()
            }
        }, allowAll = false)
    }, navigation = {
        oms.components.PageNavigation(
            currentPage = page,
            pageCount = pageCount,
            summary = oms.components.pageSummary(page, pageCount, pageSize, total),
            onPage = { next ->
                onPage(next)
                onNavigate()
            }
        )
    })
}

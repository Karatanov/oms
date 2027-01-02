package oms.screens

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester

import oms.components.rememberTableSetting
import oms.components.rememberTablePageSize

import oms.data.WorkspaceBrand
import oms.components.PageArrow
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import oms.data.ApiProcurementRecord
import oms.data.ApiDashboardMetric
import oms.data.OmsApiClient
import oms.data.ProjectRepository
import oms.components.TableActionIconButton
import oms.components.SortableTableHeader
import oms.components.InlineOptionPicker
import oms.components.WasmSafeOverlay
import oms.components.toOmsDate
import oms.components.localizedUkraineRegion
import oms.components.optionSearchTerms
import oms.components.safeTextInput
import oms.model.localizedName
import oms.localization.Language
import oms.localization.LocalizationManager
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString
import kotlin.js.JsName
import kotlin.time.TimeSource

@JsName("openProcurementWorkbookUpload")
external fun openProcurementWorkbookUpload(onComplete: (String, String) -> Unit)

@JsName("openGoogleProcurementRefresh")
external fun openGoogleProcurementRefresh(onComplete: (String, String) -> Unit)

@JsName("omsGoogleWorkbookUrl")
external fun googleSourceWorkbookUrl(target: String): String

private val procurementSourceWorkbookUrl get() = googleSourceWorkbookUrl("procurement")

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun ProcurementScreen(
    canManageProcurements: Boolean,
    requestedStatusFilter: String? = null,
    requestedTrancheFilter: Int? = null,
    onRequestedStatusFilterConsumed: () -> Unit = {}
) {
    var search by rememberTableSetting("procurement.search", "") { it }
    var trancheFilter by rememberTableSetting<Int?>("procurement.tranche", null) { if (it.isEmpty()) null else it.toInt().also { value -> require(value in 8..9) } }
    var oblastFilter by rememberTableSetting<String?>("procurement.oblast", null) { it.takeIf(String::isNotEmpty) }
    var subprojectFilter by rememberTableSetting<String?>("procurement.subproject", null) { it.takeIf(String::isNotEmpty) }
    var contractTypeFilter by rememberTableSetting<String?>("procurement.type", null) { it.takeIf(String::isNotEmpty) }
    var procurementMethodFilter by rememberTableSetting<String?>("procurement.method", null) { it.takeIf(String::isNotEmpty) }
    var statusFilter by rememberTableSetting<String?>("procurement.status", null) { it.takeIf(String::isNotEmpty) }
    var signedContractMonthFilter by rememberTableSetting<String?>("procurement.month", null) { it.takeIf(String::isNotEmpty) }
    var records by remember { mutableStateOf<List<ApiProcurementRecord>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    oms.navigation.ReportRouteReadiness(records == null && loadError == null, loadError != null)
    var reloadKey by remember { mutableStateOf(0) }
    var refreshConfirmationOpen by remember { mutableStateOf(false) }
    var refreshJob by remember { mutableStateOf<oms.data.ApiProcurementRefresh?>(null) }
    var refreshElapsedSeconds by remember { mutableStateOf(0) }
    var registryRefreshMessage by remember { mutableStateOf<String?>(null) }
    var pageSize by rememberTablePageSize("procurement")
    var currentPage by remember { mutableStateOf(0) }
    var sortColumnIndex by rememberTableSetting("procurement.sort", 0) { it.toInt().also { index -> require(index >= 0) } }
    var sortAscending by rememberTableSetting("procurement.ascending", true) { it.toBooleanStrict() }
    val scope = rememberCoroutineScope()
    val refreshUriHandler = LocalUriHandler.current
    val contentScrollState = rememberScrollState()
    var tableTopInRootPx by remember { mutableStateOf(0f) }
    val tableTopPaddingPx = with(LocalDensity.current) { 24.dp.toPx() }
    var chartDrilldownPending by remember { mutableStateOf(false) }
    fun applyChartFilter(status: String, month: String? = null, contractType: String? = null) {
        // Charts describe the tranche, not an old local search/column selection.
        val next = ProcurementTableFilters(search, oblastFilter, subprojectFilter, procurementMethodFilter,
            statusFilter, signedContractMonthFilter, contractTypeFilter).forChart(status, month, contractType)
        search = next.search; oblastFilter = next.oblast; subprojectFilter = next.subproject; procurementMethodFilter = next.method
        statusFilter = next.status; signedContractMonthFilter = next.month; contractTypeFilter = next.contractType
        currentPage = 0
        chartDrilldownPending = true
    }
    LaunchedEffect(requestedStatusFilter, requestedTrancheFilter) {
        requestedStatusFilter?.let {
            trancheFilter = requestedTrancheFilter?.let { tranche -> if (tranche == 1) 8 else 9 }
            applyChartFilter(it)
            onRequestedStatusFilterConsumed()
        } ?: requestedTrancheFilter?.let { trancheFilter = if (it == 1) 8 else 9 }
    }
    LaunchedEffect(chartDrilldownPending, records) {
        if (chartDrilldownPending && records != null) {
            withFrameNanos { }
            contentScrollState.animateScrollTo(
                (contentScrollState.value + tableTopInRootPx - tableTopPaddingPx).toInt()
                    .coerceIn(0, contentScrollState.maxValue)
            )
            chartDrilldownPending = false
        }
    }
    LaunchedEffect(reloadKey) {
        loadError = null
        runCatching { OmsApiClient.procurements() }
            .onSuccess { records = it.sortedWith(compareBy({ record -> record.batchId }, { record -> record.id })) }
            .onFailure { loadError = LocalizationManager.t("procurement_load_error") }
    }
    LaunchedEffect(refreshJob?.id) {
        val id = refreshJob?.id ?: return@LaunchedEffect
        refreshElapsedSeconds = 0
        val startedAt = TimeSource.Monotonic.markNow()
        while (refreshJob?.status in setOf("RUNNING", "CANCELLING")) {
            // The parser reports individual source columns. Poll a little more
            // frequently so a long XLSX import visibly advances rather than
            // appearing stuck at its initial percentage.
            delay(400)
            refreshElapsedSeconds = startedAt.elapsedNow().inWholeSeconds.toInt()
            runCatching { OmsApiClient.procurementRefresh(id) }
                .onSuccess { updated ->
                    refreshJob = updated
                    when (updated.status) {
                        "COMPLETED" -> {
                            ProjectRepository.invalidate()
                            reloadKey++
                            registryRefreshMessage = LocalizationManager.t("procurement_refresh_success")
                                .replace("{count}", updated.importedCount?.toString().orEmpty())
                                .replace("{links}", updated.contractLinksImported?.toString().orEmpty())
                        }
                        "FAILED" -> registryRefreshMessage = LocalizationManager.t("procurement_refresh_error")
                            .replace("{message}", updated.error.orEmpty())
                        "CANCELLED" -> registryRefreshMessage = LocalizationManager.t("procurement_refresh_cancelled")
                    }
                }
                .onFailure { error ->
                    refreshJob = refreshJob?.copy(status = "FAILED", error = error.message)
                    registryRefreshMessage = LocalizationManager.t("procurement_refresh_error").replace("{message}", error.message.orEmpty())
                }
        }
    }
    // The Subproject code is a map link, so retain the shared project snapshot
    // while the procurement registry is open. Refresh() is a no-op when it is
    // already present and therefore does not add another API request on return.
    LaunchedEffect(reloadKey) { ProjectRepository.refresh() }
    fun applySignedContractMonthFilter(month: String, contractType: String? = null) {
        applyChartFilter(procurementStatuses[3], month, contractType)
    }
    // A tranche is a page-level view, not merely a table filter: the two
    // procurement charts must describe precisely the same registry subset.
    val trancheRecords = records.orEmpty().filter { record ->
        trancheFilter == null || record.batchId == trancheFilter
    }
    val procurementStatusMetrics = records?.let {
        procurementStatuses.map { status ->
            val matching = trancheRecords.filter { sameProcurementStatus(it.purchaseStatus, status) }
            ApiDashboardMetric(
                status,
                matching.asSequence()
                    // The approved tracker assigns one current status to a
                    // Procurement ID; contract and lot rows must not turn
                    // that one procurement into multiple chart bars.
                    .map { it.procurementId ?: it.tenderId ?: it.id.toString() }
                    .distinct()
                    .count()
                    .toLong(),
                procurementChartSubprojectCodes(matching.map { it.subProjectId })
            )
        }
    }.orEmpty()
    val signedContractMetrics = trancheRecords
        .asSequence()
        .filter { sameProcurementStatus(it.purchaseStatus, procurementStatuses[3]) }
        .filter { oms.urp3.isWorksProcurementContract(it.sourceContractType) }
        .mapNotNull { record -> (record.contractDate ?: record.estimatedContractDate)?.takeIf { date -> date.length >= 7 }?.take(7)?.let { it to record } }
        .groupBy({ it.first }, { it.second })
        .map { (month, contracts) -> ApiDashboardMetric(month, contracts.size.toLong(), procurementChartSubprojectCodes(contracts.map { it.subProjectId })) }
        .sortedBy { it.label }
    // Keep the count chart and the monetary chart separate: a contract count
    // cannot be used as a proxy for the signed value, especially where TS/CSC
    // agreements are much smaller than Works contracts. The registry stores
    // the signed amount in UAH with VAT, which is the authoritative amount for
    // this procurement-only aggregation.
    val signedContractValueMetrics = trancheRecords
        .asSequence()
        .filter { sameProcurementStatus(it.purchaseStatus, procurementStatuses[3]) }
        .mapNotNull { record ->
            val month = (record.contractDate ?: record.estimatedContractDate)
                ?.takeIf { date -> date.length >= 7 }
                ?.take(7)
            val amount = if (WorkspaceBrand.legacySources) record.contractAmountUah else record.contractAmountEur
            if (month == null || amount == null || !amount.isFinite()) null
            else month to kotlin.math.round(amount * 100.0).toLong()
        }
        .groupBy({ it.first }, { it.second })
        .map { (month, amounts) -> oms.screens.MonthlyMoneyAmount(month, amounts.sum()) }
        .sortedBy { it.month }
    val signedContractCodesByMonth = trancheRecords
        .filter { sameProcurementStatus(it.purchaseStatus, procurementStatuses[3]) && (if (WorkspaceBrand.legacySources) it.contractAmountUah else it.contractAmountEur)?.isFinite() == true }
        .mapNotNull { record -> (record.contractDate ?: record.estimatedContractDate)?.takeIf { it.length >= 7 }?.take(7)?.let { it to record.subProjectId } }
        .groupBy({ it.first }, { it.second })
        .mapValues { (_, codes) -> "${LocalizationManager.t("subprojects")}:\n${procurementChartCodeLines(codes)}" }
    val hasColumnFilters = trancheFilter != null || oblastFilter != null ||
        subprojectFilter != null || contractTypeFilter != null || procurementMethodFilter != null ||
        statusFilter != null || signedContractMonthFilter != null
    val hasActiveFilters = search.isNotBlank() || hasColumnFilters
    fun resetFilters() {
        search = ""; trancheFilter = null; oblastFilter = null; subprojectFilter = null
        contractTypeFilter = null; procurementMethodFilter = null; statusFilter = null; signedContractMonthFilter = null
        currentPage = 0
        chartDrilldownPending = false
    }
    fun scrollBy(delta: Float) = scope.launch { contentScrollState.animateScrollBy(delta) }
    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .focusable()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.DirectionUp -> { scrollBy(-420f); true }
                    Key.DirectionDown -> { scrollBy(420f); true }
                    Key.PageUp -> { scrollBy(-720f); true }
                    Key.PageDown -> { scrollBy(720f); true }
                    Key.MoveHome -> { scope.launch { contentScrollState.animateScrollTo(0) }; true }
                    Key.MoveEnd -> { scope.launch { contentScrollState.animateScrollTo(contentScrollState.maxValue) }; true }
                    else -> false
                }
            }
            .verticalScroll(contentScrollState)
            .padding(oms.layout.workspacePadding())
    ) {
        oms.components.PageHeading(LocalizationManager.t("procurement_title"), Icons.Default.ShoppingCart) {
            oms.components.WorkspaceOutlinedButton(onClick = ::resetFilters, enabled = hasActiveFilters) {
                Text(LocalizationManager.t("reset_filters"))
            }
            if (canManageProcurements) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    oms.components.WorkspaceOutlinedButton(enabled = refreshJob?.status !in setOf("RUNNING", "CANCELLING"), onClick = {
                        error = null; registryRefreshMessage = null; refreshConfirmationOpen = true
                    }) {
                        Icon(Icons.Default.Refresh, null)
                        Spacer(Modifier.width(6.dp)); Text(LocalizationManager.t("refresh_procurement_registry"))
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(LocalizationManager.t("procurement_subtitle"), style = MaterialTheme.typography.bodyMedium)
        registryRefreshMessage?.let { message ->
            Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(16.dp))
        oms.components.AdaptiveChartRow(
            first = { MetricsListChart("procurement_status_chart", procurementStatusMetrics, compact = true,
                onItemClick = { applyChartFilter(it) }) },
            second = {
                MetricsChart(
                    "signed_construction_contracts",
                    "signed_construction_contracts_hint",
                    signedContractMetrics,
                    centerYearLabels = true,
                    compact = true,
                    onItemClick = { month -> applySignedContractMonthFilter(month, "W") }
                )
            }
        )
        Spacer(Modifier.height(8.dp))
        oms.screens.MonthlyMoneyChart(
            titleKey = "signed_contract_value_by_month",
            hintKey = "signed_contract_value_by_month_hint",
            payments = signedContractValueMetrics,
            currency = WorkspaceBrand.defaultCurrency,
            tooltipByMonth = signedContractCodesByMonth,
            onMonthClick = { month -> applySignedContractMonthFilter(month) }
        )
        Spacer(Modifier.height(4.dp))
        val searchTerms = remember(search) { search.optionSearchTerms() }
        val sortLanguage = LocalizationManager.currentLanguage
        val textOrder = remember(sortLanguage) {
            oms.components.registryTextOrder(if (sortLanguage == Language.EN) "en" else "uk-UA")
        }
        val candidates = records.orEmpty().filter { record ->
            (oblastFilter == null || record.oblastName == oblastFilter) &&
            (signedContractMonthFilter == null || (record.contractDate ?: record.estimatedContractDate)?.take(7) == signedContractMonthFilter) &&
            record.matchesProcurementSearch(searchTerms)
        }
        val counts = ProcurementFilterCounts()
        val visibleRecords = candidates.filter { record ->
            val matchesTranche = trancheFilter == null || record.batchId == trancheFilter
            val matchesProject = subprojectFilter == null || record.subProjectId == subprojectFilter
            if (!matchesTranche && !matchesProject) return@filter false
            val type = record.procurementTypeCode()
            val method = record.procurementMethod
            val matchesType = contractTypeFilter == null || type == contractTypeFilter
            val matchesMethod = procurementMethodFilter == null || method == procurementMethodFilter
            val matchesStatus = statusFilter?.let { sameProcurementStatus(record.purchaseStatus, it) } ?: true
            // Each menu previews replacing its own selection while retaining the other filters.
            if (matchesType && matchesMethod && matchesStatus) {
                if (matchesTranche) counts.projects.increment(record.subProjectId)
                if (matchesProject) counts.tranches.increment(record.batchId)
            }
            if (!matchesTranche || !matchesProject) return@filter false
            if (matchesMethod && matchesStatus && type != null) counts.types.increment(type)
            if (matchesType && matchesStatus && method != null) counts.methods.increment(method)
            if (matchesType && matchesMethod && !record.purchaseStatus.isNullOrBlank()) {
                counts.statuses.increment(LocalizationManager.procurementStatus(record.purchaseStatus.orEmpty()).lowercase())
            }
            matchesType && matchesMethod && matchesStatus
        }.sortedForRegistry(sortColumnIndex, sortAscending, textOrder)
        fun selectSort(columnIndex: Int) {
            currentPage = 0
            if (sortColumnIndex == columnIndex) sortAscending = !sortAscending
            else {
                sortColumnIndex = columnIndex
                sortAscending = true
            }
        }
        LaunchedEffect(search, trancheFilter, oblastFilter, subprojectFilter, contractTypeFilter, procurementMethodFilter, statusFilter, signedContractMonthFilter) { currentPage = 0 }
        val pageCount = if (visibleRecords.isEmpty() || pageSize == Int.MAX_VALUE) 1 else (visibleRecords.size + pageSize - 1) / pageSize
        if (currentPage >= pageCount) currentPage = (pageCount - 1).coerceAtLeast(0)
        val pageRecords = if (pageSize == Int.MAX_VALUE) visibleRecords else visibleRecords.drop(currentPage * pageSize).take(pageSize)
        val procurementPdfFilterSummary = buildList {
            search.takeIf(String::isNotBlank)?.let { add("${LocalizationManager.t("procurement_search")}: $it") }
            trancheFilter?.let { add("${LocalizationManager.t("tranche")}: ${if (it == 8 || it == 1) "A" else "B"}") }
            oblastFilter?.let { add("${LocalizationManager.t("region")}: $it") }
            subprojectFilter?.let { add("${LocalizationManager.t("proc_subproject_id")}: $it") }
            contractTypeFilter?.let { add("${LocalizationManager.t("type")}: ${procurementTypeLabel(it)}") }
            procurementMethodFilter?.let { add("${LocalizationManager.t("proc_method")}: ${LocalizationManager.procurementValue(it)}") }
            statusFilter?.let { add("${LocalizationManager.t("procurement_status")}: ${LocalizationManager.procurementStatus(it)}") }
            signedContractMonthFilter?.let { add("${LocalizationManager.t("signed_construction_contracts")}: $it") }
        }.joinToString(" · ")
        when {
            loadError != null -> oms.components.ContentState(loadError!!, error = true, onRetry = { reloadKey++ })
            records == null -> CircularProgressIndicator()
            else -> {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    @Composable fun SearchField(modifier: Modifier) = oms.components.WorkspaceSearchField(
                        value = search, onValueChange = { search = it.safeTextInput(200) },
                        label = LocalizationManager.t("procurement_search"), modifier = modifier
                    )
                    @Composable fun Pagination() = ProcurementPagination(pageSize, currentPage, pageCount, visibleRecords.size, { currentPage = oms.components.pageAfterResize(currentPage, pageSize, it); pageSize = it }) { currentPage = it.coerceIn(0, pageCount - 1) }
                    @Composable fun ExportPdf() = oms.components.WorkspaceOutlinedButton(
                        onClick = {
                            oms.data.openOmsDownload(
                                OmsApiClient.procurementTablePdfExportUrl(
                                    recordIds = visibleRecords.map { it.id },
                                    language = if (LocalizationManager.currentLanguage == Language.EN) "en" else "uk",
                                    filterSummary = procurementPdfFilterSummary
                                )
                            )
                        },
                        enabled = visibleRecords.isNotEmpty()
                    ) {
                        Icon(Icons.Default.PictureAsPdf, null)
                        Spacer(Modifier.width(6.dp))
                        Text(LocalizationManager.t("export_pdf"))
                    }
                    if (maxWidth >= 1000.dp) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        SearchField(Modifier.weight(1f).widthIn(min = 280.dp)); ProcurementResetFiltersButton(hasActiveFilters, ::resetFilters); ExportPdf(); Pagination()
                    } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SearchField(Modifier.fillMaxWidth())
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) { ProcurementResetFiltersButton(hasActiveFilters, ::resetFilters); ExportPdf(); Pagination() }
                    }
                }
                if (hasColumnFilters) {
                    FlowRow(Modifier.fillMaxWidth().padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        trancheFilter?.let { ActiveFilterChip(LocalizationManager.t("tranche"), if (it == 8 || it == 1) "A" else "B") { trancheFilter = null } }
                        oblastFilter?.let { ActiveFilterChip(LocalizationManager.t("region"), it) { oblastFilter = null } }
                        subprojectFilter?.let { ActiveFilterChip(LocalizationManager.t("proc_subproject_id"), it) { subprojectFilter = null } }
                        contractTypeFilter?.let { ActiveFilterChip(LocalizationManager.t("type"), procurementTypeLabel(it)) { contractTypeFilter = null } }
                        procurementMethodFilter?.let { ActiveFilterChip(LocalizationManager.t("proc_method"), LocalizationManager.procurementValue(it)) { procurementMethodFilter = null } }
                        statusFilter?.let { ActiveFilterChip(LocalizationManager.t("procurement_status"), LocalizationManager.procurementStatus(it)) { statusFilter = null } }
                        signedContractMonthFilter?.let { month ->
                            ActiveFilterChip(LocalizationManager.t("signed_construction_contracts"), month) {
                                signedContractMonthFilter = null
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                val listStart = remember { BringIntoViewRequester() }
                Spacer(Modifier.height(1.dp).bringIntoViewRequester(listStart))
                Column(Modifier.fillMaxWidth().onGloballyPositioned { tableTopInRootPx = it.positionInRoot().y }) {
                    // Keep the header and horizontal scroll position while refining an empty result.
                    if (!records.isNullOrEmpty()) {
                        ProcurementTable(
                            pageRecords, records.orEmpty(), counts, trancheFilter, { trancheFilter = it }, oblastFilter, { oblastFilter = it }, subprojectFilter, { subprojectFilter = it },
                            contractTypeFilter, { contractTypeFilter = it }, procurementMethodFilter, { procurementMethodFilter = it }, statusFilter, { statusFilter = it },
                            contentScrollState, sortColumnIndex, sortAscending, ::selectSort
                        )
                    }
                    if (visibleRecords.isEmpty()) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            oms.components.ContentState(LocalizationManager.t("no_search_results"))
                            if (search.isNotBlank()) {
                                oms.components.WorkspaceTextButton(onClick = { search = "" }) {
                                    Text(LocalizationManager.t("clear_search"))
                                }
                            }
                        }
                    }
                }
                if (pageCount > 1) {
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        ProcurementPagination(
                            pageSize = pageSize,
                            currentPage = currentPage,
                            pageCount = pageCount,
                            total = visibleRecords.size,
                            onPageSize = { currentPage = oms.components.pageAfterResize(currentPage, pageSize, it); pageSize = it; scope.launch { listStart.bringIntoView() } },
                            onPage = { currentPage = it.coerceIn(0, pageCount - 1); scope.launch { listStart.bringIntoView() } }
                        )
                    }
                }
            }
        }
    }
    if (refreshConfirmationOpen) WasmSafeOverlay(onDismiss = { refreshConfirmationOpen = false }) {
        Card(Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(LocalizationManager.t("procurement_refresh_confirm_title"), style = MaterialTheme.typography.titleLarge)
                if (WorkspaceBrand.legacySources) Text(LocalizationManager.t("procurement_refresh_confirm_message"), style = MaterialTheme.typography.bodyMedium)
                if (WorkspaceBrand.legacySources) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(LocalizationManager.t("procurement_refresh_direct_help"), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        procurementSourceWorkbookUrl,
                        color = MaterialTheme.colorScheme.primary,
                        textDecoration = TextDecoration.Underline,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.clickable { refreshUriHandler.openUri(procurementSourceWorkbookUrl) }
                    )
                }
                oms.components.WrappingActions(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    oms.components.WorkspaceOutlinedButton(onClick = { refreshConfirmationOpen = false }) { Text(LocalizationManager.t("cancel")) }
                    oms.components.WorkspaceOutlinedButton(onClick = {
                        refreshConfirmationOpen = false
                        openProcurementWorkbookUpload { uploadError, refreshJson ->
                            if (uploadError.isNotBlank()) {
                                registryRefreshMessage = LocalizationManager.t("procurement_refresh_error")
                                    .replace("{message}", uploadError)
                            } else {
                                runCatching { Json { ignoreUnknownKeys = true }.decodeFromString<oms.data.ApiProcurementRefresh>(refreshJson) }
                                    .onSuccess { refreshJob = it }
                                    .onFailure { failure ->
                                        registryRefreshMessage = LocalizationManager.t("procurement_refresh_error")
                                            .replace("{message}", failure.message.orEmpty())
                                    }
                            }
                        }
                    }) { Text(LocalizationManager.t("procurement_refresh_manual")) }
                }
                if (WorkspaceBrand.legacySources) oms.components.WorkspaceButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    refreshConfirmationOpen = false
                    openGoogleProcurementRefresh { connectionError, refreshJson ->
                        if (connectionError.isNotBlank()) {
                            registryRefreshMessage = LocalizationManager.t("procurement_refresh_error")
                                .replace("{message}", connectionError)
                        } else {
                            runCatching { Json { ignoreUnknownKeys = true }.decodeFromString<oms.data.ApiProcurementRefresh>(refreshJson) }
                                .onSuccess { refreshJob = it }
                                .onFailure { failure -> registryRefreshMessage = LocalizationManager.t("procurement_refresh_error")
                                    .replace("{message}", failure.message.orEmpty()) }
                        }
                    }
                }) { Text(LocalizationManager.t("procurement_refresh_direct")) }
            }
        }
    }
    refreshJob?.takeIf { it.status in setOf("RUNNING", "CANCELLING") }?.let { job ->
        WasmSafeOverlay(onDismiss = {}) {
            Card(Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(LocalizationManager.t("procurement_refresh_progress_title"), style = MaterialTheme.typography.titleLarge)
                    Text(procurementRefreshPhaseLabel(job.phase), style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(
                        progress = { (job.progress / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("${job.progress}% · ${formatRefreshElapsed(refreshElapsedSeconds)}", style = MaterialTheme.typography.bodySmall)
                    oms.components.WorkspaceOutlinedButton(
                        enabled = job.status == "RUNNING",
                        onClick = { scope.launch { runCatching { OmsApiClient.cancelProcurementRefresh(job.id) }.onSuccess { refreshJob = it } } },
                        modifier = Modifier.align(Alignment.End)
                    ) { Text(LocalizationManager.t("procurement_refresh_cancel")) }
                }
            }
        }
    }
    }
}

private fun formatRefreshElapsed(seconds: Int): String =
    "${(seconds / 60).toString().padStart(2, '0')}:${(seconds % 60).toString().padStart(2, '0')}"

private fun procurementRefreshPhaseLabel(phase: String): String =
    if (phase.startsWith("column:")) {
        LocalizationManager.t("procurement_refresh_phase_column")
            .replace("{column}", phase.removePrefix("column:"))
    } else {
        LocalizationManager.t("procurement_refresh_phase_$phase")
    }

@Composable
private fun ProcurementPagination(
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

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun ProcurementTable(
    records: List<ApiProcurementRecord>,
    allRecords: List<ApiProcurementRecord>,
    counts: ProcurementFilterCounts,
    trancheFilter: Int?,
    onTrancheChange: (Int?) -> Unit,
    oblastFilter: String?,
    onOblastChange: (String?) -> Unit,
    subprojectFilter: String?,
    onSubprojectChange: (String?) -> Unit,
    contractTypeFilter: String?,
    onContractTypeChange: (String?) -> Unit,
    procurementMethodFilter: String?,
    onProcurementMethodChange: (String?) -> Unit,
    statusFilter: String?,
    onStatusChange: (String?) -> Unit,
    pageScrollState: ScrollState,
    sortColumnIndex: Int,
    sortAscending: Boolean,
    onSort: (Int) -> Unit
) {
    // Keep the wide registry on an opaque light surface. Without this wrapper
    // the horizontally-scrolled body inherits the workspace background while
    // its sticky header uses `surface`, unlike the other OMS tables.
    Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        val rowHover = rememberTableRowHover(records)
        oms.components.ScrollableTable(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            pageScrollState = pageScrollState,
            pinnedStartWidth = columnWidths.first().dp,
            pinnedStartHeader = {
                ProcurementFrozenCodeHeader(
                    counts = counts,
                    records = allRecords,
                    subprojectFilter = subprojectFilter,
                    onSubprojectChange = onSubprojectChange,
                    sortColumnIndex = sortColumnIndex,
                    sortAscending = sortAscending,
                    onSort = onSort
                )
            },
            pinnedStartContent = {
                records.forEachIndexed { index, record ->
                    Box(Modifier.tableRowHover(rowHover[index]).height(procurementRowHeight)
                        .padding(vertical = 4.dp), contentAlignment = Alignment.CenterStart) {
                        ProcurementCodeCell(record)
                    }
                    HorizontalDivider()
                }
            },
            header = {
                ProcurementFilters(allRecords, counts, trancheFilter, onTrancheChange, oblastFilter, onOblastChange, subprojectFilter, onSubprojectChange,
                    contractTypeFilter, onContractTypeChange, procurementMethodFilter, onProcurementMethodChange, statusFilter, onStatusChange)
                ProcurementRow(procurementTableHeaderLabels(), isHeader = true,
                    sortColumnIndex = sortColumnIndex, sortAscending = sortAscending, onSort = onSort)
                HorizontalDivider()
            }
        ) {
            records.forEachIndexed { index, record ->
                Box(Modifier.tableRowHover(rowHover[index])) { ProcurementRow(record.displayValues(), record) }
                HorizontalDivider()
            }
        }
    }
}

/**
 * The procurement registry is much wider than the viewport.  Mirror its
 * first column in the shared frozen-strip facility after horizontal movement,
 * using the same fixed header/body heights as the scrollable table so code
 * cells cannot drift from their corresponding rows.
 */
@Composable
private fun ProcurementFrozenCodeHeader(
    counts: ProcurementFilterCounts,
    records: List<ApiProcurementRecord>,
    subprojectFilter: String?,
    onSubprojectChange: (String?) -> Unit,
    sortColumnIndex: Int,
    sortAscending: Boolean,
    onSort: (Int) -> Unit
) {
    Column(Modifier.width(columnWidths.first().dp).background(MaterialTheme.colorScheme.surface)) {
        Box(Modifier.height(procurementFilterHeight).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
            ProcurementProjectPicker(counts, records, subprojectFilter, onSubprojectChange)
        }
        Box(Modifier.height(procurementHeaderHeight).padding(vertical = 2.dp),
            contentAlignment = Alignment.CenterStart) {
            SortableTableHeader(
                procurementTableHeaderLabels().first(),
                0 == sortColumnIndex,
                sortAscending,
                { onSort(0) },
                Modifier.width(columnWidths.first().dp)
            )
        }
        HorizontalDivider()
    }
}

@Composable
private fun ProcurementCodeCell(record: ApiProcurementRecord) {
    val uriHandler = LocalUriHandler.current
    val subprojectMapUrl = ProjectRepository.projects.firstOrNull {
        it.projectType == "subproject" && it.siteNumber.equals(record.subProjectId, ignoreCase = true)
    }?.takeIf { project ->
        project.latitude in -90.0..90.0 && project.longitude in -180.0..180.0 &&
            (project.latitude != 0.0 || project.longitude != 0.0)
    }?.let { project ->
        "https://www.openstreetmap.org/?mlat=${project.latitude}&mlon=${project.longitude}#map=16/${project.latitude}/${project.longitude}"
    }
    val code = record.procurementCodeLabel()
    oms.components.OmsTooltipBox(
        modifier = Modifier.width(columnWidths.first().dp).padding(horizontal = 6.dp),
        tooltip = { Text(if (subprojectMapUrl == null) code else "$code - OpenStreetMap") }
    ) {
        Text(
            code,
            Modifier.fillMaxWidth().then(
                if (subprojectMapUrl != null) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { uriHandler.openUri(subprojectMapUrl) } else Modifier
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall,
            color = if (subprojectMapUrl != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            textDecoration = if (subprojectMapUrl != null) TextDecoration.Underline else null
        )
    }
}

@Composable
private fun ProcurementProjectPicker(
    counts: ProcurementFilterCounts,
    records: List<ApiProcurementRecord>,
    selected: String?,
    onChange: (String?) -> Unit
) {
    val language = LocalizationManager.currentLanguage
    val labels = remember(records, language) {
        val names = mutableMapOf<String, String>()
        for (record in records) {
            val code = record.subProjectId
            if (code.isBlank() || names[code]?.isNotBlank() == true) continue
            val en = record.subprojectNameEn?.trim().orEmpty()
            val uk = record.subprojectNameUk?.trim().orEmpty()
            names[code] = if (language == Language.EN) en.ifBlank { uk } else uk.ifBlank { en }
        }
        names
    }
    val codes = remember(labels, language) {
        labels.keys.sortedWith(oms.components.registryTextOrder(if (language == Language.EN) "en" else "uk-UA"))
    }
    InlineOptionPicker(
        options = codes, selected = selected,
        prompt = LocalizationManager.t("proc_subproject_id"), onSelect = onChange,
        menuLabel = { code ->
            val name = labels[code].orEmpty()
            val countedCode = counts.label(code, counts.projects[code])
            if (name.isBlank() || name == code) countedCode else "$countedCode — $name"
        },
        clearLabel = LocalizationManager.t("all"), onClear = { onChange(null) }
    )
}

private class ProcurementFilterCounts {
    val projects = mutableMapOf<String, Int>()
    val tranches = mutableMapOf<Int, Int>()
    val types = mutableMapOf<String, Int>()
    val methods = mutableMapOf<String, Int>()
    val statuses = mutableMapOf<String, Int>()

    fun label(text: String, count: Int?) =
        "$text (${oms.components.formatGroupedNumber((count ?: 0).toLong())})"
}

private fun <K> MutableMap<K, Int>.increment(key: K) {
    this[key] = (this[key] ?: 0) + 1
}

@Composable
private fun ProcurementFilters(
    records: List<ApiProcurementRecord>,
    counts: ProcurementFilterCounts,
    trancheFilter: Int?,
    onTrancheChange: (Int?) -> Unit,
    oblastFilter: String?,
    onOblastChange: (String?) -> Unit,
    subprojectFilter: String?,
    onSubprojectChange: (String?) -> Unit,
    contractTypeFilter: String?,
    onContractTypeChange: (String?) -> Unit,
    procurementMethodFilter: String?,
    onProcurementMethodChange: (String?) -> Unit,
    statusFilter: String?,
    onStatusChange: (String?) -> Unit
) {
    fun trancheLabel(id: Int) = when (id) {
        8, 1 -> LocalizationManager.t("tranche_a")
        9, 2 -> LocalizationManager.t("tranche_b")
        else -> id.toString()
    }
    Row(
        Modifier.width(procurementTableWidth).height(procurementFilterHeight).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        visibleProcurementColumns.forEach { index ->
            val width = columnWidths[index]
            Box(Modifier.width(width.dp).padding(horizontal = 6.dp)) {
                when (index) {
                    0 -> ProcurementProjectPicker(counts, records, subprojectFilter, onSubprojectChange)
                    1 -> InlineOptionPicker(
                        if (WorkspaceBrand.legacySources) records.mapNotNull { it.procurementTypeCode() }.distinct().sorted()
                        else oms.urp3.StandaloneContractType.entries.map { it.code }, contractTypeFilter,
                        LocalizationManager.t("type"), onContractTypeChange,
                        itemLabel = ::procurementTypeLabel,
                        menuLabel = { counts.label(procurementTypeLabel(it), counts.types[it]) },
                        clearLabel = LocalizationManager.t("all"), onClear = { onContractTypeChange(null) }
                    )
                    2 -> InlineOptionPicker(
                        records.map { it.batchId }.distinct().sorted(), trancheFilter,
                        LocalizationManager.t("tranche"), onTrancheChange,
                        itemLabel = ::trancheLabel,
                        menuLabel = { counts.label(trancheLabel(it), counts.tranches[it]) },
                        clearLabel = LocalizationManager.t("all"), onClear = { onTrancheChange(null) }
                    )
                    5 -> InlineOptionPicker(
                        records.mapNotNull { it.procurementMethod?.takeIf(String::isNotBlank) }.distinct().sorted(),
                        procurementMethodFilter, LocalizationManager.t("proc_method"), onProcurementMethodChange,
                        LocalizationManager::procurementValue,
                        menuLabel = { counts.label(LocalizationManager.procurementValue(it), counts.methods[it]) },
                        clearLabel = LocalizationManager.t("all"), onClear = { onProcurementMethodChange(null) }
                    )
                    6 -> InlineOptionPicker(
                        procurementStatuses, statusFilter, LocalizationManager.t("procurement_status"), onStatusChange,
                        LocalizationManager::procurementStatus,
                        menuLabel = {
                            val label = LocalizationManager.procurementStatus(it)
                            counts.label(label, counts.statuses[label.lowercase()])
                        },
                        clearLabel = LocalizationManager.t("all"), onClear = { onStatusChange(null) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ProcurementResetFiltersButton(enabled: Boolean, onClick: () -> Unit) {
    oms.components.WorkspaceTextButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
    ) {
        Text(LocalizationManager.t("reset_filters"), maxLines = 1, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun ProcurementRow(
    values: List<String>,
    record: ApiProcurementRecord? = null,
    isHeader: Boolean = false,
    sortColumnIndex: Int = -1,
    sortAscending: Boolean = true,
    onSort: (Int) -> Unit = {}
) {
    val uriHandler = LocalUriHandler.current
    Row(
        Modifier.width(procurementTableWidth)
            .height(if (isHeader) procurementHeaderHeight else procurementRowHeight)
            .padding(vertical = if (isHeader) 2.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        visibleProcurementColumns.forEach { index ->
            val value = values[index]
            val width = columnWidths[index]
            if (isHeader) {
                SortableTableHeader(value, index == sortColumnIndex, sortAscending, { onSort(index) }, Modifier.width(width.dp))
                return@forEach
            }
            if (!isHeader && index == 1 && value.isNotBlank()) Box(Modifier.width(width.dp).padding(horizontal = 6.dp)) {
                oms.components.OmsBadge(value, procurementContractTypeColor(record?.procurementTypeCode().orEmpty()))
            } else if (!isHeader && index == 6) Box(Modifier.width(width.dp).padding(horizontal = 6.dp)) {
                oms.components.OmsBadge(value, procurementStatusColor(record?.purchaseStatus ?: value))
            } else if (!isHeader && index == 5 && value.isNotBlank()) Box(Modifier.width(width.dp).padding(horizontal = 6.dp)) {
                oms.components.OmsBadge(value, procurementMethodColor(record?.procurementMethod ?: value))
            } else if (index in 9..10 && value.isNotBlank()) {
                val source = value.trim()
                val url = if (index == 9) source.toProzorroTenderUrl() else source
                val label = when {
                    index == 10 -> LocalizationManager.t("contract")
                    source.startsWith("http://", true) || source.startsWith("https://", true) ->
                        tenderReference.find(source.substringBefore('?').substringBefore('#'))?.value
                            ?: source.substringAfter("://").substringBefore('/').ifBlank { "Prozorro" }
                    else -> source
                }
                oms.components.OmsTooltipBox(
                    modifier = Modifier.width(width.dp).padding(horizontal = 6.dp),
                    tooltip = { Text(url) }
                ) {
                    Row(
                        Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand)
                            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = url) {
                                uriHandler.openUri(url)
                            }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
                    ) {
                        Text(
                            label, Modifier.weight(1f, fill = false),
                            maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            textDecoration = TextDecoration.Underline
                        )
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.primary)
                    }
                }
            } else if (index == 0 && record != null) {
                ProcurementCodeCell(record)
            } else if (index in procurementNameColumns) {
                oms.components.ExpandableTableText(
                    text = value,
                    modifier = Modifier.width(width.dp).padding(horizontal = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2
                )
            } else {
                val numeric = index in 16..22
                val style = MaterialTheme.typography.bodySmall
                Text(
                    value,
                    Modifier.width(width.dp).padding(horizontal = if (numeric) 12.dp else 6.dp),
                    style = if (numeric || index in 11..14) style.copy(fontFeatureSettings = "tnum") else style,
                    textAlign = when {
                        numeric -> androidx.compose.ui.text.style.TextAlign.End
                        index in centeredProcurementColumns -> androidx.compose.ui.text.style.TextAlign.Center
                        else -> androidx.compose.ui.text.style.TextAlign.Start
                    }
                )
            }
        }
    }
}

/** Keeps cell rendering and sorting aligned with every displayed procurement column. */
private fun ApiProcurementRecord.displayValues(): List<String> = listOf(
    procurementCodeLabel(), procurementTypeLabel(procurementTypeCode()), if (batchId == 8) "A" else if (batchId == 9) "B" else batchId.toString(),
    if (LocalizationManager.currentLanguage == Language.EN) subprojectNameEn ?: subprojectNameUk.orEmpty() else subprojectNameUk ?: subprojectNameEn.orEmpty(),
    localizedPromotorName(), procurementMethod.orEmpty().let(LocalizationManager::procurementValue),
    LocalizationManager.procurementStatus(purchaseStatus.orEmpty()), tenderAttemptCount?.toString().orEmpty(),
    pigViolations.orEmpty().let(LocalizationManager::procurementValue), prozorroTenderId.orEmpty(),
    contractLink.orEmpty(),
    contractDate.toOmsDate(), contractEndDate.toOmsDate(), actualisedContractEndDate.toOmsDate(), contractorId.orEmpty(),
    if (LocalizationManager.currentLanguage == Language.EN) contractorNameEng ?: contractorNameUkr.orEmpty() else contractorNameUkr ?: contractorNameEng.orEmpty(),
    (if (WorkspaceBrand.legacySources) contractAmountUah else estimatedTotalEur).format(2),
    (if (WorkspaceBrand.legacySources) contractAmountUahWithoutVat else contractAmountEur).format(2), dreamCoFinancingPct.formatPercent(),
    estimatedEibUah.format(2), realLocalCoFinancingPct.formatPercent(), realEibFinancingUah.format(2), bankGuarantee.formatPercent()
)

private fun ApiProcurementRecord.matchesProcurementSearch(terms: List<String>): Boolean {
    if (terms.isEmpty()) return true
    val region = localizedUkraineRegion(oblastName)
    return terms.all { term ->
        subProjectId.contains(term, ignoreCase = true) ||
            subProjectLotId.orEmpty().contains(term, ignoreCase = true) ||
            oblastName.contains(term, ignoreCase = true) ||
            region.contains(term, ignoreCase = true)
    }
}

private fun ApiProcurementRecord.procurementCodeLabel(): String =
    oms.urp3.procurementSourceCode(tenderId, subProjectLotId, subProjectId)

private fun ApiProcurementRecord.procurementTypeCode(): String? = if (WorkspaceBrand.legacySources)
    oms.urp3.procurementSourceType(procurementCodeLabel())
else oms.urp3.StandaloneContractType.resolve(sourceContractType, comments)?.code

internal fun ApiProcurementRecord.contractTypeLabel(): String =
    if (WorkspaceBrand.legacySources) LocalizationManager.procurementValue(sourceContractType.orEmpty())
    else procurementTypeLabel(procurementTypeCode())

private fun procurementTypeLabel(code: String?): String = if (!WorkspaceBrand.legacySources)
    oms.urp3.StandaloneContractType.entries.firstOrNull { it.code == code }?.label(LocalizationManager.currentLanguage == Language.EN) ?: "—"
else when (code) {
    "W" -> LocalizationManager.t("dashboard_contract_works")
    "TS" -> LocalizationManager.t("dashboard_contract_technical_supervision")
    "CSC" -> LocalizationManager.t("dashboard_contract_engineer_consultant")
    else -> ""
}

/** Promotor and FB are the same business value in the approved workbook. */
private fun ApiProcurementRecord.localizedPromotorName(): String = if (LocalizationManager.currentLanguage == Language.EN) {
    promotorName?.takeIf(String::isNotBlank) ?: fbName.orEmpty()
} else {
    fbName?.takeIf(String::isNotBlank) ?: promotorName.orEmpty()
}

/** Keeps procurement states visually distinguishable without depending on the selected UI language. */
private fun procurementStatusColor(status: String) = oms.theme.procurementStatusColor(status)

/** Contract classifications and methods are attributes, not controls.  Use the
 * same quiet badge treatment as statuses while retaining a stable semantic hue. */
private fun procurementContractTypeColor(type: String) = when {
    type in setOf("W", "TS", "CSC", "C", "G", "IC") -> oms.theme.paymentPurposeColor(type)
    type.contains("works", ignoreCase = true) || type.contains("робот", ignoreCase = true) -> oms.theme.OmsColors.Information
    type.contains("supply", ignoreCase = true) || type.contains("постач", ignoreCase = true) || type.contains("equipment", ignoreCase = true) -> oms.theme.OmsColors.Purple
    type.contains("service", ignoreCase = true) || type.contains("послуг", ignoreCase = true) || type.contains("consult", ignoreCase = true) -> oms.theme.OmsColors.Success
    else -> oms.theme.OmsColors.Neutral
}

private fun procurementMethodColor(method: String) = when {
    method.contains("open", ignoreCase = true) || method.contains("відкрит", ignoreCase = true) -> oms.theme.OmsColors.Information
    method.contains("direct", ignoreCase = true) || method.contains("прям", ignoreCase = true) -> oms.theme.OmsColors.Warning
    method.contains("negoti", ignoreCase = true) || method.contains("переговор", ignoreCase = true) -> oms.theme.OmsColors.Purple
    method.contains("single", ignoreCase = true) || method.contains("один", ignoreCase = true) -> oms.theme.OmsColors.Success
    else -> oms.theme.OmsColors.Neutral
}

private fun List<ApiProcurementRecord>.sortedForRegistry(
    column: Int,
    ascending: Boolean,
    textOrder: Comparator<String>
): List<ApiProcurementRecord> {
    // Compute localized keys once per record, keeping missing values last in both directions.
    fun <T : Any> ordered(order: Comparator<T>, key: (ApiProcurementRecord) -> T?): List<ApiProcurementRecord> {
        val direction = if (ascending) order else order.reversed()
        val keyed = map { it to key(it) }
        return keyed.sortedWith(compareBy(nullsLast(direction)) { it.second }).map { it.first }
    }
    return when (column) {
        2 -> ordered(naturalOrder<Int>()) { it.batchId }
        7 -> ordered(naturalOrder<Int>()) { it.tenderAttemptCount?.toInt() }
        in 16..22 -> ordered(naturalOrder<Double>()) { row ->
            when (column) {
                16 -> if (WorkspaceBrand.legacySources) row.contractAmountUah else row.estimatedTotalEur
                17 -> if (WorkspaceBrand.legacySources) row.contractAmountUahWithoutVat else row.contractAmountEur
                18 -> row.dreamCoFinancingPct
                19 -> row.estimatedEibUah
                20 -> row.realLocalCoFinancingPct
                21 -> row.realEibFinancingUah
                else -> row.bankGuarantee
            }?.takeIf { it.isFinite() }
        }
        else -> ordered(textOrder) { row ->
            val value = when (column) {
                0 -> row.procurementCodeLabel()
                11 -> row.contractDate
                12 -> row.contractEndDate
                13 -> row.actualisedContractEndDate
                else -> row.displayValues().getOrNull(column)
            }
            value?.trim()?.takeIf(String::isNotBlank)
        }
    }
}

private fun procurementHeaderLabels(): List<String> = if (LocalizationManager.currentLanguage == Language.EN) listOf(
    "Subproject code", "Batch", "Subproject name", "Promotor name", "FB name", "Procurement method", "Procurement status",
    "Tender attempts", "PIG violations", "PROZORRO reference", "Contract link", "Contract date", "Contract end date", "Actualised contract end date",
    "Contractor ID", "Contractor name", "Contract amount, UAH with VAT", "Contract amount, UAH without VAT", "DREAM co-financing, %",
    "Estimated EIB financing, UAH", "Real local co-financing, %", "Real EIB financing, UAH", "Bank guarantee, %"
) else listOf(
    "Код субпроєкту", "Транш", "Назва субпроєкту", "Назва промотора", "Назва ФБ", "Метод закупівлі", "Статус закупівлі",
    "Кількість спроб", "Порушення PIG", "Посилання PROZORRO", "Посилання на договір", "Дата договору", "Дата завершення договору", "Актуалізована дата завершення",
    "ID підрядника", "Назва підрядника", "Сума договору з ПДВ, грн", "Сума договору без ПДВ, грн", "Співфінансування DREAM, %",
    "Оціночне фінансування ЄІБ, грн", "Фактичне місцеве співфінансування, %", "Фактичне фінансування ЄІБ, грн", "Банківська гарантія, %"
)

private fun procurementTableHeaderLabels(): List<String> = sourceHeaderLabels().mapIndexed { index, label ->
    if (WorkspaceBrand.legacySources) label else when (index) {
        16 -> LocalizationManager.t("estimated_contract_eur")
        17 -> LocalizationManager.t("signed_contract_eur")
        else -> label
    }
}

private fun sourceHeaderLabels(): List<String> = if (LocalizationManager.currentLanguage == Language.EN) listOf(
    "Subproject code", "Type", "Batch", "Subproject name", "Promotor name", "Procurement method", "Procurement status",
    "Tender attempts", "PIG violations", "PROZORRO reference", "Contract link", "Contract date", "Contract end date", "Actualised contract end date",
    "Contractor ID", "Contractor name", "Contract amount, UAH with VAT", "Contract amount, UAH without VAT", "DREAM co-financing, %",
    "Estimated EIB financing, UAH", "Real local co-financing, %", "Real EIB financing, UAH", "Bank guarantee, %"
) else listOf(
    "Код субпроєкту", "Тип", "Транш", "Назва субпроєкту", "Назва ФБ", "Метод закупівлі", "Статус закупівлі",
    "Кількість спроб", "Порушення PIG", "Посилання PROZORRO", "Посилання на договір", "Дата договору", "Дата завершення договору", "Актуалізована дата завершення",
    "ID підрядника", "Назва підрядника", "Сума договору з ПДВ, грн", "Сума договору без ПДВ, грн", "Співфінансування DREAM, %",
    "Оціночне фінансування ЄІБ, грн", "Фактичне місцеве співфінансування, %", "Фактичне фінансування ЄІБ, грн", "Банківська гарантія, %"
)

private val columnWidths = listOf(175, if (WorkspaceBrand.legacySources) 200 else 264, 104, 360, 220, 250, 220, 130, 240, 230, 190, 145, 165, 190, 150, 300, 210, 220, 190, 220, 220, 220, 180)
// Batch, attempts, PIG violations, contract link, revised end date and financing breakdown.
private val legacyOnlyProcurementColumns = setOf(2, 7, 8, 10, 13, 18, 19, 20, 21)

// Use original column indices for sorting, links and filters in both registries.
private val visibleProcurementColumns = columnWidths.indices.filter { index ->
    WorkspaceBrand.legacySources || index !in legacyOnlyProcurementColumns
}
private val procurementTableWidth = visibleProcurementColumns.sumOf { columnWidths[it] }.dp
private val procurementFilterHeight = 56.dp
private val procurementHeaderHeight = 58.dp
private val procurementRowHeight = 56.dp
private val procurementNameColumns = setOf(3, 4, 15)
private val centeredProcurementColumns = setOf(1, 2, 7, 8, 9, 10, 11, 12, 13, 14)
private val procurementStatuses = listOf(
    "Не розпочато / Not Started",
    "Закупівля триває / Tender Ongoing",
    "Повідомлення про намір укласти договір / Contract award notice",
    "Договір укладено / Contract signed",
    "Відмінено / Cancelled",
    "Договір розірвано / Contract terminated"
)

private val procurementMethods = listOf(
    "Національні конкурсні торги / National Competitive Bidding",
    "Міжнародні відкриті торги / International Open Tender",
    "Місцевий шопінг/Прямий контракт / Local Shopping or Direct Contracting",
    "Прямий контракт / Direct Contract"
)
private fun sameProcurementStatus(first: String?, second: String?): Boolean =
    !first.isNullOrBlank() && !second.isNullOrBlank() && LocalizationManager.procurementStatus(first).equals(LocalizationManager.procurementStatus(second), ignoreCase = true)

private fun String?.isPublishedInOjeu(): Boolean =
    this?.contains("так", ignoreCase = true) == true || this?.contains("yes", ignoreCase = true) == true

private val tenderReference = Regex("UA-[0-9]{4}-[0-9]{2}-[0-9]{2}-[0-9]+-[a-z]", RegexOption.IGNORE_CASE)

private fun String.toProzorroTenderUrl(): String =
    if (startsWith("https://", ignoreCase = true) || startsWith("http://", ignoreCase = true)) this
    else "https://prozorro.gov.ua/uk/tender/$this"
/** Browser-safe grouped money formatting. `DecimalFormat` is JVM-only, so do
 * not use it in Compose/Wasm table cells. */
private fun Double?.format(decimals: Int): String = this?.let { value ->
    if (!value.isFinite()) return@let ""
    val factor = (0 until decimals).fold(1L) { result, _ -> result * 10L }
    val scaled = kotlin.math.round(value * factor).toLong()
    val sign = if (scaled < 0L) "-" else ""
    val unsigned = kotlin.math.abs(scaled)
    val groupSeparator = if (LocalizationManager.currentLanguage == Language.EN) "," else " "
    val decimalSeparator = if (LocalizationManager.currentLanguage == Language.EN) "." else ","
    val groupedWhole = (unsigned / factor).toString().reversed().chunked(3).joinToString(groupSeparator).reversed()
    if (decimals == 0) "$sign$groupedWhole"
    else "$sign$groupedWhole$decimalSeparator${(unsigned % factor).toString().padStart(decimals, '0')}"
}.orEmpty()

private fun Double?.formatFixed(decimals: Int): String = this?.let { value ->
    val factor = (0 until decimals).fold(1L) { result, _ -> result * 10 }
    val scaled = kotlin.math.round(value * factor).toLong()
    val sign = if (scaled < 0) "-" else ""
    val unsigned = kotlin.math.abs(scaled)
    if (decimals == 0) "$sign$unsigned" else "$sign${unsigned / factor}.${(unsigned % factor).toString().padStart(decimals, '0')}"
}.orEmpty()

private fun Double?.formatPercent(): String = this?.let { value -> (value * 100.0).formatFixed(2) + "%" }.orEmpty()

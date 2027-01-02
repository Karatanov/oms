package oms.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.RateReview
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Engineering
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import oms.screens.dashboard.toMonthName
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import oms.data.ApiInspectionReport
import oms.data.ApiInspectionPhoto
import oms.data.ApiInspectionReportPreview
import oms.data.ManualInspectionReportRequest
import oms.data.CreateInspectionFindingRequest
import oms.data.OmsApiClient
import oms.data.ProjectRepository
import oms.data.UpdateInspectionFindingRequest
import oms.data.ApiInspectionAnalytics
import oms.components.optionSearchTerms
import oms.components.SortableTableHeader
import oms.components.ReportStatusChip
import oms.components.TableActionIconButton
import oms.components.FilterDropdown
import oms.components.InlineOptionPicker
import oms.components.SearchableOptionPicker
import oms.components.ExpandableTableText
import oms.components.OmsDateField
import oms.components.toOmsDate
import oms.components.WasmSafeOverlay
import oms.components.safeTextInput
import oms.localization.Language
import oms.localization.LocalizationManager
import oms.model.localizedName
import kotlin.js.JsName

@JsName("openInspectionPhotoUpload")
external fun openInspectionPhotoUpload(reportUuid: String, onComplete: (String) -> Unit)

@JsName("openInspectionSourceReplacement")
external fun openInspectionSourceReplacement(reportUuid: String, onComplete: (String) -> Unit)

private data class ReportRow(
    val projectUuid: String,
    val projectName: String,
    val subprojectName: String?,
    val subprojectNameEn: String?,
    val subprojectCode: String?,
    val subprojectPartCode: String?,
    val report: ApiInspectionReport,
    val subprojectUuid: String? = null
)

/** Retains the registry while a user opens a full-page SIR for read-only view. */
private object InspectionReportsScreenCache {
    var reports: List<ReportRow>? = null
    var analytics: ApiInspectionAnalytics? = null

    /**
     * An empty registry must never be retained indefinitely: a report can be
     * imported by another user while this browser session remains open.
     */
    fun hasReusableReports(): Boolean = !reports.isNullOrEmpty()

    fun invalidate() {
        reports = null
        analytics = null
    }
}

/** Called only after a report-changing workflow succeeds. */
fun invalidateInspectionReportsScreenCache() = InspectionReportsScreenCache.invalidate()

private fun ReportRow.subprojectFilterKey(): String? =
    subprojectUuid

private fun ReportRow.localizedSubprojectName(): String? =
    if (LocalizationManager.currentLanguage == Language.EN) subprojectNameEn?.takeIf(String::isNotBlank) ?: subprojectName
    else subprojectName
private fun ReportRow.title(): String = listOfNotNull(
    localizedSubprojectName()?.takeIf { it.isNotBlank() } ?: projectName,
    report.inspectionDate.toOmsDate(),
    report.inspectionCode.trim(),
    report.summary?.trim()
).filter(String::isNotBlank).distinctBy { it.lowercase() }.joinToString(" · ")

private fun ReportRow.matchesSearch(terms: List<String>): Boolean {
    if (terms.isEmpty()) return true
    val fields = listOfNotNull(
        report.inspectionCode, report.summary, projectName, subprojectName, subprojectNameEn,
        subprojectCode, subprojectPartCode, report.authorUsername,
        report.inspectionDate, report.inspectionDate.toOmsDate()
    )
    return terms.all { term -> fields.any { it.contains(term, ignoreCase = true) } }
}

private enum class ReportSort { Date, Subproject, SubprojectCode, SubprojectPartCode, Status, Author }

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun ReportsScreen(
    onNewInspection: () -> Unit = {},
    onEditInspection: (String) -> Unit = {},
    onPreviewInspection: (String) -> Unit = {},
    canCreateReports: Boolean = true,
    canReviewReports: Boolean = true,
    canMoveReports: Boolean = true
) {
    val deletion = oms.components.LocalDeleteConfirmation.current
    val mobileLayout = oms.layout.LocalMobileLayout.current
    var reports by remember { mutableStateOf(InspectionReportsScreenCache.reports ?: emptyList()) }
    var search by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var subprojectFilter by remember { mutableStateOf<String?>(null) }
    var subprojectCodeFilter by remember { mutableStateOf<String?>(null) }
    var subprojectPartCodeFilter by remember { mutableStateOf<String?>(null) }
    var authorFilter by remember { mutableStateOf<String?>(null) }
    var inspectionYear by remember { mutableStateOf<String?>(null) }
    var inspectionMonth by remember { mutableStateOf<String?>(null) }
    val inspectionYears = remember(reports) {
        reports.map { it.report.inspectionDate.substringBefore('-') }
            .filter { it.length == 4 && it.all(Char::isDigit) }
            .distinct().sortedDescending()
    }
    var filtersExpanded by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(!InspectionReportsScreenCache.hasReusableReports()) }
    var loadFailed by remember { mutableStateOf(false) }
    oms.navigation.ReportRouteReadiness(loading, loadFailed)
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var reportToEdit by remember { mutableStateOf<ReportRow?>(null) }
    var reportToReview by remember { mutableStateOf<ReportRow?>(null) }
    var analytics by remember { mutableStateOf(InspectionReportsScreenCache.analytics) }
    var inspectionsChartExpanded by remember { mutableStateOf(!mobileLayout) }
    var eshsChartExpanded by remember { mutableStateOf(!mobileLayout) }
    val scope = rememberCoroutineScope()
    var sort by remember { mutableStateOf(ReportSort.Date) }
    var ascending by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    val contentScrollState = rememberScrollState()
    var reportListTopInRoot by remember { mutableStateOf(0f) }
    val reportListPadding = with(LocalDensity.current) { 16.dp.toPx() }
    var reloadKey by remember { mutableStateOf(0) }
    LaunchedEffect(reloadKey) {
        if (reloadKey == 0 && InspectionReportsScreenCache.hasReusableReports()) {
            loading = false
            loadFailed = false
            return@LaunchedEffect
        }
        loading = true; loadFailed = false
        try {
        val reportItems = OmsApiClient.inspectionReports()
        // No project context is required for an empty registry.  This keeps the
        // first Reports visit lightweight on a fresh deployment.
        if (reportItems.isNotEmpty()) ProjectRepository.refresh()
        val projectsById = ProjectRepository.projects.associateBy { it.id }
        reports = reportItems.map { item ->
            // The report itself is still valid if project context cannot be
            // refreshed (for example during a transient projects request).
            // Do not silently remove it from the registry in that case.
            val attachedProject = projectsById[item.projectUuid]
                ?: return@map ReportRow(item.projectUuid, "—", null, null, null, null, item.report)
            val ancestry = generateSequence(attachedProject) { current ->
                current.parentProjectUuid?.let(projectsById::get)
            }.toList().asReversed()
            val root = ancestry.firstOrNull() ?: attachedProject
            val projectName = root.name
            val subprojectName = ancestry.getOrNull(1)?.name
            val subprojectNameEn = ancestry.getOrNull(1)?.nameEn
            val subprojectCode = ancestry.getOrNull(1)?.siteNumber
            val subprojectPartCode = ancestry.getOrNull(2)?.siteNumber
            ReportRow(attachedProject.id, projectName, subprojectName, subprojectNameEn, subprojectCode, subprojectPartCode, item.report, ancestry.getOrNull(1)?.id)
        }.sortedByDescending { it.report.inspectionDate }
        InspectionReportsScreenCache.reports = reports
        InspectionReportsScreenCache.analytics = analytics
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            loadFailed = true
        } finally { loading = false }
    }
    val language = LocalizationManager.currentLanguage
    val subprojectLabels = remember(reports, language) {
        buildMap<String, String> {
            reports.forEach { row ->
                row.subprojectFilterKey()?.let { key ->
                    val name = row.localizedSubprojectName()?.takeIf(String::isNotBlank)
                        ?: row.subprojectNameEn?.takeIf(String::isNotBlank)
                    val code = row.subprojectCode?.takeIf(String::isNotBlank)
                    val label = listOfNotNull(name, code).distinct().joinToString(" — ")
                    if (label.isNotBlank()) put(key, label)
                }
            }
        }
    }
    LaunchedEffect(reloadKey) {
        try {
            analytics = OmsApiClient.inspectionAnalytics()
            InspectionReportsScreenCache.analytics = analytics
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
        }
    }
    val textOrder = remember(language) {
        oms.components.registryTextOrder(if (language == Language.EN) "en" else "uk-UA")
    }
    val visible = remember(reports, search, status, subprojectFilter, subprojectCodeFilter, subprojectPartCodeFilter, authorFilter, inspectionYear, inspectionMonth, sort, ascending, language) {
        fun byText(value: (ReportRow) -> String?): Comparator<ReportRow> {
            val order = if (ascending) textOrder else textOrder.reversed()
            return compareBy(nullsLast(order)) { row: ReportRow -> value(row)?.trim()?.takeIf(String::isNotBlank) }
        }
        val terms = search.optionSearchTerms()
        reports.asSequence().filter {
                it.matchesSearch(terms) &&
                inspectionMatchesPeriod(it.report.inspectionDate, inspectionYear, inspectionMonth) &&
                (status == null || it.report.status == status) &&
                (subprojectFilter == null || it.subprojectFilterKey() == subprojectFilter) &&
                (subprojectCodeFilter == null || it.subprojectCode == subprojectCodeFilter) &&
                (subprojectPartCodeFilter == null || it.subprojectPartCode == subprojectPartCodeFilter) &&
                (authorFilter == null || it.report.authorUsername == authorFilter)
        }.sortedWith(
            when (sort) {
                ReportSort.Date -> compareBy<ReportRow> { it.report.inspectionDate }
                    .let { if (ascending) it else it.reversed() }
                ReportSort.Status -> compareBy<ReportRow> { it.report.status }
                    .let { if (ascending) it else it.reversed() }
                ReportSort.Subproject -> byText { it.localizedSubprojectName() }
                ReportSort.SubprojectCode -> byText { it.subprojectCode }
                ReportSort.SubprojectPartCode -> byText { it.subprojectPartCode }
                ReportSort.Author -> byText { it.report.authorUsername }
            }
        ).toList()
    }
    fun selectReportProject(id: String?, code: String?, preferCode: Boolean) {
        val compatible = id == null || code == null ||
            reports.any { it.subprojectFilterKey() == id && it.subprojectCode == code }
        val nextId = id.takeIf { compatible || !preferCode }
        val nextCode = code.takeIf { compatible || preferCode }
        subprojectFilter = nextId
        subprojectCodeFilter = nextCode
        val part = subprojectPartCodeFilter ?: return
        if (reports.none { row ->
                row.subprojectPartCode == part &&
                    (nextId == null || row.subprojectFilterKey() == nextId) &&
                    (nextCode == null || row.subprojectCode == nextCode)
            }) subprojectPartCodeFilter = null
    }
    val activeFilterCount = listOf(status, subprojectFilter, subprojectCodeFilter, subprojectPartCodeFilter, authorFilter, inspectionYear, inspectionMonth).count { it != null }
    val hasSearchOrFilters = search.isNotEmpty() || activeFilterCount > 0
    fun resetFilters() {
        search = ""; status = null; subprojectFilter = null; subprojectCodeFilter = null
        subprojectPartCodeFilter = null; authorFilter = null
        inspectionYear = null; inspectionMonth = null
    }
    fun selectInspectionMonth(month: String) {
        // Charts describe the entire report registry. Clear older table-only
        // filters so their selection cannot contradict the chosen month's bar.
        resetFilters()
        inspectionMonth = month
        scope.launch {
            withFrameNanos { }
            contentScrollState.animateScrollTo((contentScrollState.value + reportListTopInRoot - reportListPadding)
                .toInt().coerceIn(0, contentScrollState.maxValue))
        }
    }
    fun selectSort(column: ReportSort) { if (sort == column) ascending = !ascending else { sort = column; ascending = true } }
    fun scrollBy(delta: Float) = scope.launch { contentScrollState.animateScrollBy(delta) }
    /** Keep the two report charts in sync without reloading the full registry. */
    fun refreshAnalytics() = scope.launch {
        runCatching { OmsApiClient.inspectionAnalytics() }
            .onSuccess { refreshed ->
                analytics = refreshed
                InspectionReportsScreenCache.analytics = refreshed
            }
    }

    @Composable
    fun ReportActions(row: ReportRow, compact: Boolean = false) {
        @Composable
        fun ReportAction(label: String, icon: ImageVector, onClick: () -> Unit) {
            if (!compact) {
                TableActionIconButton(label, icon, onClick)
                return
            }
            oms.components.OmsTooltipBox(tooltip = { Text(label) }) {
                oms.components.WorkspaceIconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
                    Icon(icon, label, Modifier.size(20.dp),
                        tint = if (icon == Icons.Default.Delete) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.primary)
                }
            }
        }
        if (canCreateReports) ReportAction(LocalizationManager.t("edit_inspection"), Icons.Default.Edit) { onEditInspection(row.report.uuid) }
        else if (!compact) Spacer(Modifier.width(32.dp))
        if (canReviewReports && row.report.status == "pending_review") {
            ReportAction(LocalizationManager.t("review_report"), Icons.Default.RateReview) { reportToReview = row }
        } else if (!compact) {
            Spacer(Modifier.width(32.dp))
        }
        ReportAction(LocalizationManager.t("open_source_file"), Icons.Default.FileDownload) {
            oms.data.openOmsDownload(oms.data.omsApiUrl("/inspection-reports/${row.report.uuid}/source-file"))
        }
        ReportAction(LocalizationManager.t("download_report_pdf"), Icons.Default.PictureAsPdf) {
            oms.data.openOmsDownload(oms.data.omsApiUrl("/inspection-reports/${row.report.uuid}/export-pdf"))
        }
        if (canCreateReports) ReportAction(LocalizationManager.t("delete_report"), Icons.Default.Delete) {
            val report = row.report
            val identity = listOf(
                report.inspectionCode.trim(),
                report.inspectionDate.toOmsDate()
            ).filter(String::isNotBlank).joinToString(" · ").ifBlank { row.title() }
            val project = row.localizedSubprojectName()?.takeIf(String::isNotBlank) ?: row.projectName
            val details = buildList {
                add(listOfNotNull(row.subprojectCode, project).filter(String::isNotBlank).distinct().joinToString(" — "))
                row.subprojectPartCode?.takeIf(String::isNotBlank)?.let {
                    add("${LocalizationManager.t("subproject_part_code_label")}: $it")
                }
                add("${LocalizationManager.t("status")}: ${LocalizationManager.t("${report.status}_status")}")
                report.authorUsername?.takeIf(String::isNotBlank)?.let {
                    add("${LocalizationManager.t("author")}: $it")
                }
                report.summary?.trim()?.takeIf {
                    it.isNotBlank() && !it.equals(project, true) && !it.equals(report.inspectionCode.trim(), true)
                }?.let { add(if (it.length > 180) it.take(180).trimEnd() + "…" else it) }
            }.filter(String::isNotBlank).joinToString("\n")
            deletion.showWithDetails(identity, details, null) { scope.launch {
                if (OmsApiClient.deleteInspectionReport(row.report.uuid)) {
                    reports = reports.filterNot { it.report.uuid == row.report.uuid }
                    InspectionReportsScreenCache.reports = reports
                    refreshAnalytics()
                }
                else errorMessage = LocalizationManager.t("error_delete_report")
            } }
        } else if (!compact) Spacer(Modifier.width(32.dp))
    }

    MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(onPrimary = Color.White)) {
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
            .padding(oms.layout.workspacePadding()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        oms.components.PageHeading(LocalizationManager.t("reports_title"), Icons.Default.FactCheck) {
            if (canCreateReports) oms.components.WorkspaceButton(onClick = onNewInspection) { Icon(Icons.Default.UploadFile, null); Spacer(Modifier.width(8.dp)); Text(LocalizationManager.t("new_inspection")) }
        }
        Surface(shape = MaterialTheme.shapes.large,
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                @Composable fun ReportSearch(modifier: Modifier) {
                    oms.components.WorkspaceSearchField(search, { search = it.safeTextInput(200) },
                        LocalizationManager.t("reports_search"), modifier = modifier)
                }
                @Composable fun ReportCount() {
                    if (!loading && !loadFailed) Text(LocalizationManager.t("reports_results")
                        .replace("{shown}", oms.components.formatGroupedNumber(visible.size.toLong()))
                        .replace("{total}", oms.components.formatGroupedNumber(reports.size.toLong())),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                @Composable fun FilterActions() {
                    oms.components.WorkspaceOutlinedButton(onClick = { filtersExpanded = !filtersExpanded }) {
                        Icon(Icons.Default.FilterList, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        Text(LocalizationManager.t(if (filtersExpanded) "hide_filters" else "show_filters") +
                            if (activeFilterCount > 0) " ($activeFilterCount)" else "")
                    }
                    if (!mobileLayout || hasSearchOrFilters) {
                        oms.components.WorkspaceTextButton(onClick = ::resetFilters, enabled = hasSearchOrFilters) {
                            Text(LocalizationManager.t("reset_filters"))
                        }
                    }
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
                    if (!mobileLayout && maxWidth >= 960.dp * scale) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            ReportSearch(Modifier.weight(1f))
                            ReportCount()
                            FilterActions()
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ReportSearch(Modifier.fillMaxWidth())
                            oms.components.WrappingActions(Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!mobileLayout) ReportCount()
                                FilterActions()
                            }
                        }
                    }
                }
                if (filtersExpanded) {
                    ReportFilters(
                        textOrder = textOrder,
                        subprojectLabels = subprojectLabels,
                        years = inspectionYears,
                        year = inspectionYear,
                        onYearChange = { inspectionYear = it; inspectionMonth = null },
                        reports = reports,
                        subprojectFilter = subprojectFilter,
                        onSubprojectFilterChange = { selectReportProject(it, subprojectCodeFilter, preferCode = false) },
                        subprojectCodeFilter = subprojectCodeFilter,
                        onSubprojectCodeFilterChange = { selectReportProject(subprojectFilter, it, preferCode = true) },
                        subprojectPartCodeFilter = subprojectPartCodeFilter,
                        onSubprojectPartCodeFilterChange = { subprojectPartCodeFilter = it },
                        statusFilter = status,
                        onStatusFilterChange = { status = it },
                        authorFilter = authorFilter,
                        onAuthorFilterChange = { authorFilter = it }
                    )
                }
                if (activeFilterCount > 0) {
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        subprojectFilter?.let { ActiveFilterChip(LocalizationManager.t("subproject"), subprojectLabels[it] ?: LocalizationManager.t("subproject")) { subprojectFilter = null } }
                        subprojectCodeFilter?.let { ActiveFilterChip(LocalizationManager.t("subproject_code"), it) { subprojectCodeFilter = null } }
                        subprojectPartCodeFilter?.let { ActiveFilterChip(LocalizationManager.t("subproject_part_code_label"), it) { subprojectPartCodeFilter = null } }
                        status?.let { ActiveFilterChip(LocalizationManager.t("status"), LocalizationManager.t("${it}_status")) { status = null } }
                        inspectionYear?.let { ActiveFilterChip(LocalizationManager.t("inspection_year_filter"), it) { inspectionYear = null; inspectionMonth = null } }
                        inspectionMonth?.let { ActiveFilterChip(LocalizationManager.t("inspection_month_filter"), "${it.toMonthName()} ${it.take(4)}") { inspectionMonth = null } }
                        authorFilter?.let { ActiveFilterChip(LocalizationManager.t("uploaded_by_short"), it) { authorFilter = null } }
                    }
                }
                if (mobileLayout) ReportCount()
            }
        }
        if (!loading && !loadFailed && visible.isEmpty()) {
            Surface(shape = MaterialTheme.shapes.large,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Column(Modifier.fillMaxWidth().padding(if (mobileLayout) 12.dp else 24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (mobileLayout) 6.dp else 12.dp)) {
                    Icon(Icons.AutoMirrored.Filled.FactCheck, null, Modifier.size(if (mobileLayout) 28.dp else 36.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(LocalizationManager.t(if (hasSearchOrFilters) "reports_no_matches" else "no_reports"),
                        style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    if (hasSearchOrFilters) {
                        Text(LocalizationManager.t("reports_no_matches_hint"), color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
        if (loading) oms.components.ContentState(LocalizationManager.t("loading_records"), loading = true)
        if (loadFailed) oms.components.ContentState(LocalizationManager.t("load_records_error"), error = true, onRetry = { reloadKey++ })
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        oms.components.AdaptiveChartRow(
            first = {
                MetricsChart(
                    "inspections_by_month", "inspections_by_month_hint", analytics?.monthlyInspectionCounts.orEmpty(),
                    compact = true, expanded = inspectionsChartExpanded, onExpandedChange = { inspectionsChartExpanded = it },
                    onItemClick = ::selectInspectionMonth
                )
            },
            second = {
                MetricsChart(
                    "eshs_violations_by_month", "eshs_violations_by_month_hint", analytics?.monthlyEshsViolations.orEmpty(),
                    compact = true, expanded = eshsChartExpanded, onExpandedChange = { eshsChartExpanded = it },
                    onItemClick = ::selectInspectionMonth
                )
            }
        )
        Spacer(Modifier.fillMaxWidth().height(1.dp).onGloballyPositioned { reportListTopInRoot = it.positionInRoot().y })
        var pageSize by oms.components.rememberTablePageSize("reports")
        var page by remember(search, status, subprojectFilter, subprojectCodeFilter, subprojectPartCodeFilter,
            authorFilter, inspectionYear, inspectionMonth, sort, ascending, language) { mutableStateOf(0) }
        val pageCount = if (visible.isEmpty()) 1 else (visible.size - 1) / pageSize + 1
        val currentPage = page.coerceIn(0, pageCount - 1)
        val pageRows = visible.drop(currentPage * pageSize).take(pageSize)
        @Composable
        fun ReportPagination(footer: Boolean) {
            fun returnToList() {
                if (footer) scope.launch {
                    val target = (contentScrollState.value + reportListTopInRoot - reportListPadding).toInt()
                    contentScrollState.animateScrollTo(target.coerceIn(0, contentScrollState.maxValue))
                }
            }
            oms.components.AdaptivePagination(sizeControls = {
                oms.components.PageSizePicker(pageSize, {
                    if (it != pageSize) {
                        page = oms.components.pageAfterResize(currentPage, pageSize, it)
                        pageSize = it
                        returnToList()
                    }
                })
            }, navigation = {
                oms.components.PageNavigation(currentPage, pageCount,
                    oms.components.pageSummary(currentPage, pageCount, pageSize, visible.size)) {
                    page = it
                    returnToList()
                }
            })
        }
        if (visible.size > 20) ReportPagination(footer = false)
        if (mobileLayout) {
            if (visible.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InlineOptionPicker(ReportSort.entries.toList(), sort, LocalizationManager.t("reports_sort"),
                        onSelect = { sort = it }, itemLabel = { LocalizationManager.t(it.labelKey()) }, modifier = Modifier.weight(1f))
                    oms.components.MobileSortDirectionButton(ascending) { ascending = !ascending }
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    pageRows.forEach { row ->
                        ReportMobileCard(row, onPreview = { onPreviewInspection(row.report.uuid) }) {
                            ReportActions(row, compact = true)
                        }
                    }
                }
            }
        } else {
            // Card clips translated children in Web/Wasm.  A drawn surface keeps
            // the same light table background while allowing its header to stick
            // above the scrolling page.
            BoxWithConstraints(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
                val tableWidth = (maxWidth - 32.dp).coerceAtLeast(reportTableWidth)
                oms.components.ScrollableTable(
                    Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 16.dp),
                    pageScrollState = contentScrollState,
                    header = {
                        ReportTableHeader(sort, ascending, tableWidth, ::selectSort)
                        HorizontalDivider()
                    }
                ) {
                    pageRows.forEach { row ->
                        Row(Modifier.width(tableWidth).tableRowHover().padding(vertical = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Row(Modifier.width(reportDateWidth), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TableActionIconButton(LocalizationManager.t("preview_report"), Icons.Default.Visibility) {
                                    onPreviewInspection(row.report.uuid)
                                }
                                Column(Modifier.weight(1f).padding(end = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(row.report.inspectionDate.toOmsDate())
                                    row.report.inspectionCode.takeIf { it.isNotBlank() }?.let { code ->
                                        ExpandableTableText(code, Modifier.fillMaxWidth(), maxLines = 1,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                            ReportIdentity(row, Modifier.weight(1f).padding(end = 8.dp), mobile = false)
                            ExpandableTableText(row.subprojectCode ?: "—", Modifier.width(150.dp).padding(end = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            ExpandableTableText(row.subprojectPartCode ?: "—", Modifier.width(160.dp).padding(end = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Box(Modifier.width(130.dp)) { ReportStatusChip(row.report.status) }
                            ExpandableTableText(row.report.authorUsername ?: "—", Modifier.width(110.dp).padding(end = 8.dp))
                            Row(Modifier.width(reportActionsWidth), horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically) {
                                ReportActions(row)
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
        if (pageCount > 1) ReportPagination(footer = true)
        }
        errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
    reportToEdit?.let { report -> WasmSafeOverlay(onDismiss = { reportToEdit = null }, errorMessage = errorMessage) {
        ReportEditorDialog(
            report = report,
            canMoveReports = canMoveReports,
            canChangeStatus = canReviewReports,
            onDismiss = { reportToEdit = null },
            onSave = { date, summary, inspectionType, latitude, longitude, targetProjectUuid, requestedStatus ->
                scope.launch {
                    runCatching {
                        var updated = OmsApiClient.updateInspectionReport(
                            report.report.uuid, date, summary, null, inspectionType, latitude, longitude
                        )
                        if (targetProjectUuid != report.projectUuid && !OmsApiClient.moveInspectionReport(report.report.uuid, targetProjectUuid)) {
                            throw IllegalStateException(LocalizationManager.t("error_move_report"))
                        }
                        if (requestedStatus != null && requestedStatus != updated.status) {
                            updated = OmsApiClient.updateInspectionReportStatus(report.report.uuid, requestedStatus)
                        }
                        updated
                    }
                        .onSuccess { updated ->
                            val target = ProjectRepository.projects.firstOrNull { it.id == targetProjectUuid }
                            reports = reports.map {
                                if (it.report.uuid != updated.uuid) it else {
                                    val ancestry = target?.let { selected ->
                                        generateSequence(selected) { current -> current.parentProjectUuid?.let { parentUuid -> ProjectRepository.projects.firstOrNull { project -> project.id == parentUuid } } }
                                            .toList().asReversed()
                                    }.orEmpty()
                                    it.copy(
                                        projectUuid = targetProjectUuid,
                                        projectName = ancestry.firstOrNull()?.name ?: it.projectName,
                                        subprojectUuid = ancestry.getOrNull(1)?.id,
                                        subprojectName = ancestry.getOrNull(1)?.name,
                                        subprojectNameEn = ancestry.getOrNull(1)?.nameEn,
                                        subprojectCode = ancestry.getOrNull(1)?.siteNumber,
                                        subprojectPartCode = ancestry.getOrNull(2)?.siteNumber,
                                        report = updated
                                    )
                                }
                            }
                            InspectionReportsScreenCache.reports = reports
                            reportToEdit = null
                        }
                        .onFailure {
                            errorMessage = LocalizationManager.t("error_update_report")
                                .replace("{message}", it.message ?: LocalizationManager.t("unknown_error"))
                        }
                }
            }
        )
    } }
    reportToReview?.let { report -> WasmSafeOverlay(onDismiss = { reportToReview = null }, errorMessage = errorMessage) {
        ReviewReportDialog(
            report = report,
            onDismiss = { reportToReview = null },
            onReview = { action, reason ->
                scope.launch {
                    runCatching { OmsApiClient.reviewInspectionReport(report.report.uuid, action, reason) }
                        .onSuccess { reviewed ->
                            reports = reports.map { if (it.report.uuid == reviewed.uuid) it.copy(report = reviewed) else it }
                            InspectionReportsScreenCache.reports = reports
                            reportToReview = null
                        }
                        .onFailure { errorMessage = LocalizationManager.t("error_review_report").replace("{message}", it.message ?: LocalizationManager.t("unknown_error")) }
                }
            }
        )
    } }
    }
    }
}

/** Read-only browser preview of the stored XLS/XLSX source. */
@Composable
private fun ReportPreviewDialog(report: ReportRow, onDismiss: () -> Unit) {
    var preview by remember(report.report.uuid) { mutableStateOf<ApiInspectionReportPreview?>(null) }
    var photos by remember(report.report.uuid) { mutableStateOf<List<ApiInspectionPhoto>>(emptyList()) }
    var failed by remember(report.report.uuid) { mutableStateOf(false) }
    var selectedSheet by remember(report.report.uuid) { mutableStateOf(0) }
    val contentScroll = rememberScrollState()
    val tableScroll = rememberScrollState()
    LaunchedEffect(report.report.uuid) {
        failed = false
        photos = emptyList()
        runCatching { OmsApiClient.inspectionReportPreview(report.report.uuid) }
            .onSuccess { loadedPreview ->
            preview = loadedPreview
            selectedSheet = 0
        }
            .onFailure { failed = true }
    }
    // Embedded image extraction for old XLSX reports can take substantially
    // longer than parsing the report itself. Do not make the preview wait for
    // that optional evidence: render the report after its own request and
    // hydrate photographs independently once Compose has painted the dialog.
    LaunchedEffect(report.report.uuid, preview?.fileName) {
        if (preview == null || failed) return@LaunchedEffect
        delay(250)
        photos = runCatching { OmsApiClient.inspectionPhotos(report.report.uuid) }
            .getOrDefault(emptyList())
    }
    Card(
        Modifier.widthIn(max = 920.dp).fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            Modifier.padding(20.dp).heightIn(max = 680.dp).verticalScroll(contentScroll),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(LocalizationManager.t("report_preview"), style = MaterialTheme.typography.titleLarge)
                    Text(report.title(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    preview?.let { Text(it.fileName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                TableActionIconButton(LocalizationManager.t("close"), Icons.Default.Close, onDismiss)
            }
            when {
                preview == null && !failed -> oms.components.ContentState(LocalizationManager.t("loading_records"), loading = true)
                failed -> oms.components.ContentState(LocalizationManager.t("report_preview_failed"), error = true)
                else -> {
                    val loaded = requireNotNull(preview)
                    if (loaded.fileName.endsWith(".pdf", true)) {
                        Text(LocalizationManager.t("inspection_pdf_readonly"))
                        oms.components.WorkspaceOutlinedButton(onClick = {
                            oms.data.openOmsDownload(OmsApiClient.inspectionReportPdfUrl(report.report.uuid))
                        }) { Text(LocalizationManager.t("download_report_pdf")) }
                    } else if (loaded.manual != null) {
                        ReadOnlySirReport(requireNotNull(loaded.manual), photos)
                    } else if (loaded.sheets.isEmpty()) {
                        Text(LocalizationManager.t("report_preview_empty"))
                    } else {
                        oms.components.WrappingActions(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            loaded.sheets.forEachIndexed { index, sheet ->
                                oms.components.WorkspaceFilterChip(
                                    selected = selectedSheet == index,
                                    onClick = { selectedSheet = index },
                                    label = { Text(sheet.name) }
                                )
                            }
                        }
                        val sheet = loaded.sheets.getOrNull(selectedSheet) ?: loaded.sheets.first()
                        if (sheet.rows.isEmpty()) Text(LocalizationManager.t("report_preview_empty"))
                        else ReportWorkbookPreview(sheet, tableScroll)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                oms.components.WorkspaceOutlinedButton(onClick = onDismiss) { Text(LocalizationManager.t("close")) }
            }
        }
    }
}

private data class PreviewSection(val title: String, val icon: ImageVector, val rows: IntRange)

/** Groups the standard SIR sheet exactly in the same reading order as its form. */
@Composable
private fun ReportWorkbookPreview(sheet: oms.data.ApiInspectionReportPreviewSheet, tableScroll: androidx.compose.foundation.ScrollState) {
    val isSir = sheet.name.equals("SIR", ignoreCase = true)
    val sections = if (isSir) listOf(
        PreviewSection(LocalizationManager.t("sir_report_header"), Icons.Default.Description, 1..5),
        PreviewSection(LocalizationManager.t("sir_personnel_weather"), Icons.Default.WbSunny, 6..10),
        PreviewSection(LocalizationManager.t("sir_ongoing_activities"), Icons.Default.Engineering, 11..26),
        PreviewSection(LocalizationManager.t("sir_ongoing_observations"), Icons.Default.FactCheck, 27..39),
        PreviewSection(LocalizationManager.t("sir_hse_observations"), Icons.Default.FactCheck, 40..46),
        PreviewSection(LocalizationManager.t("sir_quality_assessment"), Icons.Default.FactCheck, 47..55),
        PreviewSection(LocalizationManager.t("sir_inspector_section"), Icons.Default.Description, 56..Int.MAX_VALUE)
    ) else listOf(PreviewSection(sheet.name, Icons.Default.Description, 0..Int.MAX_VALUE))

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        sections.forEach { section ->
            val rows = sheet.rows.filter { it.rowNumber in section.rows }
            if (rows.isEmpty()) return@forEach
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    oms.components.FormSectionTitle(section.title, section.icon)
                    ReportWorkbookGrid(rows, tableScroll)
                }
            }
        }
    }
}

@Composable
private fun ReportWorkbookGrid(rows: List<oms.data.ApiInspectionReportPreviewRow>, scroll: androidx.compose.foundation.ScrollState) {
    val columns = rows.maxOfOrNull { it.cells.size } ?: 1
    Box(Modifier.fillMaxWidth().horizontalScroll(scroll)) {
        Column(Modifier.width((42 + columns * 140).dp)) {
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        row.rowNumber.toString(),
                        Modifier.width(42.dp).border(0.5.dp, MaterialTheme.colorScheme.outlineVariant).padding(6.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    (0 until columns).forEach { column ->
                        Text(
                            row.cells.getOrElse(column) { " " }.ifBlank { " " },
                            Modifier.width(140.dp).border(0.5.dp, MaterialTheme.colorScheme.outlineVariant).padding(6.dp).heightIn(min = 34.dp),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
}

/** The SIR template rendered in the same section order as the editable form. */
@Composable
internal fun ReadOnlySirReport(manual: ManualInspectionReportRequest, photos: List<ApiInspectionPhoto> = emptyList()) {
    val photoCaptionCandidates = manual.photoCaptionCandidates()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ReadOnlySirSection(LocalizationManager.t("sir_header_site"), Icons.Default.Description) {
            ReadOnlyFieldsTable(
                LocalizationManager.t("sir_inspection_organisation") to manual.projectName,
                LocalizationManager.t("contractor") to manual.contractor,
                LocalizationManager.t("sir_site_reference") to manual.siteReference,
                LocalizationManager.t("date_label") to manual.inspectionDate.toOmsDate(),
                LocalizationManager.t("inspection_type") to LocalizationManager.t(manual.inspectionType)
            )
        }
        ReadOnlySirSection(LocalizationManager.t("sir_representatives"), Icons.Default.Engineering) {
            ReadOnlyFieldsTable(
                LocalizationManager.t("sir_contractor_representative") to manual.contractorRepresentative,
                LocalizationManager.t("sir_qa_staff") to manual.qaStaff,
                LocalizationManager.t("sir_mctd_representative") to manual.mctdRepresentative
            )
        }
        ReadOnlySirSection(LocalizationManager.t("sir_personnel_weather"), Icons.Default.WbSunny) {
            ReadOnlyFieldsTable(
                LocalizationManager.t("sir_skilled_labor") to manual.skilledLabor,
                LocalizationManager.t("sir_unskilled_labor") to manual.unskilledLabor,
                LocalizationManager.t("sir_site_management") to manual.siteManagement,
                LocalizationManager.t("sir_weather_conditions") to manual.weather
            )
        }
        ReadOnlySirSection(LocalizationManager.t("sir_ongoing_activities"), Icons.Default.Engineering) {
            ReadOnlyActivitiesTable(manual.activities, photos, photoCaptionCandidates)
        }
        ReadOnlySirSection(LocalizationManager.t("sir_ongoing_observations"), Icons.Default.FactCheck) {
            if (manual.ongoingObservations.isEmpty()) PreviewEmpty()
            else ReadOnlyOngoingObservationsTable(manual.ongoingObservations, photos, photoCaptionCandidates)
        }
        ReadOnlySirSection(LocalizationManager.t("sir_hse_observations"), Icons.Default.FactCheck) {
            if (manual.hseObservations.isEmpty()) PreviewEmpty()
            else ReadOnlyHealthSafetyTable(manual.hseObservations)
        }
        ReadOnlySirSection(LocalizationManager.t("sir_quality_assessment"), Icons.Default.FactCheck) {
            if (manual.qualityRemarks.isEmpty()) PreviewEmpty()
            else ReadOnlyQualityAssessmentTable(manual.qualityRemarks, photos, photoCaptionCandidates)
        }
        ReadOnlySirSection(LocalizationManager.t("sir_progress_assessment"), Icons.Default.FactCheck) {
            if (manual.progressComment.isNullOrBlank() && manual.scheduleRemark.isNullOrBlank()) PreviewEmpty()
            else ReadOnlyProgressAssessmentTable(manual.progressComment, manual.scheduleRemark)
        }
        if (manual.purchasedMaterials.isNotEmpty()) ReadOnlySirSection(LocalizationManager.t("sir_purchased_materials"), Icons.Default.Description) {
            ReadOnlyPurchasedMaterialsTable(manual.purchasedMaterials, photos, photoCaptionCandidates)
        }
        ReadOnlySirSection(LocalizationManager.t("sir_inspector_section"), Icons.Default.Description) {
            ReadOnlyFieldsTable(
                LocalizationManager.t("sir_name") to manual.inspectorName,
                LocalizationManager.t("sir_title_field") to manual.inspectorTitle
            )
        }
    }
}

/** Compact labelled table for fixed SIR fields such as site data and staff. */
@Composable
private fun ReadOnlyFieldsTable(vararg fields: Pair<String, String?>) {
    val headerColor = MaterialTheme.colorScheme.surfaceVariant
    BoxWithConstraints(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        if (maxWidth < maxOf(600.dp, (fields.size * 220).dp)) {
            Column(Modifier.fillMaxWidth()) {
                fields.forEachIndexed { index, (label, value) ->
                    if (index > 0) HorizontalDivider()
                    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(label, style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(value?.takeIf(String::isNotBlank) ?: "—",
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().background(headerColor).padding(horizontal = 10.dp, vertical = 8.dp)) {
                    fields.forEach { (label, _) ->
                        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
                    fields.forEach { (_, value) ->
                        Text(value?.takeIf(String::isNotBlank) ?: "—", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

/** One column with shared heading, used for the free-text observation block. */
@Composable
private fun ReadOnlySingleColumnTable(header: String, values: List<String>) {
    val headerColor = MaterialTheme.colorScheme.surfaceVariant
    Column(
        Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        Text(header, Modifier.fillMaxWidth().background(headerColor).padding(horizontal = 10.dp, vertical = 8.dp), style = MaterialTheme.typography.labelMedium)
        values.forEach { value ->
            HorizontalDivider()
            Text(value, Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Progress and schedule remarks are one two-column row in the SIR worksheet. */
@Composable
private fun ReadOnlyProgressAssessmentTable(progressComment: String?, scheduleRemark: String?) {
    ReadOnlyFieldsTable(
        LocalizationManager.t("sir_progress_comments") to progressComment,
        LocalizationManager.t("sir_schedule_remarks") to scheduleRemark
    )
}

/** HSE observations stack on narrow screens and retain columns on desktop. */
@Composable
private fun ReadOnlyHealthSafetyTable(observations: List<oms.data.ManualHseObservationRequest>) {
    BoxWithConstraints(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        val compact = maxWidth < 660.dp
        Column(Modifier.fillMaxWidth()) {
            if (!compact) {
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(LocalizationManager.t("sir_hse_observations"), Modifier.weight(1.35f), style = MaterialTheme.typography.labelMedium)
                    Text("${LocalizationManager.t("yes")}/${LocalizationManager.t("no")}", Modifier.width(72.dp), style = MaterialTheme.typography.labelMedium)
                    Text(LocalizationManager.t("comments"), Modifier.weight(1.5f), style = MaterialTheme.typography.labelMedium)
                }
                HorizontalDivider()
            }
            observations.forEachIndexed { index, observation ->
                if (index > 0) HorizontalDivider()
                if (compact) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(LocalizationManager.hseObservation(observation.observation), style = MaterialTheme.typography.bodyMedium)
                        ReadOnlyHseAnswer(observation.answer)
                        Text(LocalizationManager.t("comments"), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(observation.comment?.takeIf(String::isNotBlank) ?: "—", style = MaterialTheme.typography.bodyMedium)
                    }
                } else {
                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(LocalizationManager.hseObservation(observation.observation), Modifier.weight(1.35f), style = MaterialTheme.typography.bodyMedium)
                        Box(Modifier.width(72.dp)) { ReadOnlyHseAnswer(observation.answer) }
                        Text(observation.comment?.takeIf(String::isNotBlank) ?: "—", Modifier.weight(1.5f),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadOnlyHseAnswer(answer: String?) {
    when {
        answer.equals("yes", true) -> oms.components.OmsBadge(LocalizationManager.t("yes"), Color(0xFF2E7D32))
        answer.equals("no", true) -> oms.components.OmsBadge(LocalizationManager.t("no"), Color(0xFFC62828))
        else -> Text(answer?.takeIf(String::isNotBlank) ?: "—", style = MaterialTheme.typography.bodyMedium)
    }
}

/** Quality assessment mirrors its four-column XLS block: one header, many rows. */
@Composable
private fun ReadOnlyQualityAssessmentTable(
    remarks: List<oms.data.ManualRemarkRequest>,
    photos: List<ApiInspectionPhoto>,
    photoCaptionCandidates: List<String>
) {
    val headerColor = MaterialTheme.colorScheme.surfaceVariant
    ReadablePreviewTable {
        Row(Modifier.fillMaxWidth().background(headerColor).padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(LocalizationManager.t("sir_quality_work"), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            Text(LocalizationManager.t("sir_quality_comment"), Modifier.weight(1.4f), style = MaterialTheme.typography.labelMedium)
            Text(LocalizationManager.t("sir_quality_rectification"), Modifier.weight(1.4f), style = MaterialTheme.typography.labelMedium)
            Text(LocalizationManager.t("sir_quality_status"), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            Text(LocalizationManager.t("photos"), Modifier.weight(.8f), style = MaterialTheme.typography.labelMedium)
        }
        remarks.forEachIndexed { index, remark ->
            if (index > 0) HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
                Text(remark.work.ifBlank { "—" }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(remark.comment.ifBlank { "—" }, Modifier.weight(1.4f), style = MaterialTheme.typography.bodyMedium)
                Text(remark.rectification?.takeIf(String::isNotBlank) ?: "—", Modifier.weight(1.4f), style = MaterialTheme.typography.bodyMedium)
                Text(remark.status?.takeIf(String::isNotBlank) ?: "—", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                val remarkPhotos = (
                    photos.forAssociation("quality-$index") +
                        photos.forImportedCaptions(
                            listOf(remark.comment),
                            photoCaptionCandidates
                        )
                    ).distinctBy { it.uuid }
                if (remarkPhotos.isEmpty()) Text("—", Modifier.weight(.8f), style = MaterialTheme.typography.bodyMedium)
                else InspectionActivityPhotoGallery(
                    activityKey = "quality-$index",
                    photos = remarkPhotos,
                    modifier = Modifier.weight(.8f),
                    nativeGallery = false
                )
            }
        }
    }
}

/** Purchased materials mirror their four-column XLS block: one header, many rows. */
@Composable
private fun ReadOnlyPurchasedMaterialsTable(
    materials: List<oms.data.ManualPurchasedMaterialRequest>,
    photos: List<ApiInspectionPhoto>,
    photoCaptionCandidates: List<String>
) {
    val headerColor = MaterialTheme.colorScheme.surfaceVariant
    ReadablePreviewTable {
        Row(Modifier.fillMaxWidth().background(headerColor).padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(LocalizationManager.t("sir_materials_equipment"), Modifier.weight(1.25f), style = MaterialTheme.typography.labelMedium)
            Text(LocalizationManager.t("sir_material_characteristics"), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            Text(LocalizationManager.t("sir_material_per_ded"), Modifier.weight(.7f), style = MaterialTheme.typography.labelMedium)
            Text(LocalizationManager.t("sir_material_notes"), Modifier.weight(1.25f), style = MaterialTheme.typography.labelMedium)
            Text(LocalizationManager.t("photos"), Modifier.weight(.8f), style = MaterialTheme.typography.labelMedium)
        }
        materials.forEachIndexed { index, material ->
            if (index > 0) HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
                Text(material.materialsAndEquipment.ifBlank { "—" }, Modifier.weight(1.25f), style = MaterialTheme.typography.bodyMedium)
                Text(material.characteristics?.takeIf(String::isNotBlank) ?: "—", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Box(Modifier.weight(.7f), contentAlignment = Alignment.TopCenter) {
                    if (material.perDed.equals("yes", true)) {
                        oms.components.OmsBadge(LocalizationManager.t("yes"), Color(0xFF2E7D32))
                    } else {
                        oms.components.OmsBadge(LocalizationManager.t("no"), Color(0xFFC62828))
                    }
                }
                Text(material.notes?.takeIf(String::isNotBlank) ?: "—", Modifier.weight(1.25f), style = MaterialTheme.typography.bodyMedium)
                val materialPhotos = (
                    photos.forAssociation("material-$index") +
                        photos.forImportedCaptions(listOf(material.materialsAndEquipment), photoCaptionCandidates)
                    ).distinctBy { it.uuid }
                if (materialPhotos.isEmpty()) Text("—", Modifier.weight(.8f), style = MaterialTheme.typography.bodyMedium)
                else InspectionActivityPhotoGallery(
                    activityKey = "material-$index",
                    photos = materialPhotos,
                    modifier = Modifier.weight(.8f),
                    nativeGallery = false
                )
            }
        }
    }
}

/** The workbook's current-work section: headers appear once, each job is a row. */
@Composable
private fun ReadOnlyActivitiesTable(
    activities: List<oms.data.ManualActivityRequest>,
    photos: List<ApiInspectionPhoto>,
    photoCaptionCandidates: List<String>
) {
    if (activities.isEmpty()) {
        PreviewEmpty()
        return
    }
    val headerColor = MaterialTheme.colorScheme.surfaceVariant
    ReadablePreviewTable {
        Row(Modifier.fillMaxWidth().background(headerColor).padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(LocalizationManager.t("sir_activity_location"), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            Text(LocalizationManager.t("sir_activity_description"), Modifier.weight(2f), style = MaterialTheme.typography.labelMedium)
            Text(LocalizationManager.t("sir_activity_remarks"), Modifier.weight(1.5f), style = MaterialTheme.typography.labelMedium)
            Text(LocalizationManager.t("photos"), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
        }
        activities.forEachIndexed { index, activity ->
            if (index > 0) HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp), verticalAlignment = Alignment.Top) {
                Text(activity.location.ifBlank { "—" }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Text(activity.description.ifBlank { "—" }, Modifier.weight(2f), style = MaterialTheme.typography.bodyMedium)
                Text(activity.remarks?.takeIf(String::isNotBlank) ?: "—", Modifier.weight(1.5f), style = MaterialTheme.typography.bodyMedium)
                val activityPhotos = (
                    photos.forAssociation("activity-$index") +
                        photos.forImportedCaptions(listOf(activity.description), photoCaptionCandidates)
                    ).distinctBy { it.uuid }
                if (activityPhotos.isEmpty()) Text("—", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                else InspectionActivityPhotoGallery(
                    activityKey = "activity-$index",
                    photos = activityPhotos,
                    modifier = Modifier.weight(1f),
                    nativeGallery = false
                )
            }
        }
    }
}

/**
 * New uploads carry a stable, row-specific association marker.  Descriptions
 * are deliberately not used: the same text may appear in several SIR blocks.
 */
private fun List<ApiInspectionPhoto>.forAssociation(key: String): List<ApiInspectionPhoto> =
    filter { it.associationKey() == key }

private fun ApiInspectionPhoto.associationKey(): String? =
    Regex("\\[oms:([^\\]]+)\\]", RegexOption.IGNORE_CASE)
        .find(fileName.substringBeforeLast('.', fileName))
        ?.groupValues
        ?.getOrNull(1)

/**
 * Historical XLSX uploads have captions but no OMS row marker.  Match an
 * unmarked photo only when that caption occurs in exactly one SIR row; this
 * prevents identical text in two sections from leaking evidence to the wrong
 * work or remark.
 */
private fun List<ApiInspectionPhoto>.forImportedCaptions(
    captions: List<String?>,
    allCandidates: List<String>
): List<ApiInspectionPhoto> {
    val normalizedCaptions = captions.mapNotNull { it?.normalizedInspectionPhotoCaption() }
        .filter(String::isNotBlank)
        .filter { caption -> allCandidates.count { it.normalizedInspectionPhotoCaption() == caption } == 1 }
        .toSet()
    if (normalizedCaptions.isEmpty()) return emptyList()
    return filter { photo ->
        photo.associationKey() == null &&
            photo.fileName.normalizedInspectionPhotoCaption() in normalizedCaptions
    }
}

private fun String.normalizedInspectionPhotoCaption(): String =
    substringBeforeLast('.', this)
        .replace(Regex("\\s*\\[oms:[^\\]]+\\]", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\s*\\[photo\\s+\\d+\\]", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\s*\\(\\d+\\s*/\\s*\\d+\\)\\s*$"), "")
        .toInspectionPhotoNamePrefix()
        .lowercase()

private fun oms.data.ManualInspectionReportRequest.photoCaptionCandidates(): List<String> = buildList {
    activities.map { it.description }.filter(String::isNotBlank).forEach(::add)
    ongoingObservations.filter(String::isNotBlank).forEach(::add)
    qualityRemarks.forEach { remark ->
        remark.comment.takeIf(String::isNotBlank)?.let(::add)
    }
    purchasedMaterials.map { it.materialsAndEquipment }.filter(String::isNotBlank).forEach(::add)
}

/** Photos are captioned with the matching OBSERVANCES ON ONGOING ACTIVITIES row. */
@Composable
private fun ReadOnlyOngoingObservationsTable(
    observations: List<String>,
    photos: List<ApiInspectionPhoto>,
    photoCaptionCandidates: List<String>
) {
    BoxWithConstraints(Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        val compact = maxWidth < 660.dp
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(LocalizationManager.t("sir_ongoing_observations"), Modifier.weight(3f), style = MaterialTheme.typography.labelMedium)
                if (!compact) Text(LocalizationManager.t("photos"), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
            }
            HorizontalDivider()
            observations.forEachIndexed { index, observation ->
                if (index > 0) HorizontalDivider()
                val observationPhotos = (
                    photos.forAssociation("observation-$index") +
                        photos.forImportedCaptions(listOf(observation), photoCaptionCandidates)
                    ).distinctBy { it.uuid }
                val photoContent: @Composable (Modifier) -> Unit = { modifier ->
                    if (observationPhotos.isEmpty()) {
                        Text(if (compact) "${LocalizationManager.t("photos")}: —" else "—",
                            modifier, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        InspectionActivityPhotoGallery(
                            activityKey = "observation-$index",
                            photos = observationPhotos,
                            modifier = modifier,
                            nativeGallery = false
                        )
                    }
                }
                if (compact) {
                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(observation, style = MaterialTheme.typography.bodyMedium)
                        photoContent(Modifier.fillMaxWidth())
                    }
                } else {
                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(observation, Modifier.weight(3f), style = MaterialTheme.typography.bodyMedium)
                        photoContent(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

private fun String.toInspectionPhotoNamePrefix(): String =
    replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]+"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(220)

@Composable
private fun ReadOnlySirSection(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            oms.components.FormSectionTitle(title, icon)
            content()
        }
    }
}

@Composable
private fun PreviewEmpty() = Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant)

/** Shared spacing and scrolling for report forms, including narrow overlays. */
@Composable
private fun ReportDialogContent(
    spacing: androidx.compose.ui.unit.Dp,
    content: @Composable ColumnScope.() -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val contentPadding = if (maxWidth < 600.dp) 12.dp else 20.dp
        Column(
            Modifier.fillMaxWidth().heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState()).padding(contentPadding),
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content
        )
    }
}

@Composable
private fun ReportEditorDialog(
    report: ReportRow,
    canMoveReports: Boolean,
    canChangeStatus: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, String, Double?, Double?, String, String?) -> Unit
) {
    var date by remember(report.report.uuid) { mutableStateOf(report.report.inspectionDate) }
    var summary by remember(report.report.uuid) { mutableStateOf(report.report.summary.orEmpty()) }
    var inspectionType by remember(report.report.uuid) { mutableStateOf(report.report.inspectionType) }
    var status by remember(report.report.uuid) { mutableStateOf(report.report.status) }
    var latitude by remember(report.report.uuid) { mutableStateOf(report.report.latitude?.toString().orEmpty()) }
    var longitude by remember(report.report.uuid) { mutableStateOf(report.report.longitude?.toString().orEmpty()) }
    val projects = ProjectRepository.projects
    val projectsById = remember(projects) { projects.associateBy { it.id } }
    val initialAncestry = remember(report.report.uuid, projects) {
        projectsById[report.projectUuid]?.let { target ->
            generateSequence(target) { current -> current.parentProjectUuid?.let(projectsById::get) }.toList().asReversed()
        }.orEmpty()
    }
    var selectedProjectUuid by remember(report.report.uuid, projects) { mutableStateOf(initialAncestry.getOrNull(0)?.id) }
    var selectedSubprojectUuid by remember(report.report.uuid, projects) { mutableStateOf(initialAncestry.getOrNull(1)?.id) }
    var selectedSubprojectPartUuid by remember(report.report.uuid, projects) { mutableStateOf(initialAncestry.getOrNull(2)?.id) }
    val targetProjectUuid = selectedSubprojectPartUuid ?: selectedSubprojectUuid ?: selectedProjectUuid ?: report.projectUuid
    val latitudeValue = latitude.replace(',', '.').toDoubleOrNull()
    val longitudeValue = longitude.replace(',', '.').toDoubleOrNull()
    val latitudeInvalid = latitude.isNotBlank() && (latitudeValue == null || latitudeValue !in -90.0..90.0)
    val longitudeInvalid = longitude.isNotBlank() && (longitudeValue == null || longitudeValue !in -180.0..180.0)
    val valid = date.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) && !latitudeInvalid && !longitudeInvalid
    Card(Modifier.widthIn(max = 720.dp).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        ReportDialogContent(spacing = 12.dp) {
            Text(LocalizationManager.t("edit_inspection"), style = MaterialTheme.typography.titleLarge)
            ReportLocationSelector(
                projects = projects,
                selectedProjectUuid = selectedProjectUuid,
                selectedSubprojectUuid = selectedSubprojectUuid,
                selectedSubprojectPartUuid = selectedSubprojectPartUuid,
                onProjectSelect = { selectedProjectUuid = it; selectedSubprojectUuid = null; selectedSubprojectPartUuid = null },
                onSubprojectSelect = { selectedSubprojectUuid = it; selectedSubprojectPartUuid = null },
                onSubprojectPartSelect = { selectedSubprojectPartUuid = it },
                enabled = canMoveReports
            )
            OmsDateField(date, { date = it }, LocalizationManager.t("date"), Modifier.fillMaxWidth(), true)
            InlineOptionPicker(
                options = listOf("planned", "unplanned", "final"),
                selected = inspectionType,
                prompt = LocalizationManager.t("inspection_type"),
                onSelect = { inspectionType = it },
                itemLabel = { LocalizationManager.t(it) },
                showSelectionContext = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (canChangeStatus) {
                InlineOptionPicker(
                    options = listOf("draft", "pending_review", "completed"),
                    selected = status,
                    prompt = LocalizationManager.t("status"),
                    onSelect = { status = it },
                    itemLabel = { LocalizationManager.t("${it}_status") },
                    showSelectionContext = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            OutlinedTextField(
                value = summary,
                onValueChange = { summary = it.safeTextInput(500) },
                label = { Text(LocalizationManager.t("report_title")) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3
            )
            oms.components.ResponsiveFormRow { fieldModifier ->
                OutlinedTextField(
                    value = latitude,
                    onValueChange = { value -> value.coordinateInputOrNull()?.let { latitude = it } },
                    label = { Text(LocalizationManager.t("latitude")) },
                    modifier = fieldModifier,
                    singleLine = true,
                    isError = latitudeInvalid
                )
                OutlinedTextField(
                    value = longitude,
                    onValueChange = { value -> value.coordinateInputOrNull()?.let { longitude = it } },
                    label = { Text(LocalizationManager.t("longitude")) },
                    modifier = fieldModifier,
                    singleLine = true,
                    isError = longitudeInvalid
                )
            }
            Text(LocalizationManager.t("attachments"), style = MaterialTheme.typography.titleSmall)
            oms.components.WrappingActions(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                oms.components.WorkspaceOutlinedButton(onClick = {
                    openInspectionSourceReplacement(report.report.uuid) { }
                }) {
                    Icon(Icons.Default.UploadFile, null)
                    Spacer(Modifier.width(6.dp))
                    Text(LocalizationManager.t("replace_source_file"))
                }
                oms.components.WorkspaceOutlinedButton(onClick = {
                    openInspectionPhotoUpload(report.report.uuid) { }
                }) {
                    Icon(Icons.Default.PhotoCamera, null)
                    Spacer(Modifier.width(6.dp))
                    Text(LocalizationManager.t("upload_photo"))
                }
            }
            oms.components.WrappingActions(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                oms.components.WorkspaceOutlinedButton(onClick = onDismiss) { Text(LocalizationManager.t("cancel")) }
                oms.components.WorkspaceButton(
                    onClick = {
                        onSave(
                            date, summary, inspectionType, latitudeValue, longitudeValue, targetProjectUuid,
                            status.takeIf { canChangeStatus }
                        )
                    },
                    enabled = valid
                ) { Text(LocalizationManager.t("save")) }
            }
        }
    }
}

/** Three-level placement picker for changing where an existing SIR belongs. */
@Composable
private fun ReportLocationSelector(
    projects: List<oms.model.Project>,
    selectedProjectUuid: String?,
    selectedSubprojectUuid: String?,
    selectedSubprojectPartUuid: String?,
    onProjectSelect: (String) -> Unit,
    onSubprojectSelect: (String) -> Unit,
    onSubprojectPartSelect: (String) -> Unit,
    enabled: Boolean
) {
    val rootProjects = projects.filter { it.projectType.equals("project", true) }
    val subprojects = projects.filter { it.projectType.equals("subproject", true) && it.parentProjectUuid == selectedProjectUuid }
    val parts = projects.filter { it.projectType.equals("subproject_part", true) && it.parentProjectUuid == selectedSubprojectUuid }
    fun label(project: oms.model.Project) = if (project.siteNumber.equals(project.localizedName(), true)) project.localizedName() else "${project.siteNumber} — ${project.localizedName()}"
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(LocalizationManager.t("report_location"), style = MaterialTheme.typography.titleSmall)
        InlineOptionPicker(
            rootProjects, rootProjects.firstOrNull { it.id == selectedProjectUuid }, LocalizationManager.t("select_project"),
            onSelect = { onProjectSelect(it.id) }, itemLabel = ::label, enabled = enabled
        )
        SearchableOptionPicker(
            subprojects, subprojects.firstOrNull { it.id == selectedSubprojectUuid }, LocalizationManager.t("select_subproject"),
            onSelect = { onSubprojectSelect(it.id) }, itemLabel = ::label, enabled = enabled && subprojects.isNotEmpty()
        )
        InlineOptionPicker(
            parts, parts.firstOrNull { it.id == selectedSubprojectPartUuid }, LocalizationManager.t("select_subproject_part"),
            onSelect = { onSubprojectPartSelect(it.id) }, itemLabel = ::label, enabled = enabled && parts.isNotEmpty()
        )
    }
}

@Composable
private fun ReviewReportDialog(
    report: ReportRow,
    onDismiss: () -> Unit,
    onReview: (action: String, rejectionReason: String?) -> Unit
) {
    var rejectionReason by remember(report.report.uuid) { mutableStateOf("") }
    Card(Modifier.widthIn(max = 720.dp).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        ReportDialogContent(spacing = 12.dp) {
            Text(LocalizationManager.t("review_inspection_report"), style = MaterialTheme.typography.titleLarge)
            Text(report.report.summary ?: LocalizationManager.t("inspection_report"))
            OutlinedTextField(
                value = rejectionReason,
                onValueChange = { rejectionReason = it.safeTextInput(4_000) },
                label = { Text(LocalizationManager.t("revision_reason")) },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3
            )
            oms.components.WrappingActions(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                oms.components.WorkspaceOutlinedButton(onClick = onDismiss) { Text(LocalizationManager.t("cancel")) }
                oms.components.WorkspaceOutlinedButton(
                    onClick = { onReview("reject", rejectionReason.trim()) },
                    enabled = rejectionReason.isNotBlank()
                ) { Text(LocalizationManager.t("return_for_revision")) }
                oms.components.WorkspaceButton(onClick = { onReview("approve", null) }) { Text(LocalizationManager.t("approve")) }
            }
        }
    }
}

@Composable
private fun FindingsDialog(report: ReportRow, onDismiss: () -> Unit) {
    var findings by remember(report.report.uuid) { mutableStateOf<List<oms.data.ApiInspectionFinding>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<oms.data.ApiInspectionFinding?>(null) }
    var adding by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun refresh() { scope.launch { findings = runCatching { OmsApiClient.inspectionFindings(report.report.uuid) }.getOrElse { error = LocalizationManager.t("error_load_findings"); emptyList() } } }
    LaunchedEffect(report.report.uuid) { refresh() }

    if (adding || editing != null) {
        FindingEditorDialog(
            finding = editing,
            onDismiss = { adding = false; editing = null },
            onSave = { category, severity, description, recommendation, isResolved ->
                scope.launch {
                    runCatching {
                        if (editing == null) OmsApiClient.createInspectionFinding(report.report.uuid, CreateInspectionFindingRequest(category, severity, description, recommendation))
                        else OmsApiClient.updateInspectionFinding(report.report.uuid, editing!!.uuid, UpdateInspectionFindingRequest(category, severity, description, recommendation, isResolved))
                    }.onSuccess { adding = false; editing = null; refresh() }
                        .onFailure { error = LocalizationManager.t("error_save_finding").replace("{message}", it.message ?: LocalizationManager.t("unknown_error")) }
                }
            }
        )
    } else Card(Modifier.widthIn(max = 820.dp).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        ReportDialogContent(spacing = 10.dp) {
            Text(LocalizationManager.t("inspection_findings"), style = MaterialTheme.typography.titleLarge)
                Text("${report.report.summary ?: LocalizationManager.t("inspection_report")} — ${report.projectName}", style = MaterialTheme.typography.bodySmall)
                if (findings.isEmpty()) Text(LocalizationManager.t("no_findings"))
                findings.forEach { finding ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("${finding.category} • ${LocalizationManager.t("severity_${finding.severity.lowercase()}")}${if (finding.isResolved) " • ${LocalizationManager.t("resolved")}" else ""}", style = MaterialTheme.typography.titleSmall)
                            Text(finding.description)
                            finding.recommendation?.let { Text("${LocalizationManager.t("recommendation")}: $it", style = MaterialTheme.typography.bodySmall) }
                            oms.components.WrappingActions(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                oms.components.WorkspaceTextButton(onClick = { editing = finding }) { Text(LocalizationManager.t("edit")) }
                                oms.components.WorkspaceTextButton(onClick = {
                                    scope.launch {
                                        runCatching { OmsApiClient.updateInspectionFinding(report.report.uuid, finding.uuid, UpdateInspectionFindingRequest(finding.category, finding.severity, finding.description, finding.recommendation, !finding.isResolved)) }
                                            .onSuccess { refresh() }.onFailure { error = LocalizationManager.t("error_update_finding") }
                                    }
                                }) { Text(if (finding.isResolved) LocalizationManager.t("reopen") else LocalizationManager.t("resolve")) }
                                oms.components.WorkspaceTextButton(onClick = {
                                    scope.launch {
                                        if (OmsApiClient.deleteInspectionFinding(report.report.uuid, finding.uuid)) refresh()
                                        else error = LocalizationManager.t("error_delete_finding")
                                    }
                                }) { Text(LocalizationManager.t("delete")) }
                            }
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            oms.components.WrappingActions(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                oms.components.WorkspaceOutlinedButton(onClick = onDismiss) { Text(LocalizationManager.t("close")) }
                oms.components.WorkspaceButton(onClick = { adding = true }) { Text(LocalizationManager.t("add_finding")) }
            }
        }
    }
}

@Composable
private fun FindingEditorDialog(
    finding: oms.data.ApiInspectionFinding?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String?, Boolean) -> Unit
) {
    var category by remember(finding?.uuid) { mutableStateOf(finding?.category ?: "") }
    var severity by remember(finding?.uuid) { mutableStateOf(finding?.severity ?: "medium") }
    var description by remember(finding?.uuid) { mutableStateOf(finding?.description ?: "") }
    var recommendation by remember(finding?.uuid) { mutableStateOf(finding?.recommendation ?: "") }
    var isResolved by remember(finding?.uuid) { mutableStateOf(finding?.isResolved ?: false) }
    Card(Modifier.widthIn(max = 720.dp).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        ReportDialogContent(spacing = 10.dp) {
            Text(if (finding == null) LocalizationManager.t("add_finding") else LocalizationManager.t("edit_finding"), style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(category, { category = it.safeTextInput(200) }, label = { Text(LocalizationManager.t("category")) }, modifier = Modifier.fillMaxWidth())
                oms.components.WrappingActions(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("low", "medium", "high", "critical").forEach { value -> oms.components.WorkspaceFilterChip(selected = severity == value, onClick = { severity = value }, label = { Text(LocalizationManager.t("severity_$value")) }) }
                }
                OutlinedTextField(description, { description = it.safeTextInput(8_000) }, label = { Text(LocalizationManager.t("description")) }, minLines = 3, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(recommendation, { recommendation = it.safeTextInput(8_000) }, label = { Text(LocalizationManager.t("recommendation")) }, minLines = 2, modifier = Modifier.fillMaxWidth())
                if (finding != null) oms.components.WorkspaceCheckbox(isResolved, { isResolved = it }, LocalizationManager.t("resolved"), Modifier.fillMaxWidth())
            oms.components.WrappingActions(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                oms.components.WorkspaceOutlinedButton(onClick = onDismiss) { Text(LocalizationManager.t("cancel")) }
                oms.components.WorkspaceButton(onClick = { onSave(category, severity, description, recommendation.ifBlank { null }, isResolved) }, enabled = category.isNotBlank() && description.isNotBlank()) { Text(LocalizationManager.t("save")) }
            }
        }
    }
}

private fun ReportSort.labelKey(): String = when (this) {
    ReportSort.Date -> "date"
    ReportSort.Subproject -> "subproject"
    ReportSort.SubprojectCode -> "subproject_code"
    ReportSort.SubprojectPartCode -> "subproject_part_code_label"
    ReportSort.Status -> "status"
    ReportSort.Author -> "uploaded_by_short"
}

@Composable
private fun ReportIdentity(row: ReportRow, modifier: Modifier, mobile: Boolean) {
    val project = row.localizedSubprojectName()?.takeIf { it.isNotBlank() } ?: row.projectName
    val summary = row.report.summary?.trim()?.takeUnless {
        it.isBlank() || it.equals(project.trim(), ignoreCase = true) ||
            it.equals(row.report.inspectionCode.trim(), ignoreCase = true)
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        ExpandableTableText(project.ifBlank { "—" }, Modifier.fillMaxWidth(), maxLines = 2,
            style = if (mobile) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodySmall)
        if (summary != null) {
            ExpandableTableText(summary, Modifier.fillMaxWidth(), maxLines = if (mobile) 2 else 1,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReportMobileCard(row: ReportRow, onPreview: () -> Unit, actions: @Composable () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(row.report.inspectionDate.toOmsDate(), style = MaterialTheme.typography.labelLarge)
                ReportStatusChip(row.report.status)
            }
            ReportIdentity(row, Modifier.fillMaxWidth(), mobile = true)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                row.report.inspectionCode.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                row.subprojectCode?.let {
                    Text(LocalizationManager.t("subproject_code") + ": " + it, style = MaterialTheme.typography.bodySmall)
                }
                row.subprojectPartCode?.let {
                    Text(LocalizationManager.t("subproject_part_code_label") + ": " + it, style = MaterialTheme.typography.bodySmall)
                }
                row.report.authorUsername?.takeIf { it.isNotBlank() }?.let {
                    Text(LocalizationManager.t("uploaded_by_short") + ": " + it, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            oms.components.WorkspaceButton(onClick = onPreview, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Visibility, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text(LocalizationManager.t("preview_report"))
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { actions() }
        }
    }
}

@Composable
private fun ReportFilters(
    textOrder: Comparator<String>,
    subprojectLabels: Map<String, String>,
    years: List<String>,
    year: String?,
    onYearChange: (String?) -> Unit,
    reports: List<ReportRow>,
    subprojectFilter: String?,
    onSubprojectFilterChange: (String?) -> Unit,
    subprojectCodeFilter: String?,
    onSubprojectCodeFilterChange: (String?) -> Unit,
    subprojectPartCodeFilter: String?,
    onSubprojectPartCodeFilterChange: (String?) -> Unit,
    statusFilter: String?,
    onStatusFilterChange: (String?) -> Unit,
    authorFilter: String?,
    onAuthorFilterChange: (String?) -> Unit
) {
    val subprojects = remember(subprojectLabels, textOrder) {
        subprojectLabels.keys.sortedWith(compareBy(textOrder) { subprojectLabels.getValue(it) })
    }
    fun options(rows: Sequence<ReportRow>, value: (ReportRow) -> String?) =
        rows.mapNotNull(value).filter(String::isNotBlank).distinct()
            .sortedWith(compareBy(textOrder) { it.trim() }).toList()

    val partCodes = remember(reports, subprojectFilter, subprojectCodeFilter, textOrder) {
        val matching = reports.asSequence()
            .filter { subprojectFilter == null || it.subprojectFilterKey() == subprojectFilter }
            .filter { subprojectCodeFilter == null || it.subprojectCode == subprojectCodeFilter }
        options(matching) { it.subprojectPartCode }
    }
    val subprojectCodes = remember(reports, textOrder) {
        options(reports.asSequence()) { it.subprojectCode }
    }
    val authors = remember(reports, textOrder) {
        options(reports.asSequence()) { it.report.authorUsername }
    }
    val statuses = listOf("draft", "pending_review", "rejected", "completed")

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 900.dp) 3 else if (maxWidth >= 540.dp) 2 else 1
        val gap = 8.dp
        val fieldWidth = (maxWidth - gap * (columns - 1) - 1.dp) / columns
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(gap), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (years.isNotEmpty()) {
                InlineOptionPicker(
                    options = years, selected = year, prompt = LocalizationManager.t("inspection_year_filter"),
                    onSelect = { onYearChange(it) }, showSelectionContext = true,
                    clearLabel = LocalizationManager.t("all"), onClear = { onYearChange(null) },
                    modifier = Modifier.width(fieldWidth)
                )
            }
            ReportSearchFilter("subproject", subprojects, subprojectFilter, onSubprojectFilterChange, Modifier.width(fieldWidth)) {
                subprojectLabels[it] ?: LocalizationManager.t("subproject")
            }
            ReportSearchFilter("subproject_code", subprojectCodes, subprojectCodeFilter, onSubprojectCodeFilterChange, Modifier.width(fieldWidth))
            ReportSearchFilter("subproject_part_code_label", partCodes, subprojectPartCodeFilter, onSubprojectPartCodeFilterChange, Modifier.width(fieldWidth))
            FilterDropdown(LocalizationManager.t("status"), statuses, statusFilter, onStatusFilterChange, Modifier.width(fieldWidth)) { LocalizationManager.t("${it}_status") }
            ReportSearchFilter("uploaded_by_short", authors, authorFilter, onAuthorFilterChange, Modifier.width(fieldWidth))
        }
    }
}

@Composable
private fun ReportSearchFilter(
    labelKey: String,
    options: List<String>,
    selected: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier,
    display: (String) -> String = { it }
) {
    val choices = remember(options) { listOf("") + options.filter(String::isNotBlank) }
    val all = LocalizationManager.t("all")
    SearchableOptionPicker(
        options = choices,
        selected = selected.orEmpty(),
        restoreSelectionOnDismiss = true,
        label = LocalizationManager.t(labelKey),
        onSelect = { onSelect(it.takeIf(String::isNotEmpty)) },
        itemLabel = { if (it.isEmpty()) all else display(it) },
        modifier = modifier,
        maxSuggestions = choices.size
    )
}

@Composable
internal fun ActiveFilterChip(label: String, value: String, onRemove: () -> Unit) {
    val text = "$label: $value"
    val mobile = oms.layout.LocalMobileLayout.current
    val displayText = remember(text, value, mobile) {
        androidx.compose.ui.text.buildAnnotatedString {
            append(text)
            if (!mobile && value.isNotEmpty()) {
                addStyle(
                    androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                    text.length - value.length, text.length
                )
            }
        }
    }
    var truncated by remember(text) { mutableStateOf(false) }
    val removeLabel = "${LocalizationManager.t("remove_filter")} · $text"
    Surface(
        modifier = if (mobile) Modifier else Modifier.widthIn(max = 380.dp),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
    ) {
        Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            oms.components.OmsTooltipBox(
                modifier = Modifier.weight(1f, fill = false),
                tooltip = { Text(text) },
                enabled = truncated,
                openOnPress = truncated
            ) {
                Text(
                    displayText, modifier = Modifier.padding(vertical = if (mobile) 6.dp else 4.dp),
                    style = if (mobile) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium,
                    maxLines = if (mobile) 2 else 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    onTextLayout = { truncated = it.hasVisualOverflow }
                )
            }
            oms.components.OmsTooltipBox(enabled = !mobile, tooltip = { Text(removeLabel) }) {
                oms.components.WorkspaceIconButton(
                    onClick = onRemove,
                    modifier = Modifier.size(if (mobile) 40.dp else 32.dp)
                ) {
                    Icon(Icons.Default.Close, removeLabel, Modifier.size(16.dp))
                }
            }
        }
    }
}

private val reportDateWidth = 144.dp
private val reportActionsWidth = 184.dp
private val reportTableWidth = reportDateWidth + (220 + 150 + 160 + 130 + 110).dp + reportActionsWidth

@Composable
private fun ReportTableHeader(sort: ReportSort, ascending: Boolean, tableWidth: androidx.compose.ui.unit.Dp, onSort: (ReportSort) -> Unit) {
    Row(Modifier.width(tableWidth).padding(vertical = 6.dp)) {
        SortableTableHeader(LocalizationManager.t("date"), sort == ReportSort.Date, ascending, { onSort(ReportSort.Date) }, Modifier.width(reportDateWidth))
        SortableTableHeader(LocalizationManager.t("subproject"), sort == ReportSort.Subproject, ascending, { onSort(ReportSort.Subproject) }, Modifier.weight(1f))
        SortableTableHeader(LocalizationManager.t("subproject_code"), sort == ReportSort.SubprojectCode, ascending, { onSort(ReportSort.SubprojectCode) }, Modifier.width(150.dp))
        SortableTableHeader(LocalizationManager.t("subproject_part_code_label"), sort == ReportSort.SubprojectPartCode, ascending, { onSort(ReportSort.SubprojectPartCode) }, Modifier.width(160.dp))
        SortableTableHeader(LocalizationManager.t("status"), sort == ReportSort.Status, ascending, { onSort(ReportSort.Status) }, Modifier.width(130.dp))
        SortableTableHeader(LocalizationManager.t("uploaded_by_short"), sort == ReportSort.Author, ascending, { onSort(ReportSort.Author) }, Modifier.width(110.dp))
        Box(Modifier.width(reportActionsWidth).height(52.dp), contentAlignment = Alignment.Center) {
            Text(LocalizationManager.t("actions"))
        }
    }
}

/** Preserve spreadsheet column widths inside the preview, not on the page. */
@Composable
private fun ReadablePreviewTable(content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val contentWidth = maxOf(maxWidth, 900.dp)
        val step = with(androidx.compose.ui.platform.LocalDensity.current) { maxWidth.toPx() * .8f }
        Column(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().horizontalScroll(scroll)) {
                Column(Modifier.width(contentWidth).border(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    content = content)
            }
            if (scroll.maxValue > 0) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    oms.components.TableScrollControls(scroll, stepDistance = step)
                }
            }
        }
    }
}

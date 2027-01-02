package oms.screens

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester

import oms.components.optionSearchTerms

import oms.components.rememberTablePageSize

import oms.components.toOmsDate
import oms.components.PageArrow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.clickable
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import oms.data.OmsApiClient
import oms.data.ProjectRepository
import oms.components.SortableTableHeader
import oms.components.DocumentTypeChip
import oms.components.TableActionIconButton
import oms.components.ExpandableTableText
import oms.components.InlineOptionPicker
import oms.components.SearchableOptionPicker
import oms.components.WasmSafeOverlay
import oms.components.safeTextInput
import oms.localization.LocalizationManager
import oms.model.localizedName
import kotlin.js.JsName

@JsName("openProjectDocumentUpload")
external fun openProjectDocumentUpload(projectUuid: String, docType: String, onComplete: (String) -> Unit)

private data class DocumentRow(
    val projectUuid: String,
    val projectName: String,
    val subprojectPartCode: String?,
    val fileName: String,
    val documentType: String,
    val date: String?,
    val fileSizeBytes: Long?,
    val uuid: String,
    val isSirSource: Boolean = false
)
private fun documentExtension(fileName: String): String =
    fileName.substringAfterLast('.', "").trimEnd().uppercase().takeIf { ext ->
        ext.length in 1..6 && ext.any { it in 'A'..'Z' } && ext.all { it in 'A'..'Z' || it in '0'..'9' }
    }.orEmpty()

@Composable
private fun DocumentFileName(row: DocumentRow, modifier: Modifier, activeFormat: String?, onFormat: (String?) -> Unit) {
    val fileName = row.fileName
    val extension = documentExtension(fileName)
    val colors = MaterialTheme.colorScheme
    val tint = when (extension) {
        "PDF" -> colors.error
        "XLS", "XLSX", "XLSM", "CSV", "ODS" -> colors.tertiary
        "DOC", "DOCX", "ODT", "RTF", "TXT" -> colors.primary
        "PNG", "JPG", "JPEG", "WEBP", "HEIC", "TIFF", "TIF",
        "PPT", "PPTX", "ZIP", "RAR", "7Z", "DWG", "DXF" -> colors.secondary
        else -> colors.onSurfaceVariant
    }
    Row(
        modifier.padding(end = 8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        val openLabel = LocalizationManager.t(if (row.isSirSource) "open_source_file" else "open_document")
        TableActionIconButton("$openLabel · $fileName", Icons.AutoMirrored.Filled.OpenInNew) { openDocument(row) }
        val badgeWidth = 56.dp
        if (extension.isEmpty()) {
            Spacer(Modifier.width(badgeWidth))
        } else {
            val selected = extension == activeFormat
            val action = LocalizationManager.t(if (selected) "remove_filter" else "documents_format")
            val hint = "$action: $extension"
            oms.components.OmsTooltipBox(tooltip = { Text(hint) }) {
                Surface(
                    modifier = Modifier.width(badgeWidth),
                    shape = MaterialTheme.shapes.extraSmall,
                    color = tint.copy(alpha = if (selected) .18f else .1f),
                    contentColor = tint,
                    border = if (selected) androidx.compose.foundation.BorderStroke(1.dp, tint) else null
                ) {
                    Text(
                        extension,
                        Modifier.pointerHoverIcon(PointerIcon.Hand)
                            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClickLabel = hint) {
                                onFormat(if (selected) null else extension)
                            }
                            .padding(vertical = 5.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        style = MaterialTheme.typography.labelSmall, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
            }
        }
        ExpandableTableText(fileName, Modifier.weight(1f), overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis)
    }
}

private enum class DocumentSort { Name, Project, SubprojectPartCode, Type, Date, Size }

private val documentNameWidth = 298.dp
private val documentActionsWidth = 80.dp
private fun documentTableWidth(showActions: Boolean) = documentNameWidth + (210 + 165 + 140 + 105 + 90).dp +
    (if (showActions) documentActionsWidth else 0.dp)
private enum class DocumentTypeFilter(val labelKey: String) {
    ALL("all"), CONTRACT("contract"), DESIGN("design"),
    ESTIMATE("estimate"), FINANCIAL("financial_doc"), PHOTO("photo"), SIR("sir_source_files"), OTHER("other");

    fun matches(type: String, isSirSource: Boolean): Boolean = when (this) {
        ALL -> true
        SIR -> isSirSource
        CONTRACT -> type == "contract"
        DESIGN -> type == "design"
        ESTIMATE -> type == "estimate"
        FINANCIAL -> type == "invoice" || type == "act"
        PHOTO -> type == "photo"
        OTHER -> !isSirSource && type == "other"
    }
}

@Composable
fun DocumentsScreen(canManageDocuments: Boolean = true) {
    val deletion = oms.components.LocalDeleteConfirmation.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var documents by remember { mutableStateOf<List<DocumentRow>>(emptyList()) }
    var search by remember { mutableStateOf("") }
    var sort by remember { mutableStateOf(DocumentSort.Name) }
    var ascending by remember { mutableStateOf(true) }
    var formatFilter by remember { mutableStateOf<String?>(null) }
    var typeFilter by remember { mutableStateOf(DocumentTypeFilter.ALL) }
    var loading by remember { mutableStateOf(true) }
    var loadFailed by remember { mutableStateOf(false) }
    oms.navigation.ReportRouteReadiness(loading, loadFailed)
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val uploadNotice = remember { SnackbarHostState() }
    var showUploadDialog by remember { mutableStateOf(false) }
    val pageScrollState = rememberScrollState()
    var reloadKey by remember { mutableStateOf(0) }
    var pageSize by rememberTablePageSize("documents")
    var currentPage by remember { mutableStateOf(0) }
    LaunchedEffect(reloadKey) {
        loading = true; loadFailed = false
        try {
        val (reports, loadedDocuments) = coroutineScope {
            val loadReports = async { OmsApiClient.inspectionReports() }
            val loadDocuments = async { OmsApiClient.allProjectDocuments() }
            loadReports.await() to loadDocuments.await()
        }
        // Project data is used only to decorate actual document/report rows.
        // An empty Documents register must not wait for the project hierarchy.
        if (reports.isNotEmpty() || loadedDocuments.isNotEmpty()) {
            ProjectRepository.refresh()
            check(ProjectRepository.errorMessage == null) { "Could not load project context" }
        }
        val projectsById = ProjectRepository.projects.associateBy { it.id }
        fun projectContext(project: oms.model.Project): Pair<String, String?> {
            val ancestry = generateSequence(project) { current -> current.parentProjectUuid?.let(projectsById::get) }.toList().asReversed()
            val subproject = ancestry.firstOrNull { it.projectType == "subproject" }
            val partCode = ancestry.firstOrNull { it.projectType == "subproject_part" }?.siteNumber
            val owner = subproject ?: project
            val label = listOf(owner.siteNumber, owner.localizedName())
                .filter(String::isNotBlank).distinct().joinToString(" — ")
            return label to partCode
        }
        val projectDocumentRows = loadedDocuments.mapNotNull { item ->
            projectsById[item.projectUuid]?.let { project ->
                val (projectName, partCode) = projectContext(project)
                DocumentRow(project.id, projectName, partCode, item.document.fileName, item.document.docType, null, item.document.fileSizeBytes, item.document.uuid)
            }
        }
        val sirDocumentRows = reports.mapNotNull { item ->
            projectsById[item.projectUuid]
                ?.takeIf { item.report.summary?.startsWith("Imported SIR:") == true }
                ?.let { project ->
                    val (projectName, partCode) = projectContext(project)
                    DocumentRow(
                        projectUuid = project.id,
                        projectName = projectName,
                        subprojectPartCode = partCode,
                        fileName = item.report.summary?.removePrefix("Imported SIR: ") ?: LocalizationManager.t("source_file"),
                        documentType = "sir_source",
                        date = item.report.inspectionDate,
                        fileSizeBytes = null,
                        uuid = item.report.uuid,
                        isSirSource = true
                    )
                }
        }
        documents = projectDocumentRows + sirDocumentRows
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            loadFailed = true
        } finally { loading = false }
    }
    val formats = remember(documents) {
        documents.map { documentExtension(it.fileName) }.filter { it.isNotEmpty() }.distinct().sorted()
    }
    val searchMatches = remember(documents, search) {
        val terms = search.optionSearchTerms()
        if (terms.isEmpty()) documents else documents.filter { document ->
            terms.all { term ->
                document.fileName.contains(term, ignoreCase = true) ||
                    document.projectName.contains(term, ignoreCase = true) ||
                    document.subprojectPartCode.orEmpty().contains(term, ignoreCase = true)
            }
        }
    }
    val formatCounts = remember(searchMatches, typeFilter) {
        searchMatches.asSequence()
            .filter { typeFilter.matches(it.documentType.lowercase(), it.isSirSource) }
            .groupingBy { documentExtension(it.fileName) }.eachCount()
    }
    val matchingDocuments = remember(searchMatches, formatFilter) {
        if (formatFilter == null) searchMatches
        else searchMatches.filter { documentExtension(it.fileName) == formatFilter }
    }
    val typeCounts = remember(matchingDocuments) {
        DocumentTypeFilter.entries.associateWith { filter ->
            matchingDocuments.count { filter.matches(it.documentType.lowercase(), it.isSirSource) }
        }
    }
    val visibleDocuments = remember(matchingDocuments, typeFilter, sort, ascending, LocalizationManager.currentLanguage) {
        matchingDocuments.asSequence()
            .filter { typeFilter.matches(it.documentType.lowercase(), it.isSirSource) }
            .sortedWith(sort.comparator(ascending))
            .toList()
    }
    LaunchedEffect(search, typeFilter, formatFilter) { currentPage = 0 }
    val pageCount = ((visibleDocuments.size + pageSize - 1) / pageSize).coerceAtLeast(1)
    if (currentPage >= pageCount) currentPage = pageCount - 1
    val pageDocuments = visibleDocuments.drop(currentPage * pageSize).take(pageSize)
    fun selectSort(column: DocumentSort) {
        ascending = if (sort == column) !ascending else column != DocumentSort.Date && column != DocumentSort.Size
        sort = column
        currentPage = 0
    }
    fun deleteDocument(row: DocumentRow) {
        val details = listOfNotNull(
            listOfNotNull(
                row.date.toOmsDate().takeIf(String::isNotBlank),
                row.fileSizeBytes?.let(::formatFileSize)
            ).joinToString(" · ").takeIf(String::isNotBlank),
            row.projectName.takeIf(String::isNotBlank)?.let { "${LocalizationManager.t("subproject")}: $it" },
            row.subprojectPartCode?.takeIf(String::isNotBlank)?.let { "${LocalizationManager.t("subproject_part_code_label")}: $it" }
        ).joinToString("\n")
        val warning = if (row.isSirSource) LocalizationManager.t("sir_delete_warning") else null
        deletion.showWithDetails(row.fileName, details, warning) { scope.launch {
            val deleted = try {
                if (row.isSirSource) OmsApiClient.deleteInspectionReport(row.uuid)
                else OmsApiClient.deleteProjectDocument(row.projectUuid, row.uuid)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            }
            if (deleted) {
                documents = documents.filterNot { it.uuid == row.uuid && it.isSirSource == row.isSirSource }
                // A SIR source deletion also removes its report.  Do not
                // retain its old report count/ESHS metrics when returning
                // to the inspection registry.
                if (row.isSirSource) invalidateInspectionReportsScreenCache()
            } else errorMessage = LocalizationManager.t("delete_document_error")
        } }
    }
    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier.fillMaxSize().verticalScroll(pageScrollState).padding(oms.layout.workspacePadding()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        oms.components.PageHeading(LocalizationManager.t("documents_title"), Icons.Default.FolderOpen) {
            if (canManageDocuments) oms.components.WorkspaceButton(onClick = {
                showUploadDialog = true
            }) {
                Icon(Icons.Default.Add, null)
                Spacer(Modifier.width(8.dp))
                Text(LocalizationManager.t("upload_document"))
            }
        }
        val hasFilters = search.isNotEmpty() || formatFilter != null || typeFilter != DocumentTypeFilter.ALL
        Surface(shape = MaterialTheme.shapes.large, border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val mobileDocuments = oms.layout.LocalMobileLayout.current
                fun countLabel(count: Int) = oms.components.formatGroupedNumber(count.toLong())
                @Composable fun DocumentSearch(modifier: Modifier) {
                    oms.components.WorkspaceSearchField(search, { search = it.safeTextInput(200) },
                        LocalizationManager.t("documents_search"), modifier = modifier)
                }
                @Composable fun FormatPicker() {
                    if (formats.isEmpty() && formatFilter == null) return
                    InlineOptionPicker(
                        options = formats, selected = formatFilter,
                        itemLabel = { format -> "$format (${countLabel(formatCounts[format] ?: 0)})" },
                        prompt = LocalizationManager.t("documents_format"),
                        onSelect = { formatFilter = it },
                        clearLabel = LocalizationManager.t("all"), onClear = { formatFilter = null },
                        showSelectionContext = true, compact = !mobileDocuments,
                        modifier = if (mobileDocuments) Modifier.fillMaxWidth() else Modifier.width(174.dp)
                    )
                }
                @Composable fun ResultControls() {
                    if (!loading && !loadFailed) {
                        Text(LocalizationManager.t("documents_results")
                            .replace("{shown}", countLabel(visibleDocuments.size)).replace("{total}", countLabel(documents.size)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!mobileDocuments || hasFilters) {
                        oms.components.WorkspaceTextButton(
                            onClick = { search = ""; formatFilter = null; typeFilter = DocumentTypeFilter.ALL },
                            enabled = hasFilters
                        ) { Text(LocalizationManager.t("reset_filters")) }
                    }
                }
                if (mobileDocuments) {
                    DocumentSearch(Modifier.fillMaxWidth())
                    FormatPicker()
                } else {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
                        if (maxWidth >= 940.dp * scale) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                DocumentSearch(Modifier.weight(1f))
                                FormatPicker()
                                ResultControls()
                            }
                        } else {
                            Column(Modifier.fillMaxWidth()) {
                                DocumentSearch(Modifier.fillMaxWidth())
                                oms.components.WrappingActions(Modifier.fillMaxWidth()) { FormatPicker(); ResultControls() }
                            }
                        }
                    }
                }
                fun typeLabel(filter: DocumentTypeFilter): String {
                    val label = LocalizationManager.t(filter.labelKey)
                    return if (loading || loadFailed) label else "$label (${countLabel(typeCounts.getValue(filter))})"
                }
                if (mobileDocuments) {
                    Text(LocalizationManager.t("type"), style = MaterialTheme.typography.labelLarge)
                    InlineOptionPicker(
                        options = DocumentTypeFilter.entries,
                        selected = typeFilter,
                        prompt = LocalizationManager.t("type"),
                        onSelect = { typeFilter = it },
                        showSelectionContext = true,
                        itemLabel = { typeLabel(it) }
                    )
                } else {
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        DocumentTypeFilter.entries.forEach { filter ->
                            val selected = typeFilter == filter
                            val removable = selected && filter != DocumentTypeFilter.ALL
                            val removeLabel = "${LocalizationManager.t("remove_filter")} - ${LocalizationManager.t(filter.labelKey)}"
                            oms.components.OmsTooltipBox(enabled = removable, tooltip = { Text(removeLabel) }) {
                                oms.components.WorkspaceFilterChip(
                                    selected = selected,
                                    onClick = { typeFilter = if (removable) DocumentTypeFilter.ALL else filter },
                                    label = { Text(typeLabel(filter)) },
                                    trailingIcon = if (removable) {
                                        { Icon(Icons.Default.Close, removeLabel, Modifier.size(16.dp)) }
                                    } else null
                                )
                            }
                        }
                    }
                }
                if (mobileDocuments) {
                    oms.components.WrappingActions(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ResultControls()
                    }
                }
            }
        }
        if (loading) oms.components.ContentState(LocalizationManager.t("loading_records"), loading = true)
        if (loadFailed) oms.components.ContentState(LocalizationManager.t("load_records_error"), error = true, onRetry = { reloadKey++ })
        if (!loading && !loadFailed && visibleDocuments.isEmpty()) {
            Surface(shape = MaterialTheme.shapes.large, border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                val compact = oms.layout.LocalMobileLayout.current
                Column(Modifier.fillMaxWidth().padding(if (compact) 12.dp else 28.dp), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 12.dp)) {
                    val otherFormats = if (formatFilter == null) 0 else formatCounts.values.sum()
                    val canBroadenType = typeFilter != DocumentTypeFilter.ALL && matchingDocuments.isNotEmpty()
                    val hasDocuments = documents.isNotEmpty()
                    Icon(Icons.Default.FolderOpen, null, Modifier.size(if (compact) 28.dp else 40.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(LocalizationManager.t(if (hasDocuments) "documents_no_matches" else "documents_empty_title"),
                        style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    val hint = when {
                        canBroadenType || otherFormats > 0 -> LocalizationManager.t("documents_relax_hint")
                        hasDocuments -> LocalizationManager.t("documents_no_matches_hint")
                        else -> LocalizationManager.t("documents_empty_hint")
                    }
                    Text(hint, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    if (canBroadenType || otherFormats > 0) {
                        oms.components.WrappingActions(Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.CenterHorizontally)) {
                            if (otherFormats > 0) {
                                oms.components.WorkspaceOutlinedButton(onClick = { formatFilter = null }) {
                                    Text("${LocalizationManager.t("documents_show_all_formats")} ($otherFormats)")
                                }
                            }
                            if (canBroadenType) {
                                oms.components.WorkspaceOutlinedButton(onClick = { typeFilter = DocumentTypeFilter.ALL }) {
                                    Text("${LocalizationManager.t("documents_show_all_types")} (${matchingDocuments.size})")
                                }
                            }
                        }
                    }
                }
            }
        }
        if (visibleDocuments.isNotEmpty()) {
            val listStart = remember { BringIntoViewRequester() }
            val mobileList = oms.layout.LocalMobileLayout.current
            @Composable
            fun ListPagination(footer: Boolean) {
                fun returnToStart() {
                    if (footer) scope.launch { listStart.bringIntoView() }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    DocumentPagination(pageSize, currentPage, pageCount, visibleDocuments.size, {
                        currentPage = oms.components.pageAfterResize(currentPage, pageSize, it)
                        pageSize = it
                        returnToStart()
                    }, {
                        currentPage = it.coerceIn(0, pageCount - 1)
                        returnToStart()
                    })
                }
            }
            Spacer(Modifier.height(1.dp).bringIntoViewRequester(listStart))
            if (!mobileList && visibleDocuments.size > 20) ListPagination(footer = false)
            if (mobileList) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InlineOptionPicker(
                        options = DocumentSort.entries, selected = sort,
                        prompt = LocalizationManager.t("documents_sort"),
                        onSelect = { if (it != sort) selectSort(it) },
                        itemLabel = { LocalizationManager.t(it.labelKey()) }, modifier = Modifier.weight(1f))
                    oms.components.MobileSortDirectionButton(ascending) {
                        ascending = !ascending; currentPage = 0
                    }
                }
                pageDocuments.forEach { row ->
                    DocumentMobileCard(row, canManageDocuments, onDelete = { deleteDocument(row) })
                }
            } else {
                val showActions = canManageDocuments || remember(visibleDocuments) {
                    visibleDocuments.any { it.isSirSource }
                }
                BoxWithConstraints(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
                    val tableWidth = (maxWidth - 32.dp).coerceAtLeast(documentTableWidth(showActions))
                    oms.components.ScrollableTable(
                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        pageScrollState = pageScrollState,
                        header = { DocumentTableHeader(sort, ascending, tableWidth, showActions, ::selectSort); HorizontalDivider() }
                    ) {
                        pageDocuments.forEach { row ->
                            Row(Modifier.width(tableWidth).tableRowHover().padding(vertical = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                DocumentFileName(row, Modifier.weight(documentNameWidth.value), formatFilter) { format ->
                                    formatFilter = format
                                    currentPage = 0
                                    scope.launch { listStart.bringIntoView() }
                                }
                                ExpandableTableText(row.projectName, Modifier.weight(210f))
                                ExpandableTableText(row.subprojectPartCode ?: "—", Modifier.width(165.dp))
                                Box(Modifier.width(140.dp)) { DocumentTypeChip(row.documentType) }
                                Text(
                                    row.date.toOmsDate().ifBlank { "—" }, Modifier.width(105.dp),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                )
                                DocumentSizeCell(row.fileSizeBytes)
                                if (showActions) Row(Modifier.width(documentActionsWidth), horizontalArrangement = Arrangement.SpaceEvenly) {
                                    DocumentActions(row, canManageDocuments, onDelete = { deleteDocument(row) })
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
            if (mobileList || pageCount > 1) ListPagination(footer = true)
        }
    }
    SnackbarHost(uploadNotice, modifier = Modifier.align(androidx.compose.ui.Alignment.TopCenter).padding(12.dp))
    errorMessage?.let { message ->
        Snackbar(
            modifier = Modifier.align(androidx.compose.ui.Alignment.TopCenter)
                .padding(12.dp).widthIn(max = 560.dp).fillMaxWidth(),
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            action = {
                oms.components.WorkspaceTextButton(onClick = { errorMessage = null }) {
                    Text(LocalizationManager.t("close"), color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
        ) { Text(message) }
    }
    if (showUploadDialog) {
        var uploadFailure by remember { mutableStateOf<String?>(null) }
        WasmSafeOverlay(onDismiss = { showUploadDialog = false }) {
            ProjectDocumentUploadDialog(
                projects = ProjectRepository.projects,
                loadProjectsOnOpen = {
                    ProjectRepository.refresh()
                    ProjectRepository.projects
                },
                uploadFailure = uploadFailure,
                onDismiss = { showUploadDialog = false },
                onUpload = { projectUuid, type ->
                    uploadFailure = null
                    openProjectDocumentUpload(projectUuid, type) { uploadError ->
                        if (uploadError.isBlank()) {
                            showUploadDialog = false
                            errorMessage = null
                            reloadKey++
                            scope.launch { uploadNotice.showSnackbar(LocalizationManager.t("document_upload_complete")) }
                        } else {
                            uploadFailure = LocalizationManager.t("upload_document_error").replace("{message}", uploadError)
                        }
                    }
                }
            )
        }
    }
    }
}

private fun DocumentSort.comparator(ascending: Boolean): Comparator<DocumentRow> {
    fun <T : Comparable<T>> byValue(value: (DocumentRow) -> T?): Comparator<DocumentRow> {
        val order = if (ascending) naturalOrder<T>() else reverseOrder<T>()
        return compareBy(nullsLast(order), value)
    }
    fun byText(value: (DocumentRow) -> String?): Comparator<DocumentRow> {
        val locale = if (LocalizationManager.currentLanguage == oms.localization.Language.UK) "uk-UA" else "en"
        val order = oms.components.registryTextOrder(locale)
        val direction = if (ascending) order else order.reversed()
        return compareBy(nullsLast(direction)) { row: DocumentRow -> value(row)?.takeIf(String::isNotBlank) }
    }
    return when (this) {
        DocumentSort.Name -> byText { it.fileName }
        DocumentSort.Project -> byText { it.projectName }
        DocumentSort.SubprojectPartCode -> byText { it.subprojectPartCode }
        DocumentSort.Type -> byValue { it.documentType }
        DocumentSort.Date -> byValue { it.date?.takeIf(String::isNotBlank) }
        DocumentSort.Size -> byValue { it.fileSizeBytes }
    }
}

private fun DocumentSort.labelKey(): String = when (this) {
    DocumentSort.Name -> "file_name"
    DocumentSort.Project -> "subproject"
    DocumentSort.SubprojectPartCode -> "subproject_part_code_label"
    DocumentSort.Type -> "type"
    DocumentSort.Date -> "date"
    DocumentSort.Size -> "size"
}

private fun openDocument(row: DocumentRow) {
    val path = if (row.isSirSource) "/inspection-reports/${row.uuid}/source-file"
        else "/projects/${row.projectUuid}/documents/${row.uuid}/download"
    oms.data.openOmsDownload(oms.data.omsApiUrl(path))
}

@Composable
private fun DocumentActions(row: DocumentRow, canManage: Boolean, onDelete: () -> Unit, mobile: Boolean = false) {
    val openLabel = LocalizationManager.t(if (row.isSirSource) "open_source_file" else "open_document")
    if (mobile) oms.components.WorkspaceOutlinedButton(onClick = { openDocument(row) }) {
        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (row.isSirSource) openLabel else LocalizationManager.t("documents_open"))
    }
    if (row.isSirSource) {
        val pdfLabel = LocalizationManager.t("download_report_pdf")
        val downloadPdf = { oms.data.openOmsDownload(oms.data.omsApiUrl("/inspection-reports/${row.uuid}/export-pdf")) }
        if (mobile) {
            oms.components.WorkspaceOutlinedButton(onClick = { downloadPdf() }) {
                Icon(Icons.Default.PictureAsPdf, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(pdfLabel)
            }
        } else TableActionIconButton("$pdfLabel · ${row.fileName}", Icons.Default.PictureAsPdf) { downloadPdf() }
    } else if (!mobile && canManage) Spacer(Modifier.width(32.dp))
    if (canManage && mobile) {
        oms.components.WorkspaceTextButton(
            onClick = onDelete,
            modifier = Modifier.heightIn(min = 48.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
        ) {
            Icon(Icons.Default.Delete, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(LocalizationManager.t("delete"))
        }
    } else if (canManage) TableActionIconButton("${LocalizationManager.t("delete")} · ${row.fileName}", Icons.Default.Delete, onDelete)
}


@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DocumentMobileCard(row: DocumentRow, canManage: Boolean, onDelete: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val metadata = listOfNotNull(
                row.date.toOmsDate().takeIf { it.isNotBlank() },
                row.fileSizeBytes?.let(::formatFileSize)
            )
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                DocumentTypeChip(row.documentType)
                if (metadata.isNotEmpty()) Text(metadata.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ExpandableTableText(row.fileName, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium, maxLines = 2)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(LocalizationManager.t("subproject"), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                ExpandableTableText(row.projectName, Modifier.fillMaxWidth(), maxLines = 2)
                row.subprojectPartCode?.takeIf { it.isNotBlank() }?.let {
                    Text(LocalizationManager.t("subproject_part_code_label") + ": " + it,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DocumentActions(row, canManage, onDelete, mobile = true)
            }
        }
    }
}

@Composable
private fun ProjectDocumentUploadDialog(
    projects: List<oms.model.Project>,
    loadProjectsOnOpen: suspend () -> List<oms.model.Project>,
    uploadFailure: String?,
    onDismiss: () -> Unit,
    onUpload: (String, String) -> Unit
) {
    var availableProjects by remember { mutableStateOf(projects) }
    var rootUuid by remember { mutableStateOf<String?>(null) }
    var subprojectUuid by remember { mutableStateOf<String?>(null) }
    var partUuid by remember { mutableStateOf<String?>(null) }
    var docType by remember { mutableStateOf("other") }
    val roots = availableProjects.filter { it.projectType == "project" }
    val subprojects = availableProjects.filter { it.projectType == "subproject" && it.parentProjectUuid == rootUuid }
    val parts = availableProjects.filter { it.projectType == "subproject_part" && it.parentProjectUuid == subprojectUuid }
    // Resolve the visible destination from the current hierarchy before uploading.
    val destination = if (partUuid != null) parts.firstOrNull { it.id == partUuid }
        else subprojects.firstOrNull { it.id == subprojectUuid }
    val targetUuid = destination?.id
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
        val compact = maxWidth < 480.dp
        Card(Modifier.widthIn(max = 720.dp).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(
                Modifier.padding(if (compact) 12.dp else 20.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp)
            ) {
                Text(LocalizationManager.t("upload_document"), style = MaterialTheme.typography.titleLarge)
                InlineOptionPicker(
                    options = roots,
                    selected = roots.firstOrNull { it.id == rootUuid },
                    prompt = LocalizationManager.t("select_project"),
                    onSelect = { rootUuid = it.id; subprojectUuid = null; partUuid = null },
                    itemLabel = { it.localizedName() },
                    loadOptionsOnOpen = {
                        val loaded = loadProjectsOnOpen()
                        if (subprojectUuid != null && loaded.none {
                                it.id == subprojectUuid && it.parentProjectUuid == rootUuid && it.projectType == "subproject"
                            }) {
                            subprojectUuid = null
                            partUuid = null
                        }
                        availableProjects = loaded
                        loaded.filter { it.projectType == "project" }
                    }
                )
                SearchableOptionPicker(
                    options = subprojects,
                    selected = subprojects.firstOrNull { it.id == subprojectUuid },
                    label = LocalizationManager.t("select_subproject"),
                    onSelect = { subprojectUuid = it.id; partUuid = null },
                    itemLabel = { listOf(it.siteNumber, it.localizedName()).filter(String::isNotBlank).distinct().joinToString(" — ") },
                    enabled = rootUuid != null && subprojects.isNotEmpty()
                )
                if (rootUuid != null && subprojects.isEmpty()) {
                    Text(LocalizationManager.t("upload_no_subprojects"), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (subprojectUuid != null && parts.isNotEmpty()) {
                    InlineOptionPicker(
                        options = parts,
                        selected = parts.firstOrNull { it.id == partUuid },
                        prompt = LocalizationManager.t("select_subproject_part"),
                        onSelect = { partUuid = it.id },
                        itemLabel = { listOf(it.siteNumber, it.localizedName()).filter(String::isNotBlank).distinct().joinToString(" — ") },
                        clearLabel = LocalizationManager.t("upload_to_subproject"),
                        onClear = { partUuid = null }
                    )
                }
                InlineOptionPicker(
                    options = listOf("contract", "design", "estimate", "invoice", "act", "photo", "other"),
                    selected = docType,
                    showSelectionContext = true,
                    prompt = LocalizationManager.t("type"),
                    onSelect = { docType = it },
                    itemLabel = { type -> LocalizationManager.t(if (type == "invoice" || type == "act") "record_type_$type" else type) }
                )
                Text(LocalizationManager.t("document_upload_limits"), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                destination?.let { project ->
                    val name = listOf(project.siteNumber, project.localizedName())
                        .filter(String::isNotBlank).distinct().joinToString(" — ")
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ) {
                        Text(
                            LocalizationManager.t("upload_destination").replace("{name}", name),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
                uploadFailure?.let { oms.components.ContentState(it, error = true) }
                @Composable
                fun ChooseFile(modifier: Modifier) {
                    oms.components.WorkspaceButton(onClick = { targetUuid?.let { onUpload(it, docType) } },
                        enabled = targetUuid != null, modifier = modifier) {
                        Text(LocalizationManager.t("choose_file"))
                    }
                }
                if (compact) {
                    ChooseFile(Modifier.fillMaxWidth())
                    oms.components.WorkspaceOutlinedButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                        Text(LocalizationManager.t("cancel"))
                    }
                } else {
                    oms.components.WrappingActions(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End)) {
                        oms.components.WorkspaceOutlinedButton(onClick = onDismiss) { Text(LocalizationManager.t("cancel")) }
                        ChooseFile(Modifier)
                    }
                }
            }
        }
    }
}

@Composable
private fun DocumentPagination(
    pageSize: Int,
    currentPage: Int,
    pageCount: Int,
    total: Int,
    onPageSize: (Int) -> Unit,
    onPage: (Int) -> Unit
) {
    oms.components.AdaptivePagination(sizeControls = {
        oms.components.PageSizePicker(pageSize, onPageSize, allowAll = false)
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
private fun DocumentTableHeader(sort: DocumentSort, ascending: Boolean, tableWidth: androidx.compose.ui.unit.Dp, showActions: Boolean, onSort: (DocumentSort) -> Unit) {
    Row(Modifier.width(tableWidth).padding(vertical = 6.dp)) {
        SortableTableHeader(LocalizationManager.t("file_name"), sort == DocumentSort.Name, ascending, { onSort(DocumentSort.Name) }, Modifier.weight(documentNameWidth.value))
        SortableTableHeader(LocalizationManager.t("subproject"), sort == DocumentSort.Project, ascending, { onSort(DocumentSort.Project) }, Modifier.weight(210f))
        SortableTableHeader(LocalizationManager.t("subproject_part_code_label"), sort == DocumentSort.SubprojectPartCode, ascending, { onSort(DocumentSort.SubprojectPartCode) }, Modifier.width(165.dp))
        SortableTableHeader(LocalizationManager.t("type"), sort == DocumentSort.Type, ascending, { onSort(DocumentSort.Type) }, Modifier.width(140.dp))
        SortableTableHeader(LocalizationManager.t("date"), sort == DocumentSort.Date, ascending, { onSort(DocumentSort.Date) }, Modifier.width(105.dp))
        SortableTableHeader(LocalizationManager.t("size"), sort == DocumentSort.Size, ascending, { onSort(DocumentSort.Size) }, Modifier.width(90.dp), numeric = true)
        if (showActions) Box(Modifier.width(documentActionsWidth).height(oms.theme.OmsDimensions.TableHeaderHeight),
            contentAlignment = androidx.compose.ui.Alignment.Center) {
            Text(LocalizationManager.t("actions"), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun DocumentSizeCell(bytes: Long?) {
    oms.components.OmsTooltipBox(
        modifier = Modifier.width(90.dp),
        enabled = bytes != null,
        tooltip = {
            if (bytes != null) Text("${oms.components.formatGroupedNumber(bytes)} ${LocalizationManager.t("bytes")}")
        }
    ) {
        val size = bytes?.let(::fileSizeParts)
        Row(Modifier.fillMaxWidth().padding(end = 6.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(
                text = size?.first ?: "—",
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                color = if (size == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = size?.second.orEmpty(),
                modifier = Modifier.width(28.dp).padding(start = 4.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    val (amount, unit) = fileSizeParts(bytes)
    return "$amount $unit"
}

private fun fileSizeParts(bytes: Long): Pair<String, String> {
    // Promote values that would round to 1000.0 in the smaller unit.
    val (divisor, unit) = when {
        bytes >= 999_950_000_000L -> 1_000_000_000_000L to "TB"
        bytes >= 999_950_000L -> 1_000_000_000L to "GB"
        bytes >= 999_950L -> 1_000_000L to "MB"
        bytes >= 1_000L -> 1_000L to "KB"
        else -> return bytes.toString() to "B"
    }
    val tenths = (bytes / divisor) * 10 + ((bytes % divisor) * 10 + divisor / 2) / divisor
    val whole = tenths / 10
    val fraction = tenths % 10
    if (fraction == 0L) return whole.toString() to unit
    val separator = if (LocalizationManager.currentLanguage == oms.localization.Language.UK) ',' else '.'
    return "$whole$separator$fraction" to unit
}

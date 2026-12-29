package oms.screens

import oms.data.euroAmount

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import oms.components.StatusChip
import oms.components.ScrollableTable
import oms.components.constructionTypeLabel
import oms.components.sectorLabel
import oms.data.ApiProjectDetails
import oms.data.ApiInspectionReport
import oms.data.ApiFinancialRecords
import oms.data.ApiProjectDocument
import oms.data.ApiHealthSafetyObservations
import oms.data.ApiProcurementRecord
import oms.data.OmsApiClient
import oms.data.ProjectRepository
import oms.data.omsApiUrl
import oms.data.openOmsDownload
import oms.components.toOmsDate
import oms.localization.LocalizationManager
import oms.localization.Language
import oms.components.localizedUkraineRegion
import oms.model.Project
import oms.model.localizedName
import oms.navigation.Screen
import kotlinx.coroutines.launch
import kotlin.math.roundToLong

@Composable
fun ProjectDetailScreen(
    project: Project,
    onBackToProjects: () -> Unit = {},
    onEdit: (Project) -> Unit = {},
    canEditProject: Boolean = false,
    canDeleteProject: Boolean = false,
    isGuest: Boolean = false,
    canAccessFinancials: Boolean = false
) {
    val parentProjectName = project.parentProjectUuid?.let { parentId ->
        ProjectRepository.projects.firstOrNull { it.id == parentId }?.localizedName()
    }
    var selectedTab by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(ProjectDetailTab.GeneralInfo) }
    val details = remember(project.id) { mutableStateOf<ApiProjectDetails?>(null) }
    val reports = remember(project.id) { mutableStateOf<List<ApiInspectionReport>>(emptyList()) }
    val financials = remember(project.id) { mutableStateOf<ApiFinancialRecords?>(null) }
    val documents = remember(project.id) { mutableStateOf<List<ApiProjectDocument>>(emptyList()) }
    val procurements = remember(project.id) { mutableStateOf<List<ApiProcurementRecord>>(emptyList()) }
    val healthSafetyObservations = remember(project.id) { mutableStateOf<ApiHealthSafetyObservations?>(null) }
    var loadedResources by remember(project.id) { mutableStateOf<Set<ProjectDetailResource>>(emptySet()) }
    var loadError by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    oms.navigation.ReportRouteReadiness(details.value == null && !loadError, loadError)
    var retryKey by remember { mutableStateOf(0) }
    var confirmDeletion by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val availableTabs = if (isGuest) {
        listOf(ProjectDetailTab.GeneralInfo)
    } else {
        ProjectDetailTab.entries.filter { it != ProjectDetailTab.Financials || canAccessFinancials }
    }
    LaunchedEffect(project.id, selectedTab, retryKey) {
        loadError = false
        loading = false
        suspend fun load(resource: ProjectDetailResource, block: suspend () -> Unit) {
            if (resource !in loadedResources) {
                loading = true
                try {
                    block()
                    loadedResources = loadedResources + resource
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) { loadError = true }
                finally { loading = false }
            }
        }
        when (selectedTab) {
            ProjectDetailTab.GeneralInfo -> load(ProjectDetailResource.Details) {
                details.value = OmsApiClient.projectDetails(project.id)
            }
            ProjectDetailTab.InspectionReports -> load(ProjectDetailResource.Reports) {
                reports.value = OmsApiClient.projectReports(project.id)
            }
            ProjectDetailTab.Financials -> {
                load(ProjectDetailResource.Financials) {
                    financials.value = OmsApiClient.financials(project.id)
                }
            }
            ProjectDetailTab.Documents -> load(ProjectDetailResource.Documents) {
                documents.value = OmsApiClient.projectDocuments(project.id)
            }
            ProjectDetailTab.Procurement -> load(ProjectDetailResource.Procurement) {
                val siteCode = project.siteNumber.trim()
                val subprojectCode = siteCode.substringBefore('#').trim()
                procurements.value = OmsApiClient.procurements(
                    subprojectCode = subprojectCode,
                    lotCode = siteCode.takeIf { '#' in it }
                )
            }
            ProjectDetailTab.Incidents -> load(ProjectDetailResource.Incidents) {
                healthSafetyObservations.value = OmsApiClient.healthSafetyObservations(project.id)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(oms.layout.workspacePadding()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Breadcrumb
        Row(
            verticalAlignment = Alignment.CenterVertically
        ) {
            oms.components.WorkspaceTextButton(onClick = onBackToProjects, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true)) {
                Text(LocalizationManager.t("projects"))
            }

            Icon(Icons.Default.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))

            Text(
                text = project.localizedName(),
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium
            )
        }

        parentProjectName?.let { parentName ->
            Text(
                text = "${LocalizationManager.t("project")}: $parentName",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Header
        Card(
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (maxWidth >= 1000.dp) Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = project.localizedName(),
                            style = MaterialTheme.typography.titleLarge
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            StatusChip(project.status)

                            if (!project.projectType.equals("project", ignoreCase = true)) {
                                Text(
                                    text = "${LocalizationManager.t("address")}: ${details.value?.let(::localizedProjectAddress) ?: localizedUkraineRegion(project.region)}",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }

                        Text(
                            text = "${LocalizationManager.t("sector")}: ${details.value?.data?.sector?.sectorLabel() ?: "—"} • ${LocalizationManager.t("construction_type")}: ${details.value?.data?.constructionType?.constructionTypeLabel() ?: "—"}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (canEditProject || canDeleteProject) oms.components.WrappingActions(modifier = Modifier.widthIn(max = 360.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (canEditProject) {
                        oms.components.WorkspaceButton(onClick = { onEdit(project) }, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true)) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = LocalizationManager.t("edit")
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(LocalizationManager.t("edit"))
                        }
                        }
                        if (canDeleteProject) {
                            oms.components.WorkspaceOutlinedButton(
                                onClick = { confirmDeletion = true },
                                modifier = Modifier.pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                            ) {
                                Icon(Icons.Default.DeleteForever, contentDescription = LocalizationManager.t("permanently_delete"))
                                Spacer(Modifier.width(8.dp))
                                Text(LocalizationManager.t("permanently_delete"))
                            }
                        }
                    }
                    if (project.projectType.equals("subproject", ignoreCase = true)) {
                        IconButton(
                            onClick = { openOmsDownload(omsApiUrl("/projects/${project.id}/export-pdf?lang=${if (LocalizationManager.currentLanguage == Language.EN) "en" else "uk"}")) },
                            modifier = Modifier.pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true)
                        ) {
                            Icon(
                                Icons.Default.PictureAsPdf,
                                contentDescription = LocalizationManager.t("download_subproject_pdf"),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                } else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(text = project.localizedName(), style = MaterialTheme.typography.titleLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            StatusChip(project.status)
                            if (!project.projectType.equals("project", ignoreCase = true)) Text(text = "${LocalizationManager.t("address")}: ${details.value?.let(::localizedProjectAddress) ?: localizedUkraineRegion(project.region)}", style = MaterialTheme.typography.bodyMedium)
                        }
                        Text(text = "${LocalizationManager.t("sector")}: ${details.value?.data?.sector?.sectorLabel() ?: "—"} • ${LocalizationManager.t("construction_type")}: ${details.value?.data?.constructionType?.constructionTypeLabel() ?: "—"}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (canEditProject) oms.components.WorkspaceButton(onClick = { onEdit(project) }, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true)) { Icon(Icons.Default.Edit, LocalizationManager.t("edit")); Spacer(Modifier.width(8.dp)); Text(LocalizationManager.t("edit")) }
                        if (canDeleteProject) oms.components.WorkspaceOutlinedButton(onClick = { confirmDeletion = true }, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true), colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Icon(Icons.Default.DeleteForever, LocalizationManager.t("permanently_delete")); Spacer(Modifier.width(8.dp)); Text(LocalizationManager.t("permanently_delete")) }
                        if (project.projectType.equals("subproject", ignoreCase = true)) IconButton(onClick = { openOmsDownload(omsApiUrl("/projects/${project.id}/export-pdf?lang=${if (LocalizationManager.currentLanguage == Language.EN) "en" else "uk"}")) }, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true)) { Icon(Icons.Default.PictureAsPdf, LocalizationManager.t("download_subproject_pdf"), tint = MaterialTheme.colorScheme.primary) }
                    }
                }
                }
            }
        }

        if (confirmDeletion) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(LocalizationManager.t("confirm_permanent_delete_title"), style = MaterialTheme.typography.titleMedium)
                    Text(LocalizationManager.t("confirm_permanent_delete_message").replace("{name}", project.localizedName()))
                    deleteError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        oms.components.WorkspaceOutlinedButton(
                            onClick = { confirmDeletion = false },
                            modifier = Modifier.pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true)
                        ) { Text(LocalizationManager.t("cancel")) }
                        oms.components.WorkspaceOutlinedButton(
                            onClick = {
                                scope.launch {
                                    if (OmsApiClient.archiveProject(project.id)) {
                                        ProjectRepository.refresh(force = true)
                                        onBackToProjects()
                                    } else deleteError = LocalizationManager.t("error_archive_projects")
                                }
                            },
                            modifier = Modifier.pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true)
                        ) { Text(LocalizationManager.t("archive")) }
                        oms.components.WorkspaceButton(
                            onClick = {
                                scope.launch {
                                    if (OmsApiClient.permanentlyDeleteProject(project.id)) {
                                        ProjectRepository.refresh(force = true)
                                        onBackToProjects()
                                    } else deleteError = LocalizationManager.t("error_delete_project")
                                }
                            },
                            modifier = Modifier.pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                        ) { Text(LocalizationManager.t("permanently_delete")) }
                    }
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth()
        ) {
            PrimaryScrollableTabRow(selectedTabIndex = availableTabs.indexOf(selectedTab).coerceAtLeast(0)) {
                availableTabs.forEach { tab ->
                    Tab(
                        selected = selectedTab == tab,
                        onClick = { selectedTab = tab },
                        modifier = Modifier.pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true),
                        text = { Text(LocalizationManager.t(tab.titleKey)) }
                    )
                }
            }

            Box(modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                if (loading) oms.components.ContentState(LocalizationManager.t("loading_records"), loading = true)
                else if (loadError) oms.components.ContentState(LocalizationManager.t("load_records_error"), error = true, onRetry = { retryKey++ })
                else when (selectedTab) {
                    ProjectDetailTab.GeneralInfo -> ProjectGeneralInfoTab(details.value)
                    ProjectDetailTab.InspectionReports -> ProjectReportsTab(reports.value)
                    ProjectDetailTab.Financials -> ProjectFinancialsTab(financials.value)
                    ProjectDetailTab.Documents -> ProjectDocumentsTab(project.id, documents.value)
                    ProjectDetailTab.Procurement -> ProjectProcurementTab(procurements.value)
                    ProjectDetailTab.Incidents -> ProjectHealthSafetyTab(healthSafetyObservations.value)
                }
            }
        }
    }
}

private enum class ProjectDetailTab(val titleKey: String) {
    GeneralInfo("general_info_tab"),
    InspectionReports("inspection_reports_tab"),
    Financials("financials"),
    Documents("documents"),
    Procurement("procurement_title"),
    Incidents("incidents_hse")
}

private enum class ProjectDetailResource { Details, Reports, Financials, Documents, Procurement, Incidents }

@Composable
private fun ProjectHealthSafetyTab(data: ApiHealthSafetyObservations?) {
    when {
        data == null -> CircularProgressIndicator()
        data.uploadedReportsCount == 0 -> EmptyProjectTab(
            LocalizationManager.t("no_sir_reports_uploaded"),
            LocalizationManager.t("hse_upload_report_hint")
        )
        data.observations.isEmpty() -> EmptyProjectTab(
            LocalizationManager.t("no_hse_observations"),
            LocalizationManager.t("hse_section_hint")
        )
        else -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                LocalizationManager.t("hse_observations_title"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            data.observations.groupBy { it.inspectionDate }.forEach { (date, observations) ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("${LocalizationManager.t("inspection_date_prefix")} ${date.toOmsDate()}", style = MaterialTheme.typography.labelLarge)
                        observations.forEach { item ->
                            // Older workbooks may have placed a checklist
                            // answer in the comment cell. Treat a standalone
                            // yes/no there exactly as an answer, never as a
                            // warning-coloured comment.
                            val answer = item.answer.takeIf { it.isHseChecklistAnswer() }
                                ?: item.comment?.takeIf { it.isHseChecklistAnswer() }
                            val comment = item.comment?.takeUnless { it.isHseChecklistAnswer() }
                                ?: item.answer?.takeUnless { it.isHseChecklistAnswer() }
                            HorizontalDivider()
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(LocalizationManager.hseObservation(item.observation), modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                HseAnswerIndicator(answer)
                            }
                            comment?.let { comment ->
                                val backgroundColor = when {
                                    answer.isNegativeHseAnswer() -> MaterialTheme.colorScheme.errorContainer
                                    answer.isPositiveHseAnswer() -> Color(0xFFE8F5E9)
                                    else -> Color(0xFFFFF3E0)
                                }
                                val textColor = when {
                                    answer.isNegativeHseAnswer() -> MaterialTheme.colorScheme.onErrorContainer
                                    answer.isPositiveHseAnswer() -> Color(0xFF1B5E20)
                                    else -> Color(0xFFE65100)
                                }
                                Card(
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = CardDefaults.cardColors(
                                        containerColor = backgroundColor
                                    )
                                ) {
                                    Text(
                                        LocalizationManager.hseObservation(comment),
                                        modifier = Modifier.padding(10.dp),
                                        color = textColor,
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HseAnswerIndicator(answer: String?) {
    when {
        answer.isPositiveHseAnswer() -> HseAnswerBadge(
            icon = Icons.Default.CheckCircle,
            contentDescription = LocalizationManager.t("hse_compliant"),
            iconColor = Color(0xFF1B5E20),
            containerColor = Color(0xFFE8F5E9)
        )
        answer.isNegativeHseAnswer() -> HseAnswerBadge(
            icon = Icons.Default.Cancel,
            contentDescription = LocalizationManager.t("hse_issue"),
            iconColor = MaterialTheme.colorScheme.error,
            containerColor = MaterialTheme.colorScheme.errorContainer
        )
        !answer.isNullOrBlank() -> HseAnswerBadge(
            icon = Icons.Default.Warning,
            contentDescription = LocalizationManager.t("answer"),
            iconColor = Color(0xFFEF6C00),
            containerColor = Color(0xFFFFF3E0)
        )
    }
}

@Composable
private fun HseAnswerBadge(
    icon: ImageVector,
    contentDescription: String,
    iconColor: Color,
    containerColor: Color
) {
    Surface(color = containerColor, shape = MaterialTheme.shapes.extraLarge) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = iconColor,
            modifier = Modifier.padding(6.dp).size(20.dp)
        )
    }
}

private fun String?.isPositiveHseAnswer() = this?.trim()?.lowercase()?.let {
    it == "y" || it == "так" || it == "true" || it == "1" || Regex("\\byes\\b").containsMatchIn(it)
} == true
private fun String?.isNegativeHseAnswer() = this?.trim()?.lowercase()?.let {
    it == "ні" || it == "false" || it == "0" || Regex("\\bno\\b").containsMatchIn(it)
} == true
private fun String?.isHseChecklistAnswer() = isPositiveHseAnswer() || isNegativeHseAnswer()

@Composable
private fun EmptyProjectTab(title: String, description: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

internal fun localizedProjectAddress(details: oms.data.ApiProjectDetails): String {
    val data = details.data
    if (LocalizationManager.currentLanguage != Language.EN) return data.address.ifBlank { "—" }
    val englishSourceName = data.nameEn?.takeIf(String::isNotBlank) ?: details.monitoringDetails?.nameEn
    val extracted = englishSourceName?.let {
        Regex("(?:at the address|address)\\s*[:,-]\\s*(.+)$", RegexOption.IGNORE_CASE)
            .find(it)?.groupValues?.getOrNull(1)?.trim(' ', '"')
    }
    if (!extracted.isNullOrBlank()) return extracted
    return listOfNotNull(
        details.monitoringDetails?.settlementNameEn?.takeIf(String::isNotBlank),
        localizedUkraineRegion(data.region).takeIf(String::isNotBlank),
        "Ukraine"
    ).distinct().joinToString(", ").ifBlank { data.address.ifBlank { "—" } }
}

private fun localizedOrganisationName(value: String?): String {
    val source = value?.takeIf(String::isNotBlank) ?: return "—"
    if (LocalizationManager.currentLanguage != Language.EN || source.none { it.lowercaseChar() in 'а'..'я' || it in "іїєґІЇЄҐ" }) return source
    val replacements = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "h", 'ґ' to "g", 'д' to "d", 'е' to "e", 'є' to "ie",
        'ж' to "zh", 'з' to "z", 'и' to "y", 'і' to "i", 'ї' to "i", 'й' to "i", 'к' to "k", 'л' to "l",
        'м' to "m", 'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u",
        'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh", 'щ' to "shch", 'ь' to "",
        'ю' to "iu", 'я' to "ia", 'ы' to "y", 'э' to "e", 'ъ' to ""
    )
    return buildString {
        source.forEach { char ->
            val mapped = replacements[char.lowercaseChar()]
            if (mapped == null) append(char)
            else append(if (char.isUpperCase()) mapped.replaceFirstChar(Char::uppercaseChar) else mapped)
        }
    }
}

@Composable
private fun ProjectGeneralInfoTab(details: oms.data.ApiProjectDetails?) {
    Card(Modifier.fillMaxWidth()) {
        if (details == null) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            val data = details.data
            val general = listOf(
                LocalizationManager.t("name") to (if (LocalizationManager.currentLanguage == Language.EN) data.nameEn?.takeIf(String::isNotBlank) ?: details.monitoringDetails?.nameEn ?: data.name else data.name),
                LocalizationManager.t("record_type") to when (data.projectType) {
                    "subproject" -> LocalizationManager.t("subproject")
                    "subproject_part" -> LocalizationManager.t("subproject_part")
                    else -> LocalizationManager.t("project")
                },
                LocalizationManager.t("project_code") to data.siteName,
                LocalizationManager.t("description") to (data.description ?: "—"),
                LocalizationManager.t("status") to LocalizationManager.t("project_status_${data.status}"),
                LocalizationManager.t("sector") to data.sector.sectorLabel(),
                LocalizationManager.t("construction_type") to data.constructionType.constructionTypeLabel(),
                LocalizationManager.t("beneficiary") to (if (LocalizationManager.currentLanguage == Language.EN) details.monitoringDetails?.beneficiaryNameEn ?: details.monitoringDetails?.beneficiaryNameUk else details.monitoringDetails?.beneficiaryNameUk).orEmpty().ifBlank { "—" }
            ).let { fields ->
                if (data.projectType.equals("project", true)) fields else fields + listOf(
                    LocalizationManager.t("planned_end_date") to (data.plannedEndDate ?: data.projectedCompletionTime).toOmsDate(),
                    LocalizationManager.t("implementation_duration") to durationMonthsLabel(data.contractDurationDays, data.registry["contractDuration"])
                )
            }
            val location = listOf(
                LocalizationManager.t("address") to localizedProjectAddress(details),
                LocalizationManager.t("region") to localizedUkraineRegion(data.region.ifBlank { "—" }),
                LocalizationManager.t("city") to (if (LocalizationManager.currentLanguage == Language.EN) details.monitoringDetails?.settlementNameEn ?: data.city else data.city).ifBlank { "—" },
                LocalizationManager.t("municipality") to (if (LocalizationManager.currentLanguage == Language.EN) details.monitoringDetails?.municipalityNameEn ?: details.monitoringDetails?.municipalityNameUk else details.monitoringDetails?.municipalityNameUk).orEmpty().ifBlank { "—" },
                LocalizationManager.t("coordinates") to "${data.latitude}, ${data.longitude}"
            )
            val legacy = oms.data.WorkspaceBrand.legacySources
            fun storedMoney(kind: String, original: Long?) = if (legacy) original?.toMoney()
                else data.amounts[kind]?.toMoney()
            val finance = listOfNotNull(
                LocalizationManager.t("currency") to (if (legacy) data.currency else "EUR"),
                LocalizationManager.t(if (legacy) "budget" else "total_project_cost") to (storedMoney("budget", data.budgetPlanned) ?: "—"),
                if (oms.data.WorkspaceBrand.legacySources) {
                    LocalizationManager.t("subproject_cost_eib_financing") to (data.amounts["eib_financing"]?.toMoney() ?: "—")
                } else null,
                LocalizationManager.t("subproject_cost_local_financing") to (data.amounts["local_financing"]?.toMoney() ?: "—"),
                LocalizationManager.t("subproject_contract_amount") to (storedMoney("construction", data.subprojectContractAmount) ?: "—"),
                LocalizationManager.t("technical_supervision_contract_amount") to (storedMoney("supervision", data.technicalSupervisionAmount) ?: "—"),
                LocalizationManager.t("engineer_consultant_contract_amount") to (storedMoney("engineer", data.engineerConsultantContractAmount) ?: "—")
            ) + data.amounts.filterKeys { it.startsWith("plan_") }.map { (key, amount) ->
                LocalizationManager.t(key) to amount.toMoney()
            }
            val contractor = listOf(
                LocalizationManager.t("contractor") to if (LocalizationManager.currentLanguage == Language.EN) {
                    details.contractorNameEn?.takeIf(String::isNotBlank) ?: localizedOrganisationName(data.contractorName)
                } else localizedOrganisationName(data.contractorName),
                LocalizationManager.t("contract_number") to (data.constructionContractNumber ?: "—"),
                LocalizationManager.t("construction_contract_date") to data.constructionContractSigningDate.toOmsDate(),
                LocalizationManager.t("construction_start_date") to data.constructionStartDate.toOmsDate(),
                LocalizationManager.t("projected_completion_date") to (data.projectedCompletionTime ?: data.plannedEndDate).toOmsDate(),
                LocalizationManager.t("contract_duration") to durationMonthsLabel(data.contractDurationDays, data.registry["contractDuration"])
            )
            val technical = listOf(
                LocalizationManager.t("name") to localizedOrganisationName(data.technicalSupervisionName),
                LocalizationManager.t("contract_number") to (data.technicalSupervisionContractNumber ?: "—"),
                LocalizationManager.t("contract_date") to data.technicalSupervisionContractDate.toOmsDate(),
                LocalizationManager.t("contract_start_date") to data.technicalSupervisionStartDate.toOmsDate(),
                LocalizationManager.t("contract_planned_end_date") to data.technicalSupervisionPlannedEndDate.toOmsDate(),
                LocalizationManager.t("contract_duration") to durationMonthsLabel(data.technicalSupervisionDurationDays)
            )
            val engineer = listOf(
                LocalizationManager.t("name") to localizedOrganisationName(data.engineerConsultantName),
                LocalizationManager.t("contract_number") to (data.engineerConsultantContractNumber ?: "—"),
                LocalizationManager.t("contract_date") to data.engineerConsultantContractDate.toOmsDate(),
                LocalizationManager.t("contract_start_date") to data.engineerConsultantStartDate.toOmsDate(),
                LocalizationManager.t("contract_planned_end_date") to data.engineerConsultantPlannedEndDate.toOmsDate(),
                LocalizationManager.t("contract_duration") to durationMonthsLabel(data.engineerConsultantDurationDays)
            )
            val procurement = details.monitoringDetails?.let {
                listOf(
                    LocalizationManager.t("procurement_status") to (it.constructionProcurementStatus?.let(LocalizationManager::procurementStatus) ?: "—"),
                    LocalizationManager.t("work_status") to it.constructionWorkStatus.localizedSourceValue()
                )
            }.orEmpty()
            val engineering = details.monitoringDetails?.let { source ->
                listOfNotNull(
                    source.dreamProjectUrl?.takeIf(String::isNotBlank)?.let { LocalizationManager.t("dream_project_link") to it },
                    source.dedUrl?.takeIf(String::isNotBlank)?.let { LocalizationManager.t("ded_documentation") to it },
                    source.estimateUrl?.takeIf(String::isNotBlank)?.let { LocalizationManager.t("estimate_documentation") to it },
                    source.expertiseUrl?.takeIf(String::isNotBlank)?.let { LocalizationManager.t("project_expertise") to it },
                    source.permitUrl?.takeIf(String::isNotBlank)?.let { LocalizationManager.t("construction_permit") to it },
                    source.constructionActNumber?.takeIf(String::isNotBlank)?.let { LocalizationManager.t("act_number") to it },
                    source.constructionActDate?.takeIf(String::isNotBlank)?.let { LocalizationManager.t("act_date") to it },
                    source.completedWorkPct?.takeIf(String::isNotBlank)?.let { LocalizationManager.t("completed_work_pct") to "$it %" },
                    source.financingUsedPct?.takeIf(String::isNotBlank)?.let { LocalizationManager.t("financing_used_pct") to "$it %" },
                    source.paidFinancingPct?.takeIf(String::isNotBlank)?.let { LocalizationManager.t("paid_financing_pct") to "$it %" },
                    source.constructionWorkSummary?.takeIf(String::isNotBlank)?.let { LocalizationManager.t("construction_work_summary") to it },
                    source.constructionWorkComments?.takeIf(String::isNotBlank)?.let { LocalizationManager.t("construction_work_comments") to it }
                )
            }.orEmpty()
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CollapsibleProjectSection(
                    LocalizationManager.t("basic_information"),
                    Icons.Default.Info,
                    general,
                    initiallyExpanded = true,
                    showProjectStatusInfo = true
                )
                if (!data.projectType.equals("project", true)) CollapsibleProjectSection(LocalizationManager.t("parameters_and_location"), Icons.Default.LocationOn, location, showMapLink = true, latitude = data.latitude, longitude = data.longitude)
                CollapsibleProjectSection(LocalizationManager.t("section_finance"), Icons.Default.Payments, finance)
                CollapsibleProjectSection(LocalizationManager.t("construction_contractor_information"), Icons.Default.Info, contractor)
                CollapsibleProjectSection(LocalizationManager.t("technical_supervision_information"), Icons.Default.Info, technical)
                CollapsibleProjectSection(LocalizationManager.t("engineer_consultant_information"), Icons.Default.Info, engineer)
                if (procurement.isNotEmpty()) CollapsibleProjectSection(LocalizationManager.t("procurement_title"), Icons.Default.Info, procurement)
                if (engineering.isNotEmpty()) CollapsibleProjectSection(LocalizationManager.t("engineering_information"), Icons.Default.Info, engineering)
            }
        }
    }
}

/** Source work-status cells may contain the Ukrainian and English texts joined by `/`. */
private fun String?.localizedSourceValue(): String {
    val raw = this?.trim().orEmpty()
    if (raw.isBlank()) return "—"
    val values = raw.split(Regex("\\s*/\\s*")).filter(String::isNotBlank)
    return if (values.size >= 2) {
        if (LocalizationManager.currentLanguage == Language.EN) values.last() else values.first()
    } else raw
}

@Composable
private fun CollapsibleProjectSection(
    title: String,
    icon: ImageVector,
    fields: List<Pair<String, String>>,
    showMapLink: Boolean = false,
    latitude: Double = 0.0,
    longitude: Double = 0.0,
    initiallyExpanded: Boolean = false,
    showProjectStatusInfo: Boolean = false
) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    val uriHandler = LocalUriHandler.current
    val clipboard = LocalClipboardManager.current
    val mapUrl = "https://www.openstreetmap.org/?mlat=$latitude&mlon=$longitude#map=16/$latitude/$longitude"
    Column {
        oms.components.WorkspaceTextButton(
            onClick = { expanded = !expanded },
            modifier = Modifier.fillMaxWidth().pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true),
            contentPadding = PaddingValues(vertical = 10.dp)
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Start)
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, LocalizationManager.t(if (expanded) "collapse" else "expand"))
        }
        if (expanded) {
            fields.forEach { (label, value) ->
                oms.components.ResponsiveDetailRow(label = { labelModifier ->
                    if (showProjectStatusInfo && label == LocalizationManager.t("status")) {
                        oms.components.ProjectStatusLabelWithInfo(modifier = labelModifier,
                            style = MaterialTheme.typography.bodyMedium)
                    } else {
                        Text(label, modifier = labelModifier, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }, value = { valueModifier ->
                    if (value.startsWith("https://", ignoreCase = true) || value.startsWith("http://", ignoreCase = true)) {
                        oms.components.WorkspaceTextButton(onClick = { uriHandler.openUri(value) },
                            modifier = valueModifier, contentPadding = PaddingValues(0.dp)) {
                            Text(value, textAlign = TextAlign.Start, modifier = Modifier.fillMaxWidth())
                        }
                    } else Text(value, modifier = valueModifier)
                })
                HorizontalDivider()
            }
            if (showMapLink) oms.components.WrappingActions(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                oms.components.WorkspaceTextButton(onClick = { clipboard.setText(AnnotatedString(mapUrl)) }, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true)) { Icon(Icons.Default.ContentCopy, null); Spacer(Modifier.width(6.dp)); Text(LocalizationManager.t("copy_map_link")) }
                oms.components.WorkspaceTextButton(onClick = { uriHandler.openUri(mapUrl) }, modifier = Modifier.pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true)) { Icon(Icons.Default.OpenInNew, null); Spacer(Modifier.width(6.dp)); Text(LocalizationManager.t("open_in_openstreetmap")) }
            }
        }
    }
}

@Composable
private fun ProjectReportsTab(reports: List<ApiInspectionReport>) {
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    Card(Modifier.fillMaxSize()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (reports.isEmpty()) Text(LocalizationManager.t("no_reports"))
            reports.forEach { report ->
                oms.components.WrappingActions(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    oms.components.WorkspaceButton(
                        onClick = { oms.data.openOmsDownload(oms.data.omsApiUrl("/inspection-reports/${report.uuid}/source-file")) },
                        modifier = Modifier.pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true)
                    ) {
                        Text(LocalizationManager.t("upload_xls"))
                    }
                    IconButton(
                        onClick = { oms.data.openOmsDownload(oms.data.omsApiUrl("/inspection-reports/${report.uuid}/export-pdf")) },
                        modifier = Modifier.pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true)
                    ) {
                        Icon(Icons.Default.PictureAsPdf, LocalizationManager.t("download_report_pdf"))
                    }
                }
                Text(report.summary ?: LocalizationManager.t("inspection_report"), style = MaterialTheme.typography.titleMedium)
                Text("${report.inspectionDate} • ${LocalizationManager.t("${report.status}_status")}")
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun ProjectFinancialsTab(financials: ApiFinancialRecords?) {
    val records = financials?.data.orEmpty()
    Card(Modifier.fillMaxSize()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(LocalizationManager.t("financial_records"), style = MaterialTheme.typography.titleMedium)
            if (records.isEmpty()) Text(LocalizationManager.t("no_financial_records"))
            else {
                // Financial acts belong to the financial register, not the document list.
                // Keep this read-only view aligned with Financial Monitoring and scoped to this subproject.
                ScrollableTable(
                    modifier = Modifier.fillMaxWidth(),
                    header = {
                        Row(Modifier.width(910.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            FinancialDetailHeader("reference_number", 150.dp)
                            FinancialDetailHeader("type", 110.dp)
                            FinancialDetailHeader("payment_purpose", 220.dp)
                            FinancialDetailHeader("date", 120.dp)
                            FinancialDetailHeader("amount", 150.dp, numeric = true)
                            FinancialDetailHeader("currency_short", 80.dp)
                            FinancialDetailHeader("description", 280.dp)
                        }
                        HorizontalDivider()
                    }
                ) {
                    records.forEach { record ->
                        Row(Modifier.width(910.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(record.referenceNumber, Modifier.width(150.dp))
                            Text(LocalizationManager.t("record_type_${record.recordType}"), Modifier.width(110.dp))
                            Text(
                                if (record.recordType in setOf("payment", "advance")) {
                                    LocalizationManager.t("payment_purpose_${record.paymentPurpose}")
                                } else "—",
                                Modifier.width(220.dp)
                            )
                            Text(record.recordDate.toOmsDate(), Modifier.width(120.dp))
                            Text(
                                record.amount.formatUiAmount(),
                                Modifier.width(150.dp).padding(horizontal = 8.dp),
                                textAlign = TextAlign.End
                            )
                            Text(record.currency, Modifier.width(80.dp))
                            Text(record.description ?: record.milestone ?: "—", Modifier.width(280.dp))
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun FinancialDetailHeader(key: String, width: androidx.compose.ui.unit.Dp, numeric: Boolean = false) {
    Text(
        LocalizationManager.t(key),
        modifier = Modifier.width(width).padding(horizontal = if (numeric) 8.dp else 0.dp),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        textAlign = if (numeric) TextAlign.End else TextAlign.Start
    )
}

@Composable
private fun ProjectProcurementTab(records: List<ApiProcurementRecord>) {
    val uriHandler = LocalUriHandler.current
    Card(Modifier.fillMaxSize()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (records.isEmpty()) {
                Text(LocalizationManager.t("no_procurement_records"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            records.forEach { record ->
                val contractor = if (LocalizationManager.currentLanguage == Language.EN) {
                    record.contractorNameEng ?: record.contractorNameUkr
                } else {
                    record.contractorNameUkr ?: record.contractorNameEng
                }.orEmpty().ifBlank { "—" }
                val values = listOfNotNull(
                    record.contractTypeLabel().takeIf(String::isNotBlank)?.let { LocalizationManager.t("proc_source_contract_type") to it },
                    record.procurementMethod?.takeIf(String::isNotBlank)?.let { LocalizationManager.t("proc_method") to LocalizationManager.procurementValue(it) },
                    record.purchaseStatus?.takeIf(String::isNotBlank)?.let { LocalizationManager.t("procurement_status") to LocalizationManager.procurementStatus(it) },
                    record.contractDate?.takeIf(String::isNotBlank)?.let { LocalizationManager.t("proc_contract_date") to it },
                    record.contractEndDate?.takeIf(String::isNotBlank)?.let { LocalizationManager.t("proc_contract_end_date") to it },
                    if (oms.data.WorkspaceBrand.legacySources) record.contractAmountUah?.let { LocalizationManager.t("proc_contract_amount_uah") to it.toMoney() }
                    else record.estimatedTotalEur?.let { LocalizationManager.t("estimated_contract_eur") to it.formatUiAmount() },
                    if (oms.data.WorkspaceBrand.legacySources) null else record.contractAmountEur?.let { LocalizationManager.t("signed_contract_eur") to it.formatUiAmount() },
                    LocalizationManager.t("contractor") to contractor
                )
                Text(record.subProjectLotId ?: record.subProjectId, style = MaterialTheme.typography.titleMedium)
                values.forEach { (label, value) ->
                    oms.components.ResponsiveDetailRow(
                        label = { Text(label, it, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        value = { Text(value, it) }
                    )
                }
                record.prozorroTenderId?.takeIf(String::isNotBlank)?.let { tender ->
                    oms.components.WorkspaceTextButton(
                        onClick = { uriHandler.openUri(tender.toProjectProzorroUrl()) },
                        modifier = Modifier.pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Icon(Icons.Default.OpenInNew, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("${LocalizationManager.t("proc_prozorro_tender_id")}: $tender")
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

private fun String.toProjectProzorroUrl(): String =
    if (startsWith("http://", true) || startsWith("https://", true)) this else "https://prozorro.gov.ua/uk/tender/$this"

@Composable
private fun ProjectDocumentsTab(projectUuid: String, documents: List<ApiProjectDocument>) {
    // An act is a financial record (and may have an auxiliary generated PDF),
    // so it must not be duplicated in the project document register.
    val projectDocuments = documents.filterNot {
        it.relatedEntity == "financial_record" || it.docType == "financial_doc"
    }
    Card(Modifier.fillMaxSize()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (projectDocuments.isEmpty()) Text(LocalizationManager.t("no_project_documents"))
            projectDocuments.forEach { document ->
                Text(document.fileName, style = MaterialTheme.typography.titleMedium)
                oms.components.DocumentTypeChip(document.docType)
                Text("${document.fileSizeBytes} ${LocalizationManager.t("bytes")}")
                oms.components.WorkspaceButton(
                    onClick = { oms.data.openOmsDownload(oms.data.omsApiUrl("/projects/$projectUuid/documents/${document.uuid}/download")) },
                    modifier = Modifier.pointerHoverIcon(PointerIcon.Hand, overrideDescendants = true)
                ) { Text(LocalizationManager.t("open_document")) }
                HorizontalDivider()
            }
        }
    }
}

private fun Double.toMoney(): String = "${formatUiAmount()} ${LocalizationManager.currencyLabel("UAH")}"
private fun Long.toMoney(): String = "${formatUiAmount()} ${LocalizationManager.currencyLabel("UAH")}"
private fun oms.data.ProjectAmountDto.toMoney(): String =
    if (!oms.data.WorkspaceBrand.legacySources) "${euroAmount().toDoubleOrNull()?.formatUiAmount() ?: euroAmount()} EUR" else "${amount.toDoubleOrNull()?.formatUiAmount() ?: amount} ${LocalizationManager.currencyLabel(currency)}"

/** Locale-independent formatter that also works in Kotlin/Wasm. */
private fun Long.formatUiAmount(): String {
    val sign = if (this < 0) "-" else ""
    val digits = if (this < 0) (-this).toString() else toString()
    return sign + digits.reversed().chunked(3).joinToString(" ").reversed()
}

private fun Double.formatUiAmount(): String {
    val scaled = (this * 100).roundToLong()
    val sign = if (scaled < 0) "-" else ""
    val absolute = kotlin.math.abs(scaled)
    val whole = absolute / 100
    val fraction = absolute % 100
    val groupedWhole = whole.toString().reversed().chunked(3).joinToString(" ").reversed()
    return if (fraction == 0L) "$sign$groupedWhole" else "$sign$groupedWhole,${fraction.toString().padStart(2, '0').trimEnd('0')}"
}

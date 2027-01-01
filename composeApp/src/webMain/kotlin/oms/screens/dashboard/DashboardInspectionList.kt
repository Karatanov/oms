package oms.screens.dashboard

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import oms.components.*
import oms.data.*
import oms.localization.LocalizationManager
import oms.model.Project
import oms.model.localizedName
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.CancellationException

private data class DashboardReportRow(val report: ApiInspectionReport, val code: String, val region: String, val project: Project? = null)

@Composable
private fun InspectionPhotos(rows: List<DashboardReportRow>, onOpen: (String) -> Unit) {
    var index by remember(rows) { mutableStateOf(0) }
    val row = rows.getOrNull(index)
    val uuid = row?.report?.uuid
    var retry by remember(uuid) { mutableStateOf(0) }
    var photos by remember(uuid, retry) { mutableStateOf<List<ApiInspectionPhoto>?>(null) }
    var failed by remember(uuid, retry) { mutableStateOf(false) }
    LaunchedEffect(uuid, retry) {
        if (uuid == null) return@LaunchedEffect
        try {
            photos = OmsApiClient.inspectionPhotos(uuid)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    DashboardPhotoSlider(
        reportUuid = uuid,
        inspectionDate = row?.report?.inspectionDate,
        subprojectCode = row?.code,
        photos = photos,
        photosLoading = uuid != null && photos == null && !failed,
        photosFailed = failed,
        onRetryPhotos = { retry++ },
        hasNewerInspection = index > 0,
        hasOlderInspection = index < rows.lastIndex,
        onOpenNewerInspection = { if (index > 0) index-- },
        onOpenOlderInspection = { if (index < rows.lastIndex) index++ },
        onOpenReport = onOpen
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DashboardInspectionList(tranche: Int?, canOpen: Boolean, fallback: List<ApiInspectionReport>, onOpen: (String) -> Unit) {
    var rows by remember(tranche, canOpen) { mutableStateOf<List<DashboardReportRow>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf(0) }
    var region by remember(tranche) { mutableStateOf<String?>(null) }
    var page by remember(tranche, region) { mutableStateOf(0) }
    LaunchedEffect(tranche, canOpen, fallback, retry) {
        loading = true; failed = false
        try {
            if (!canOpen) rows = fallback.map { DashboardReportRow(it, it.subprojectCode.orEmpty(), "—") }
            else {
                val reports = OmsApiClient.inspectionReports()
                if (reports.isNotEmpty()) {
                    ProjectRepository.refresh()
                    check(ProjectRepository.errorMessage == null) { "Project context unavailable" }
                }
                val projects = ProjectRepository.projects.associateBy { it.id }
                rows = reports.mapNotNull { item ->
                    val project = projects[item.projectUuid]
                    if (tranche != null && project?.trancheNumber !in (if (tranche == 1) setOf(1, 8) else setOf(2, 9))) null
                    else DashboardReportRow(item.report, item.report.subprojectCode ?: project?.siteNumber.orEmpty(),
                        project?.region?.let(::canonicalUkraineRegion) ?: "—", project)
                }
            }
            page = 0
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true }
        finally { loading = false }
    }
    val ordered = remember(rows, region) { rows.filter { region == null || it.region == region }
        .sortedWith(compareByDescending<DashboardReportRow> { it.report.inspectionDate }.thenBy { it.report.uuid }) }
    val pages = ((ordered.size + 4) / 5).coerceAtLeast(1)
    val current = page.coerceIn(0, pages - 1)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(LocalizationManager.t("dashboard_latest_reports"), style = MaterialTheme.typography.titleMedium)
            when {
                loading -> ContentState(LocalizationManager.t("loading_dashboard"), loading = true)
                failed -> ContentState(LocalizationManager.t("error_load_dashboard"), error = true, onRetry = { retry++ })
                else -> {
                    @Composable fun Regions(modifier: Modifier) {
                        Surface(modifier, shape = MaterialTheme.shapes.medium,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(LocalizationManager.t("region"), style = MaterialTheme.typography.titleSmall)
                                WorkspaceFilterChip(selected = region == null, onClick = { region = null },
                                    label = { Text("${LocalizationManager.t("all")}: ${rows.size}") })
                                rows.groupingBy { it.region }.eachCount().entries.sortedBy { it.key }.forEach { (key, count) ->
                                    WorkspaceFilterChip(selected = region == key, onClick = { region = key },
                                        label = { Text("${localizedUkraineRegion(key)}: $count") })
                                }
                            }
                        }
                    }
                    @Composable fun Reports(modifier: Modifier) {
                        if (canOpen && !WorkspaceBrand.legacySources) {
                            Box(modifier) { InspectionPhotos(ordered, onOpen) }
                            return
                        }
                        Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (ordered.isEmpty()) Text(LocalizationManager.t("no_search_results"))
                            ordered.drop(current * 5).take(5).forEach { row ->
                                WorkspaceTextButton(onClick = { onOpen(row.report.uuid) }, enabled = canOpen,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
                                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("${row.code.ifBlank { row.report.inspectionCode }} · ${row.report.inspectionDate.toOmsDate()}",
                                            modifier = Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium)
                                        row.project?.localizedName()?.takeIf(String::isNotBlank)?.let { name ->
                                            Text(name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                            if (pages > 1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                WorkspaceTextButton(onClick = { page = current - 1 }, enabled = current > 0) { Text(LocalizationManager.t("previous_page")) }
                                Text("${current + 1} / $pages", style = MaterialTheme.typography.labelSmall)
                                WorkspaceTextButton(onClick = { page = current + 1 }, enabled = current < pages - 1) { Text(LocalizationManager.t("next_page")) }
                            }
                        }
                    }
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        if (maxWidth >= 720.dp) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (canOpen) Regions(Modifier.width(230.dp))
                            Reports(Modifier.weight(1f))
                        } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (canOpen) Regions(Modifier.fillMaxWidth())
                            Reports(Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}

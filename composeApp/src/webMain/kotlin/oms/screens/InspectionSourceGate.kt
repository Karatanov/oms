package oms.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import oms.components.ContentState
import oms.components.WorkspaceOutlinedButton
import oms.data.OmsApiClient
import oms.data.openOmsDownload
import oms.localization.LocalizationManager

/** PDF evidence stays read-only; never send it through the Excel/SIR editor. */
@Composable
internal fun InspectionSourceGate(reportUuid: String?, onBack: () -> Unit, content: @Composable () -> Unit) {
    if (reportUuid == null) { content(); return }
    var fileName by remember(reportUuid) { mutableStateOf<String?>(null) }
    var failed by remember(reportUuid) { mutableStateOf(false) }
    var retry by remember(reportUuid) { mutableStateOf(0) }
    LaunchedEffect(reportUuid, retry) {
        failed = false
        try { fileName = OmsApiClient.inspectionSourceInfo(reportUuid).fileName }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true }
    }
    if (fileName?.endsWith(".pdf", true) == false) { content(); return }
    oms.navigation.ReportRouteReadiness(fileName == null && !failed, failed)
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when {
            failed -> ContentState(LocalizationManager.t("report_preview_failed"), error = true, onRetry = { retry++ })
            fileName == null -> ContentState(LocalizationManager.t("loading_records"), loading = true)
            else -> {
                Text(LocalizationManager.t("report_preview"), style = MaterialTheme.typography.titleLarge)
                Text(fileName.orEmpty())
                Text(LocalizationManager.t("inspection_pdf_readonly"))
                WorkspaceOutlinedButton(onClick = { openOmsDownload(OmsApiClient.inspectionReportPdfUrl(reportUuid)) }) {
                    Text(LocalizationManager.t("download_report_pdf"))
                }
            }
        }
        WorkspaceOutlinedButton(onClick = onBack) { Text(LocalizationManager.t("close")) }
    }
}

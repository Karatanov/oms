package oms.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Feedback
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.key.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import oms.data.OmsApiClient
import oms.data.ApiFeedbackRequest
import oms.localization.LocalizationManager
import oms.navigation.Screen
import oms.urp3.FeedbackOptions
import kotlin.random.Random

private fun feedbackPage(screen: Screen): String = when (screen) {
    Screen.Dashboard -> "Dashboard"
    Screen.Projects, Screen.CreateProject, Screen.EditProject, Screen.ProjectDetail -> "Projects"
    Screen.Map -> "Map"
    Screen.Inspections, Screen.CreateInspection -> "Inspection Reports / SIR"
    Screen.Financial -> "Financial Monitoring"
    Screen.Documents -> "Documents"
    Screen.Admin -> "Administration"
    Screen.Login -> "Authentication / Users"
    Screen.Procurement -> "Procurement"
}

private val pageKeys = mapOf(
    "Dashboard" to "dashboard", "Projects" to "projects", "Map" to "map",
    "Inspection Reports / SIR" to "inspection_reports", "Financial Monitoring" to "financial_monitoring",
    "Documents" to "documents", "Administration" to "admin_title", "Procurement" to "procurement_title",
    "Authentication / Users" to "feedback_users", "Database" to "feedback_database", "General / System" to "feedback_general"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FeedbackDialog(currentScreen: Screen, onDismiss: () -> Unit) {
    fun t(key: String) = LocalizationManager.t(key)
    var page by remember { mutableStateOf(feedbackPage(currentScreen)) }
    var type by remember { mutableStateOf("Correction") }
    var description by remember { mutableStateOf("") }
    var date by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var configured by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var receipt by remember { mutableStateOf<Int?>(null) }
    var attempt by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    // Retain this payload after an uncertain network result; retry the same operation.
    var submitted by remember { mutableStateOf<ApiFeedbackRequest?>(null) }
    val requestId = remember { List(4) { Random.nextInt().toUInt().toString(16).padStart(8, '0') }.joinToString("") }
    fun sendFeedback() {
        if (!configured || loading || sending || receipt != null || description.isBlank()) return
        val payload = submitted ?: ApiFeedbackRequest(requestId, page, type, description.trim()).also { submitted = it }
        sending = true
        error = null
        scope.launch {
            try {
                val result = OmsApiClient.submitFeedback(payload)
                receipt = result.number
                date = result.date
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "feedback_retry" }
            finally { sending = false }
        }
    }
    LaunchedEffect(attempt) {
        loading = true
        error = null
        try {
            val availability = OmsApiClient.feedbackAvailability()
            date = availability.date
            configured = availability.configured
            if (!configured) error = "feedback_unconfigured"
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "feedback_failed" }
        finally { loading = false }
    }
    var confirmDiscard by remember { mutableStateOf(false) }
    val descriptionFocus = remember { FocusRequester() }
    val returnFocus = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }
    val submitFocus = remember { FocusRequester() }
    val dismiss: () -> Unit = {
        when {
            sending -> Unit
            confirmDiscard -> confirmDiscard = false
            receipt == null && description.isNotBlank() -> confirmDiscard = true
            else -> onDismiss()
        }
    }
    WasmSafeOverlay(onDismiss = if (sending) null else dismiss) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Surface(Modifier.widthIn(max = 560.dp).fillMaxWidth()
                    .onPreviewKeyEvent { event ->
                        if (!confirmDiscard && receipt == null && event.type == KeyEventType.KeyDown &&
                            event.key == Key.Enter && (event.isCtrlPressed || event.isMetaPressed) && !event.isAltPressed) {
                            sendFeedback()
                            true
                        } else false
                    }.semantics { testTag = "feedback-dialog" },
                shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                val compact = maxWidth < 480.dp
                LaunchedEffect(confirmDiscard, receipt, sending) {
                    val target = when {
                        confirmDiscard -> returnFocus
                        receipt != null -> closeFocus
                        sending -> null
                        submitted != null -> submitFocus
                        compact -> null
                        else -> descriptionFocus
                    }
                    if (target != null) {
                        withFrameNanos { }
                        target.requestFocus()
                    }
                }
                Column(Modifier.padding(if (compact) 16.dp else 24.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Outlined.Feedback, null, tint = MaterialTheme.colorScheme.primary)
                        Text(t("feedback_title"), style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall)
                    }
                    if (confirmDiscard) {
                        Text(t("feedback_discard_prompt"), style = MaterialTheme.typography.bodyLarge)
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            oms.components.WorkspaceTextButton(onClick = onDismiss) { Text(t("feedback_discard")) }
                            oms.components.WorkspaceButton(onClick = { confirmDiscard = false }, modifier = Modifier.focusRequester(returnFocus)) { Text(t("feedback_return")) }
                        }
                    } else if (receipt != null) {
                        Surface(
                            Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                        ) {
                            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(28.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(t("feedback_success"), style = MaterialTheme.typography.bodyMedium)
                                    SelectionContainer {
                                        Text("#$receipt", style = MaterialTheme.typography.headlineSmall)
                                    }
                                }
                            }
                        }
                        oms.components.WorkspaceButton(onClick = dismiss, modifier = Modifier.align(Alignment.End).focusRequester(closeFocus)) { Text(t("close")) }
                    } else {
                        Text(t("feedback_hint"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (oms.data.WorkspaceBrand.legacySources) {
                            SelectionContainer {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("Email: omsadmin@umitaf.eu", style = MaterialTheme.typography.bodyMedium)
                                    Text("${t("feedback_phone_example")}: +380 00 000 00 00",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(t("feedback_page"), style = MaterialTheme.typography.labelLarge)
                            InlineOptionPicker(FeedbackOptions.pages, page, t("feedback_page"), { page = it },
                                itemLabel = { pageKeys[it]?.let(LocalizationManager::t) ?: it }, enabled = !sending && submitted == null)
                        }
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(t("feedback_type"), style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FeedbackOptions.types.forEach { option ->
                                    oms.components.WorkspaceFilterChip(
                                        selected = type == option,
                                        onClick = { type = option },
                                        enabled = !sending && submitted == null,
                                        label = { Text(t(if (option == "Correction") "feedback_correction" else "feedback_improvement")) }
                                    )
                                }
                            }
                        }
                        val isProblem = type == "Correction"
                        OutlinedTextField(description, { description = it.take(FeedbackOptions.maxDescriptionLength) },
                            modifier = Modifier.fillMaxWidth().focusRequester(descriptionFocus).semantics { testTag = "feedback-description" },
                            enabled = !sending && submitted == null, label = { Text(t(if (isProblem) "feedback_description" else "feedback_proposal")) },
                            placeholder = { Text(t(if (isProblem) "feedback_description_example" else "feedback_proposal_hint")) },
                            minLines = if (compact) 3 else 4, maxLines = if (compact) 5 else 8,
                            supportingText = {
                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (description.length == FeedbackOptions.maxDescriptionLength) {
                                        Text(t("feedback_text_limit"), color = MaterialTheme.colorScheme.error)
                                    }
                                    FlowRow(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        if (date.isNotEmpty()) Text("${t("feedback_date")}: ${date.split('-').reversed().joinToString(".")}",
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(
                                            "${description.length} / ${FeedbackOptions.maxDescriptionLength}",
                                            color = if (description.length >= FeedbackOptions.maxDescriptionLength * .9)
                                                MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            })
                        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                        error?.let { ContentState(t(it), error = true, onRetry = if (!configured && !loading) ({ attempt++ }) else null) }
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            oms.components.WorkspaceTextButton(onClick = dismiss, enabled = !sending) { Text(t("cancel")) }
                            OmsTooltipBox(tooltip = { Text("${t("feedback_send")} · Ctrl / ⌘ + Enter") }) {
                            oms.components.WorkspaceButton(enabled = configured && !loading && !sending && description.isNotBlank(), onClick = ::sendFeedback, modifier = Modifier.focusRequester(submitFocus).semantics { testTag = "feedback-submit" }) {
                                if (sending) {
                                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(t(if (sending) "feedback_sending" else if (submitted != null) "retry" else "feedback_send"))
                            }
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

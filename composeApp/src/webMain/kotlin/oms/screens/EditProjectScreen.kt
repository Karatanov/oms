package oms.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import oms.data.*
import oms.localization.LocalizationManager as L
import oms.model.Project

@Composable
fun EditProjectScreen(project: Project, onCancel: () -> Unit = {}, onSaved: (Project) -> Unit = {}) {
    var state by remember(project.id) { mutableStateOf<ProjectFormState?>(null) }
    var error by remember(project.id) { mutableStateOf<String?>(null) }
    var loadAttempt by remember(project.id) { mutableStateOf(0) }
    oms.navigation.ReportRouteReadiness(state == null && error == null, error != null)
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(project.id, loadAttempt) {
        runCatching { OmsApiClient.projectDetails(project.id).data }
            .onSuccess { details ->
                state = ProjectFormState(details)
            }.onFailure { error = L.t("error_load_project") }
    }
    MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(onPrimary = Color.White)) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(oms.layout.workspacePadding()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                oms.components.PageHeading(L.t("edit_project"), Icons.Default.Edit)
                val form = state
                val loadError = error
                if (form == null && loadError != null) {
                    oms.components.ContentState(loadError, error = true, onRetry = {
                        error = null
                        loadAttempt++
                    })
                    oms.components.WorkspaceOutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier.align(Alignment.End)
                    ) { Text(L.t("cancel")) }
                } else if (form == null) {
                    oms.components.ContentState(L.t("loading_records"), loading = true)
                } else {
                    ProjectForm(form, emptyList(), editing = true)
                    ProjectValidationSummary(form)
                    error?.let { oms.components.ContentState(it, error = true) }
                    oms.components.WrappingActions(Modifier.fillMaxWidth()) {
                        oms.components.WorkspaceOutlinedButton(onClick = onCancel, enabled = !saving) { Text(L.t("cancel")) }
                        oms.components.WorkspaceButton(enabled = !saving, onClick = {
                            error = null
                            if (form.validate(true) == null) scope.launch {
                                saving = true
                                runCatching { OmsApiClient.updateProject(project.id, form.updateRequest()) }
                                    .onSuccess { runCatching { ProjectRepository.refresh(force = true) }; onSaved(ProjectRepository.projects.firstOrNull { it.id == project.id } ?: project) }
                                    .onFailure { error = L.t("project_save_failed") }
                                saving = false
                            }
                        }) {
                            oms.components.FormSubmitLabel(L.t("save_changes"), saving)
                        }
                    }
                }
            }
            state?.takeIf { it.showPayments }?.let { form ->
                RegistryPayments(project, form)
            }
        }
    }
}

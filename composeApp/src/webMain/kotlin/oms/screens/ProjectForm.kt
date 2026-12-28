package oms.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.border
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import oms.components.*
import oms.data.WorkspaceBrand
import oms.data.ApiProject
import oms.localization.LocalizationManager as L

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProjectForm(
    state: ProjectFormState,
    parents: List<ApiProject>,
    editing: Boolean,
    loadParentsOnOpen: (suspend () -> List<ApiProject>)? = null
) {
    var geocoding by remember { mutableStateOf(false) }
    fun programmeParent(options: List<ApiProject>): ApiProject? =
        options.firstOrNull {
            WorkspaceBrand.legacySources && it.projectType.equals("project", true) &&
                (it.name.equals("Ukraine Recovery III", true) || it.name.equals("Ukraine Recovery Programme III", true))
        } ?: options.firstOrNull { it.projectType.equals("project", true) }
    fun field(key: String, label: String, modifier: Modifier = Modifier, lines: Int = 1) = @Composable {
        ProjectFieldValidation(state, key, modifier) {
            OutlinedTextField(state[key], { state[key] = it.safeTextInput(if (lines > 1) 8_000 else 500) }, label = { Text(L.t(label)) }, modifier = Modifier.fillMaxWidth(),
                isError = state.validationAttempt > 0 && key in state.errors(), singleLine = lines == 1, minLines = lines)
        }
    }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(if (oms.layout.LocalMobileLayout.current) 12.dp else 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FormSectionTitle(L.t("basic_information"), Icons.Default.Folder)
            if (!editing) {
                val types = listOf("project", "subproject", "subproject_part")
                fun selectType(type: String) {
                    if (type == state.projectType) return
                    state.projectType = type
                    state.parentUuid = null
                }
                if (oms.layout.LocalMobileLayout.current) {
                    InlineOptionPicker(
                        options = types,
                        selected = state.projectType,
                        prompt = L.t("project_type"),
                        onSelect = { selectType(it) },
                        itemLabel = { L.t(it) },
                        showSelectionContext = true
                    )
                } else {
                    WrappingActions(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        types.forEach { type ->
                            WorkspaceFilterChip(
                                selected = state.projectType == type,
                                onClick = { selectType(type) },
                                label = { Text(L.t(type)) }
                            )
                        }
                    }
                }
                if (state.projectType != "project") {
                    val parentType = if (state.projectType == "subproject") "project" else "subproject"
                    val choices = parents.filter { it.projectType == parentType }
                    val selectedParent = choices.firstOrNull { it.uuid == state.parentUuid }
                    val parentLabel: (ApiProject) -> String = { "${it.siteNumber} — ${it.name}" }
                    val selectParent: (ApiProject) -> Unit = { state.parentUuid = it.uuid }
                    val loadChoices: suspend () -> List<ApiProject> = {
                        (loadParentsOnOpen?.invoke() ?: choices).filter { it.projectType == parentType }
                    }
                    ProjectFieldValidation(state, "parent") {
                        if (parentType == "subproject") {
                            SearchableOptionPicker(
                                options = choices,
                                selected = selectedParent,
                                label = L.t("select_parent_subproject"),
                                onSelect = selectParent,
                                itemLabel = parentLabel,
                                placeholder = L.t("parent_subproject_search"),
                                loadOptionsOnInput = if (parents.isEmpty()) loadChoices else null,
                                restoreSelectionOnDismiss = true
                            )
                        } else {
                            var attempt by remember { mutableStateOf(0) }
                            var loading by remember { mutableStateOf(parents.isEmpty()) }
                            var failed by remember { mutableStateOf(false) }
                            LaunchedEffect(attempt) {
                                try {
                                    val options = loadParentsOnOpen?.invoke() ?: parents
                                    if (state.projectType == "subproject" && state.parentUuid == null)
                                        state.parentUuid = programmeParent(options)?.uuid
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    failed = true
                                } finally {
                                    loading = false
                                }
                            }
                            when {
                                loading -> ContentState(L.t("loading_records"), loading = true)
                                failed -> ContentState(L.t("picker_load_failed"), error = true, onRetry = {
                                    failed = false
                                    loading = true
                                    attempt++
                                })
                                else -> InlineOptionPicker(
                                    choices, selectedParent, L.t("select_parent_project"),
                                    selectParent, parentLabel, loadOptionsOnOpen = loadChoices
                                )
                            }
                        }
                    }
                }
            }
            FormPair(
                { field("name", "project_name_required", it)() },
                { field("code", if (state.projectType == "subproject_part") "subproject_part_code" else "project_code_required", it)() }
            )
            if (state.registryEditing) {
                field("nameEn", "registry_name_en", Modifier.fillMaxWidth(), 2)()
                FormPair({ field("community", "community", it)() }, { field("communityEn", "registry_community_en", it)() })
            }
            if (oms.data.WorkspaceBrand.legacySources) InlineOptionPicker(
                options = listOf(1, 2),
                selected = state.trancheNumber(),
                prompt = L.t("tranche"),
                onSelect = { state["tranche"] = if (it == 2) "B" else "A" },
                itemLabel = { if (it == 2) L.t("tranche_b") else L.t("tranche_a") },
                modifier = Modifier.widthIn(max = 220.dp),
                fillWidth = false
            )
            field("description", "description", Modifier.fillMaxWidth(), 3)()
            val statuses = listOf("planned", "active", "suspended", "completed", "archived", "dlp")
            if (oms.layout.LocalMobileLayout.current) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    InlineOptionPicker(
                        options = statuses,
                        selected = state["status"].takeIf { it in statuses },
                        prompt = L.t("status"),
                        onSelect = { state["status"] = it },
                        itemLabel = { L.t("project_status_$it") },
                        modifier = Modifier.weight(1f),
                        showSelectionContext = true
                    )
                    ProjectStatusInfoButton()
                }
            } else {
                ProjectStatusLabelWithInfo(style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    statuses.forEach { status ->
                        WorkspaceFilterChip(state["status"] == status, { state["status"] = status }, { Text(L.t("project_status_$status")) })
                    }
                }
            }
            FormPair(
                { SectorSelector(state["sector"], { value -> state["sector"] = value }, it) },
                { ConstructionTypeSelector(state["constructionType"], { value -> state["constructionType"] = value }, it) }
            )
            FormSectionTitle(L.t("financial_parameters"), Icons.Default.AccountBalanceWallet)
            ProjectRateStatus(state)
            ProjectFieldValidation(state, "budget") {
            ProjectMoneyField(L.t("total_project_cost"), state.money.getValue("budget"), state.currentRate, amountRequired = true) { state.money = state.money + ("budget" to it) }
            }
            if (oms.data.WorkspaceBrand.legacySources) ProjectFieldValidation(state, "eib_financing") {
            ProjectMoneyField(L.t("subproject_cost_eib_financing"), state.money.getValue("eib_financing"), state.currentRate) { state.money = state.money + ("eib_financing" to it) }
            }
            ProjectFieldValidation(state, "local_financing") {
            ProjectMoneyField(L.t("subproject_cost_local_financing"), state.money.getValue("local_financing"), state.currentRate) { state.money = state.money + ("local_financing" to it) }
            }
            ProjectFieldValidation(state, "supervision") {
            ProjectMoneyField(L.t("technical_supervision_contract_amount"), state.money.getValue("supervision"), state.currentRate) { state.money = state.money + ("supervision" to it) }
            }
            ProjectFieldValidation(state, "engineer") {
            ProjectMoneyField(L.t("engineer_consultant_contract_amount"), state.money.getValue("engineer"), state.currentRate) { state.money = state.money + ("engineer" to it) }
            }
            ProjectFieldValidation(state, "construction") {
            ProjectMoneyField(L.t(if (state.registryEditing) "construction_contract_uah" else "construction_contract_amount"), state.money.getValue("construction"), state.currentRate) { state.money = state.money + ("construction" to it) }
            }
            FormSectionTitle(L.t("parameters_and_location"), Icons.Default.LocationOn)
            field("address", "address", Modifier.fillMaxWidth())()
            FormPair(
                { ProjectFieldValidation(state, "region", it) { UkraineRegionAutocomplete(state["region"], { value -> state["region"] = value }, L.t("region"), Modifier.fillMaxWidth(), false) } },
                { ProjectFieldValidation(state, "city", it) { UkraineCityAutocomplete(state["city"], { value -> state["city"] = value }, L.t("city"), Modifier.fillMaxWidth(), false) } }
            )
            AddressCoordinatesCalculator(state["address"], state["city"], state["region"], geocoding, { geocoding = it },
                { lat, lon -> state["latitude"] = lat; state["longitude"] = lon })
            Text(L.t(if (geocoding) "gps_automatic_hint" else "gps_manual_hint"), style = MaterialTheme.typography.bodySmall)
            FormPair(
                { CoordinateField(state, "latitude", geocoding, it) },
                { CoordinateField(state, "longitude", geocoding, it) },
                rowMinWidth = 332.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
            )
        }
    }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(if (oms.layout.LocalMobileLayout.current) 12.dp else 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FormSectionTitle(L.t("construction_contractor_information"), Icons.Default.Engineering)
            field("contractorName", "contractor_name", Modifier.fillMaxWidth())()
            if (state.registryEditing) field("contractorEn", "registry_contractor_en", Modifier.fillMaxWidth())()
            FormPair(
                { field("constructionContractNumber", "contract_number", it)() },
                { ProjectFieldValidation(state, "constructionContractSigningDate", it) { OmsDateField(state["constructionContractSigningDate"], { value -> state["constructionContractSigningDate"] = value }, L.t("contract_date"), Modifier.fillMaxWidth()) } }
            )
            ConstructionDates(
                { ProjectFieldValidation(state, "constructionStartDate", it) { OmsDateField(state["constructionStartDate"], { value -> state["constructionStartDate"] = value }, L.t("construction_start_date"), Modifier.fillMaxWidth()) } },
                { ProjectFieldValidation(state, "projectedCompletionTime", it) { OmsDateField(state["projectedCompletionTime"], { value -> state["projectedCompletionTime"] = value }, L.t(if (state.registryEditing) "contract_end_date" else "planned_end_date"), Modifier.fillMaxWidth()) } },
                { ProjectFieldValidation(state, "endDate", it) { OmsDateField(state["endDate"], { value -> state["endDate"] = value }, L.t("actual_end_date"), Modifier.fillMaxWidth()) } }
            )
        }
    }
    if (state.registryEditing) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.fillMaxWidth().padding(if (oms.layout.LocalMobileLayout.current) 12.dp else 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FormSectionTitle(L.t("registry_contracts"), Icons.Default.Edit)
                Text(L.t("registry_auto_hint"), style = MaterialTheme.typography.bodySmall)
                FormPair(
                    { field("fundingWorks", "funding_works_uah", it)() },
                    { RegistryAmount(state, "contractedTotal", "contracted_total_uah", it) }
                )
                FormPair(
                    { RegistryAmount(state, "approvedFundingPct", "approved_funding_pct", it) },
                    { RegistryAmount(state, "contractDuration", "contract_duration_months", it) }
                )
                Text(L.t("paid_construction_uah"), style = MaterialTheme.typography.titleSmall)
                Text(state.paidConstruction.ifBlank { "—" }, style = MaterialTheme.typography.titleLarge)
                Text(L.t("registry_payment_hint"), style = MaterialTheme.typography.bodySmall)
                oms.components.WorkspaceOutlinedButton(onClick = { state.showPayments = true }) {
                    Text(L.t("financial_records"))
                }
                FormSectionTitle(L.t("registry_docs"), Icons.Default.Description)
                Text(L.t("registry_docs_hint"), style = MaterialTheme.typography.bodySmall)
                FormPair({ field("dedUrl", "ded_documentation", it)() }, { field("estimateUrl", "estimate_documentation", it)() })
                FormPair({ field("expertiseUrl", "project_expertise", it)() }, { field("permitUrl", "construction_permit", it)() })
                FormSectionTitle(L.t("registry_progress"), Icons.Default.Engineering)
                FormPair({ field("workStatus", "construction_work_status", it)() }, { field("completedWorkPct", "completed_work_pct", it)() })
                field("workComments", "construction_work_comments", Modifier.fillMaxWidth(), 3)()
            }
        }
    }
    ContractInformationCard(
        state = state, prefix = "technicalSupervision",
        title = L.t("technical_supervision_information"), icon = Icons.Default.Visibility,
        name = state["technicalSupervisionName"], onNameChange = { state["technicalSupervisionName"] = it.safeTextInput(500) },
        contractNumber = state["technicalSupervisionContractNumber"], onContractNumberChange = { state["technicalSupervisionContractNumber"] = it.safeTextInput(500) },
        contractDate = state["technicalSupervisionContractDate"], onContractDateChange = { state["technicalSupervisionContractDate"] = it },
        startDate = state["technicalSupervisionStartDate"], onStartDateChange = { state["technicalSupervisionStartDate"] = it },
        plannedEndDate = state["technicalSupervisionPlannedEndDate"], onPlannedEndDateChange = { state["technicalSupervisionPlannedEndDate"] = it },
        duration = state.durationLabel("technicalSupervisionStartDate", "technicalSupervisionPlannedEndDate")
    )
    ContractInformationCard(
        state = state, prefix = "engineerConsultant",
        title = L.t("engineer_consultant_information"), icon = Icons.Default.SupportAgent,
        name = state["engineerConsultantName"], onNameChange = { state["engineerConsultantName"] = it.safeTextInput(500) },
        contractNumber = state["engineerConsultantContractNumber"], onContractNumberChange = { state["engineerConsultantContractNumber"] = it.safeTextInput(500) },
        contractDate = state["engineerConsultantContractDate"], onContractDateChange = { state["engineerConsultantContractDate"] = it },
        startDate = state["engineerConsultantStartDate"], onStartDateChange = { state["engineerConsultantStartDate"] = it },
        plannedEndDate = state["engineerConsultantPlannedEndDate"], onPlannedEndDateChange = { state["engineerConsultantPlannedEndDate"] = it },
        duration = state.durationLabel("engineerConsultantStartDate", "engineerConsultantPlannedEndDate")
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContractInformationCard(
    state: ProjectFormState, prefix: String,
    title: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
    name: String, onNameChange: (String) -> Unit,
    contractNumber: String, onContractNumberChange: (String) -> Unit,
    contractDate: String, onContractDateChange: (String) -> Unit,
    startDate: String, onStartDateChange: (String) -> Unit,
    plannedEndDate: String, onPlannedEndDateChange: (String) -> Unit,
    duration: String
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(if (oms.layout.LocalMobileLayout.current) 12.dp else 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FormSectionTitle(title, icon)
            ProjectFieldValidation(state, prefix + "Name") { OutlinedTextField(name, onNameChange, label = { Text(L.t("organization_name")) }, modifier = Modifier.fillMaxWidth(), singleLine = true) }
            FormPair(
                { modifier -> ProjectFieldValidation(state, prefix + "ContractNumber", modifier) { OutlinedTextField(contractNumber, onContractNumberChange, label = { Text(L.t("contract_number")) }, modifier = Modifier.fillMaxWidth(), singleLine = true) } },
                { modifier -> ProjectFieldValidation(state, prefix + "ContractDate", modifier) { OmsDateField(contractDate, onContractDateChange, L.t("contract_date"), Modifier.fillMaxWidth()) } }
            )
            FormTriplet(
                { modifier -> ProjectFieldValidation(state, prefix + "StartDate", modifier) { OmsDateField(startDate, onStartDateChange, L.t("contract_start_date"), Modifier.fillMaxWidth()) } },
                { modifier -> ProjectFieldValidation(state, prefix + "PlannedEndDate", modifier) { OmsDateField(plannedEndDate, onPlannedEndDateChange, L.t("contract_planned_end_date"), Modifier.fillMaxWidth()) } },
                { modifier ->
                    FlowRow(
                        modifier = modifier,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        itemVerticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(L.t("contract_duration"), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(duration.ifBlank { "—" }, style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary)
                    }
                }
            )
        }
    }
}

@Composable
private fun CoordinateField(state: ProjectFormState, key: String, geocoding: Boolean, modifier: Modifier) {
    ProjectFieldValidation(state, key, modifier) {
        OutlinedTextField(
            value = state[key],
            onValueChange = { value -> value.coordinateInputOrNull()?.let { state[key] = it } },
            label = { Text(L.t(key)) },
            enabled = !geocoding,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            isError = state.validationAttempt > 0 && key in state.errors(),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun RegistryAmount(state: ProjectFormState, key: String, label: String, modifier: Modifier) {
    ProjectFieldValidation(state, key, modifier) {
        val saved = state.registry[key].orEmpty().takeIf { state.registry["manual_" + key] != "true" }
        OutlinedTextField(state[key], { state[key] = it.take(32) },
            label = { Text(L.t(label)) },
            placeholder = { Text(saved?.takeIf(String::isNotBlank) ?: L.t("registry_auto")) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            isError = state.validationAttempt > 0 && key in state.errors(),
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        if (state[key].isBlank()) Text(listOfNotNull(L.t("registry_auto"), saved?.takeIf(String::isNotBlank)).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FormPair(
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
    rowMinWidth: Dp = 700.dp
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < rowMinWidth) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            first(Modifier.fillMaxWidth()); second(Modifier.fillMaxWidth())
        } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            first(Modifier.weight(1f)); second(Modifier.weight(1f))
        }
    }
}

@Composable
private fun FormTriplet(
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
    third: @Composable (Modifier) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (maxWidth < 900.dp * scale) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FormPair(first, second, rowMinWidth = 640.dp * scale)
            third(Modifier.fillMaxWidth())
        } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            first(Modifier.weight(1f))
            second(Modifier.weight(1f))
            third(Modifier.width(170.dp))
        }
    }
}

@Composable
private fun ConstructionDates(
    start: @Composable (Modifier) -> Unit,
    plannedEnd: @Composable (Modifier) -> Unit,
    actualEnd: @Composable (Modifier) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (maxWidth < 900.dp * scale) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                start(Modifier.fillMaxWidth())
                FormPair(plannedEnd, actualEnd, rowMinWidth = 640.dp * scale)
            }
        } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            start(Modifier.weight(1f))
            plannedEnd(Modifier.weight(1f))
            actualEnd(Modifier.weight(1f))
        }
    }
}

/**
 * Coordinates are intentionally short.  Rejecting an oversized clipboard
 * payload before evaluating a regular expression prevents the WASM UI from
 * freezing when somebody pastes a whole spreadsheet or web page into a field.
 */
internal fun String.coordinateInputOrNull(): String? =
    takeIf { length <= 24 && matches(Regex("-?[0-9.,]*")) }

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ProjectFieldValidation(state: ProjectFormState, key: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val message = if (state.validationAttempt > 0) state.errors()[key] else null
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(state.validationAttempt) {
        if (state.validationAttempt > 0 && state.errors().keys.firstOrNull() == key) requester.bringIntoView()
    }
    Column(modifier.bringIntoViewRequester(requester).then(if (message != null)
        Modifier.border(1.dp, MaterialTheme.colorScheme.error, MaterialTheme.shapes.small).padding(6.dp) else Modifier)) {
        content()
        message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
internal fun ProjectValidationSummary(state: ProjectFormState) {
    if (state.validationAttempt == 0) return
    val count = state.errors().size
    if (count > 0) {
        Box(
            Modifier.fillMaxWidth().buttonHandCursor().chartControlFocus()
                .clickable(role = Role.Button, onClickLabel = L.t("project_first_error")) {
                    state.validationAttempt++
                }
        ) {
            ContentState(L.t("project_invalid_fields").replace("{count}", count.toString()), error = true)
        }
    }
}

@Composable
private fun ProjectRateStatus(state: ProjectFormState) {
    if (state.currentRate != null) return
    var attempt by remember(state) { mutableStateOf(0) }
    var failed by remember(state, attempt) { mutableStateOf(false) }
    LaunchedEffect(state, attempt) {
        try {
            state.applyRate(oms.data.OmsApiClient.projectExchangeRate())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    if (failed) {
        ContentState(L.t("project_money_rate_unavailable"), onRetry = { attempt++ })
    } else {
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

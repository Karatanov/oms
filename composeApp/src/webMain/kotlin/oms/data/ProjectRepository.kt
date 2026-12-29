package oms.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import oms.model.Project
import oms.model.ProjectStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import oms.localization.LocalizationManager

object ProjectRepository {
    private val refreshMutex = Mutex()
    private val snapshotState = ProjectSnapshotState()
    var loading by mutableStateOf(false)
        private set
    var projects by mutableStateOf<List<Project>>(emptyList())
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set

    /**
     * Keeps navigation between screens responsive.  Mutating flows pass
     * [force] so that their change is visible immediately; read-only screens
     * reuse the same in-memory snapshot instead of requesting projects again.
     */
    suspend fun refresh(force: Boolean = false) = refreshMutex.withLock {
        val attempt = snapshotState.beginRefresh(force, errorMessage != null) ?: return@withLock
        loading = true
        try {
            val refreshed = OmsApiClient.projects().map { api ->
                Project(
                    id = api.uuid,
                    projectType = api.projectType,
                    trancheNumber = api.trancheNumber,
                    parentProjectUuid = api.parentProjectUuid,
                    name = api.name,
                    nameEn = api.nameEn,
                    beneficiaryNameUk = api.beneficiaryNameUk,
                    beneficiaryNameEn = api.beneficiaryNameEn,
                    siteNumber = api.siteNumber,
                    region = api.region,
                    city = api.city,
                    cityEn = api.cityEn,
                    sector = api.sector,
                    constructionType = api.constructionType,
                    budgetPlanned = api.budgetPlanned,
                    budgetDisplayAmount = api.amounts["budget"]?.let { if (WorkspaceBrand.legacySources) it.amount else it.euroAmount() },
                    budgetCurrency = if (!WorkspaceBrand.legacySources && api.amounts["budget"] != null) "EUR" else api.amounts["budget"]?.currency ?: api.currency,
                    financingAmount = api.amounts["eib_financing"]?.amount,
                    financingCurrency = api.amounts["eib_financing"]?.currency,
                    financingDisbursedEurCents = api.financingDisbursedEurCents,
                    registry = api.registry.displayRegistry(),
                    contractorName = api.contractorName,
                    startDate = api.startDate,
                    plannedEndDate = api.plannedEndDate,
                    contractDurationDays = api.contractDurationDays,
                    status = api.status.toProjectStatus(),
                    latitude = api.latitude,
                    longitude = api.longitude,
                    isArchived = api.isArchived
                )
            }
            if (snapshotState.accept(attempt)) {
                projects = refreshed
                errorMessage = null
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (snapshotState.isCurrent(attempt)) errorMessage = LocalizationManager.t("load_records_error")
        } finally {
            loading = false
        }
    }

    /** Successful imports invalidate derived payment/context fields without blanking the UI. */
    fun invalidate() = snapshotState.invalidate()

    fun clear() {
        snapshotState.invalidate()
        projects = emptyList()
        errorMessage = null
    }
}

private fun String.toProjectStatus(): ProjectStatus =
    runCatching { ProjectStatus.valueOf(uppercase()) }.getOrDefault(ProjectStatus.PLANNED)

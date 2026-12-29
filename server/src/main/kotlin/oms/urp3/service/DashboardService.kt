package oms.urp3.service

import oms.urp3.database.tables.*
import oms.urp3.config.AppContainer
import oms.urp3.config.Deployment
import oms.urp3.domain.InspectionReport
import oms.urp3.domain.InspectionReportStatus
import oms.urp3.domain.ProjectAmount
import oms.urp3.domain.ProcurementContractType
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID
import java.time.LocalDate

/**
 * The approved amount in both presentation currencies.  Values are taken from
 * the frozen project conversion, never from a live NBU request made while the
 * dashboard is loading.
 */
data class DashboardSubprojectFunding(
    val projectUuid: String,
    val name: String,
    val region: String,
    val amountUah: Double,
    val amountEur: Double
)
/** Read-only payment ratio from the approved UR III payment-monitoring register. */
data class DashboardSubprojectPaymentProgress(
    val projectUuid: String,
    val code: String,
    val region: String,
    val eligibleContractValueUah: Double?,
    val paidAmountUah: Double?,
    val paymentPct: Double?
)
/** Legacy payload retained for the separate /dashboard endpoint. */
data class DashboardSubprojectProgress(
    val projectUuid: String,
    val code: String,
    val name: String,
    val nameEn: String?,
    val region: String,
    val completionPct: Double,
    val hasCompleteAmounts: Boolean = true
)
data class DashboardMetric(val label: String, val value: Long, val subprojectCodes: List<String> = emptyList())
data class DashboardRecentInspection(val report: InspectionReport, val subprojectCode: String?)
data class DashboardNationalSummary(
    val subprojectsCount: Long,
    val regionsCount: Long,
    val municipalitiesCount: Long,
    val settlementsCount: Long,
    val approvedFundingUah: Double,
    val approvedFundingEur: Double,
    val signedContractsCount: Long,
    val signedContractsAmountUah: Double,
    val servicesPaidEurCents: Long,
    val servicesPaidUahCents: Long?,
    /** Actual paid amount from primary rows of the approved payment-monitoring register. */
    val eibPaidUnderContractsUah: Double? = null,
    val hasCompleteServicesPaidEurAmounts: Boolean = true,
    val signedContractsAmountEur: Double = 0.0,
    val projectBudgetEur: Map<String, Double> = emptyMap()
)
/**
 * Signed-contract indicators mirrored from the engineering dashboard.  The
 * source workbook records actual contract values in UAH, so no speculative
 * EUR conversion is applied here.
 */
data class DashboardContractTypeMetric(
    val type: String,
    val contractsCount: Long,
    val contractAmountUah: Double,
    val contractAmountEur: Double = 0.0
)
data class DashboardOverviewData(
    val recentInspections: List<DashboardRecentInspection>,
    val monthlyActPayments: List<MonthlyActPayment>,
    val subprojectFunding: List<DashboardSubprojectFunding>,
    val subprojectProgress: List<DashboardSubprojectProgress>,
    val subprojectPaymentProgress: List<DashboardSubprojectPaymentProgress>,
    val procurementStatusCounts: List<DashboardMetric>,
    val signedContractsByType: List<DashboardContractTypeMetric>,
    val nationalSummary: DashboardNationalSummary,
    val regionalInvestment: List<DashboardRegionalInvestment> = emptyList()
)

/**
 * Share of the eligible (non-local-co-financed) contract value that has
 * actually been paid. Values above 100 are retained as source anomalies; the
 * presentation layer must never clamp them into a misleading result.
 */
internal fun paymentMonitoringPaymentPct(eligibleValueUah: Double?, paidAmountUah: Double?): Double? {
    if (eligibleValueUah == null || paidAmountUah == null || !eligibleValueUah.isFinite() || !paidAmountUah.isFinite()) return null
    if (eligibleValueUah <= 0.0) return null
    return paidAmountUah * 100.0 / eligibleValueUah
}

private val procurementStatusOrder = listOf(
    "Не розпочато / Not Started",
    "Закупівля триває / Tender Ongoing",
    "Повідомлення про намір укласти договір / Contract award notice",
    "Договір укладено / Contract signed",
    "Відмінено / Cancelled",
    "Договір розірвано / Contract terminated"
)

/**
 * Source procurement spreadsheets contain a few technical values (for example
 * a batch id) in otherwise free-text cells.  A dashboard category must only
 * ever be one of the six statuses agreed for the UI, so normalize bilingual
 * values and ignore anything else rather than rendering a phantom bar.
 */
private fun canonicalProcurementStatus(value: String?): String? {
    val status = value?.trim()?.lowercase().orEmpty()
    return when {
        status.contains("не розпочато") || status.contains("not started") -> procurementStatusOrder[0]
        status.contains("закупівля триває") || status.contains("tender ongoing") -> procurementStatusOrder[1]
        status.contains("повідомлення про намір") || status.contains("contract award notice") -> procurementStatusOrder[2]
        status.contains("договір укладено") || status.contains("contract signed") -> procurementStatusOrder[3]
        status.contains("відмінено") || status.contains("cancelled") -> procurementStatusOrder[4]
        status.contains("договір розірвано") || status.contains("contract terminated") -> procurementStatusOrder[5]
        else -> null
    }
}

private fun procurementStatusMetrics(procurementRecords: List<org.jetbrains.exposed.v1.core.ResultRow>): List<DashboardMetric> {
    val countByStatus = procurementRecords
        .mapNotNull { row -> canonicalProcurementStatus(row[ProcurementRecordTable.purchaseStatus])?.let { status ->
            // DB6.3 can contain several contract/lot rows for one procedure.
            // The status chart follows the Procurement Tracker, where one
            // Procurement ID owns one current status.
            status to (row[ProcurementRecordTable.procurementId]
                ?: row[ProcurementRecordTable.tenderId]
                ?: "record-${row[ProcurementRecordTable.id].value}")
        } }
        .groupBy({ it.first }, { it.second })
        .mapValues { (_, tenderIds) -> tenderIds.distinct().size.toLong() }
    val codesByStatus = procurementRecords.groupBy { canonicalProcurementStatus(it[ProcurementRecordTable.purchaseStatus]) }
        .mapValues { (_, rows) -> rows.map { oms.urp3.paymentSubprojectKey(it[ProcurementRecordTable.subProjectId]) }
            .filter(String::isNotBlank).distinct().sorted() }
    return procurementStatusOrder.map { status -> DashboardMetric(status, countByStatus[status] ?: 0L, codesByStatus[status].orEmpty()) }
}

/**
 * Dashboard source data has historically used several spellings for the same
 * oblast: Ukrainian/English, with or without the "oblast" suffix, and in a
 * few cases the city adjective.  The national indicator must count actual
 * Ukrainian oblasts, rather than raw labels from source spreadsheets.
 *
 * Kyiv city is deliberately not included here: it is a city with special
 * status, not one of Ukraine's 24 oblasts.
 */
private fun canonicalUkraineOblast(value: String?): String? {
    val normalized = value.orEmpty()
        .lowercase()
        .replace('’', '\'')
        .replace(Regex("[^a-zа-яіїєґ']+"), " ")
        .replace(Regex("\\b(область|обл|oblast|region)\\b"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")

    return when {
        normalized.contains("вінни") || normalized.contains("vinnyt") -> "Vinnytsia"
        normalized.contains("волин") || normalized.contains("volyn") -> "Volyn"
        normalized.contains("дніпр") || normalized.contains("dnipro") -> "Dnipropetrovsk"
        normalized.contains("донець") || normalized.contains("donetsk") -> "Donetsk"
        normalized.contains("житом") || normalized.contains("zhytom") -> "Zhytomyr"
        normalized.contains("закар") || normalized.contains("zakarp") || normalized.contains("transcarpath") -> "Zakarpattia"
        normalized.contains("запор") || normalized.contains("zaporiz") -> "Zaporizhzhia"
        normalized.contains("івано") || normalized.contains("frankiv") || normalized.contains("ivano") -> "Ivano-Frankivsk"
        normalized.contains("київ") || normalized.contains("kyiv") || normalized.contains("kiev") -> "Kyiv"
        normalized.contains("кіров") || normalized.contains("kirov") -> "Kirovohrad"
        normalized.contains("луган") || normalized.contains("luhansk") || normalized.contains("lugansk") -> "Luhansk"
        normalized.contains("львів") || normalized.contains("lviv") || normalized.contains("l'viv") -> "Lviv"
        normalized.contains("микола") || normalized.contains("mykol") || normalized.contains("nikola") -> "Mykolaiv"
        normalized.contains("одес") || normalized.contains("odes") -> "Odesa"
        normalized.contains("полтав") || normalized.contains("poltav") -> "Poltava"
        normalized.contains("рівнен") || normalized.contains("rivne") || normalized.contains("rovno") -> "Rivne"
        normalized.contains("сумсь") || normalized == "sumy" -> "Sumy"
        normalized.contains("терноп") || normalized.contains("ternop") -> "Ternopil"
        normalized.contains("харків") || normalized.contains("khark") || normalized.contains("hark") -> "Kharkiv"
        normalized.contains("херсон") || normalized.contains("kherson") -> "Kherson"
        normalized.contains("хмель") || normalized.contains("khmel") || normalized.contains("hmeln") -> "Khmelnytskyi"
        normalized.contains("черкас") || normalized.contains("cherkas") -> "Cherkasy"
        normalized.contains("чернів") || normalized.contains("cherniv") -> "Chernivtsi"
        normalized.contains("черніг") || normalized.contains("chernih") || normalized.contains("chernig") -> "Chernihiv"
        else -> null
    }
}

private fun isConstructionContractSigned(status: String?) =
    status?.let { it.contains("Договір укладено", ignoreCase = true) || it.contains("Contract signed", ignoreCase = true) } == true

/** A tracker procurement can have several DB6.3 contract rows but only one AI total. */
private fun List<org.jetbrains.exposed.v1.core.ResultRow>.uniqueProcurements() =
    distinctBy { row ->
        row[ProcurementRecordTable.procurementId]
            ?: row[ProcurementRecordTable.tenderId]
            ?: "record-${row[ProcurementRecordTable.id].value}"
    }

private fun signedContractAmount(row: org.jetbrains.exposed.v1.core.ResultRow): BigDecimal =
    row[ProcurementRecordTable.signedContractAmountUah]
        ?: row[ProcurementRecordTable.contractAmountUah]
        ?: BigDecimal.ZERO

/**
 * Completion is measured against the value of the actual construction
 * contract.  The tracker total is only a fallback for older imports that did
 * not retain the per-contract value.  It must not take precedence here: the
 * tracker can aggregate several procurement lines and distort one SP's base.
 */
private fun worksContractAmount(row: org.jetbrains.exposed.v1.core.ResultRow): BigDecimal =
    row[ProcurementRecordTable.contractAmountUah]
        ?: row[ProcurementRecordTable.signedContractAmountUah]
        ?: BigDecimal.ZERO

/**
 * Procurement rows can be stored at lot level (for example `KH08_07#Lot2`),
 * while the dashboard renders one bar for the parent subproject.  Keep the
 * two identities separate where an individual lot is needed, but aggregate to
 * this canonical key for the displayed subproject.
 */
internal fun dashboardSubprojectCode(value: String?): String =
    value.orEmpty().substringBefore('#').trim().uppercase()

/** DB6.3's source row id is contract-level and remains unique across lots. */
private fun List<org.jetbrains.exposed.v1.core.ResultRow>.uniqueContracts() =
    distinctBy { row -> row[ProcurementRecordTable.tenderId] ?: "record-${row[ProcurementRecordTable.id].value}" }

/**
 * This chart is physical work completion, not overall cash expenditure.
 * Imported acts for equipment, technical supervision and consulting must not
 * change the result for construction works.
 */
private fun isConstructionWorkAct(row: org.jetbrains.exposed.v1.core.ResultRow): Boolean =
    row[FinancialRecordTable.recordType] == "act" &&
        row[FinancialRecordTable.paymentPurpose].equals("works", ignoreCase = true)

private fun org.jetbrains.exposed.v1.core.ResultRow.contractType(): ProcurementContractType? =
    ProcurementContractType.resolve(this[ProcurementRecordTable.tenderId], this[ProcurementRecordTable.sourceContractType])

private fun isWorksContract(record: org.jetbrains.exposed.v1.core.ResultRow) =
    record.contractType() == ProcurementContractType.WORKS

private val dashboardContractTypeOrder = if (!oms.urp3.config.Deployment.legacy)
    oms.urp3.StandaloneContractType.entries.map { it.key }
else listOf(
    "dashboard_contract_works",
    "dashboard_contract_technical_supervision",
    "dashboard_contract_engineer_consultant"
)

private fun canonicalDashboardContractType(record: org.jetbrains.exposed.v1.core.ResultRow): String? =
    if (!oms.urp3.config.Deployment.legacy) oms.urp3.StandaloneContractType.resolve(
        record[ProcurementRecordTable.sourceContractType], record[ProcurementRecordTable.comments]
    )?.key else when (record.contractType()) {
    ProcurementContractType.WORKS -> "dashboard_contract_works"
    ProcurementContractType.TECHNICAL_SUPERVISION -> "dashboard_contract_technical_supervision"
    ProcurementContractType.ENGINEER_CONSULTANT -> "dashboard_contract_engineer_consultant"
    null -> null
}

private fun signedContractTypeMetrics(
    procurementRecords: List<org.jetbrains.exposed.v1.core.ResultRow>
): List<DashboardContractTypeMetric> {
    val signedByType = procurementRecords.asSequence()
        .filter { isConstructionContractSigned(it[ProcurementRecordTable.purchaseStatus]) }
        .mapNotNull { row -> canonicalDashboardContractType(row)?.let { it to row } }
        .groupBy({ it.first }, { it.second })
    return dashboardContractTypeOrder.map { type ->
        val rows = signedByType[type].orEmpty().uniqueProcurements()
        DashboardContractTypeMetric(
            type = type,
            contractsCount = rows.size.toLong(),
            contractAmountUah = dashboardAmountTotal(rows.asSequence().map(::signedContractAmount)),
            contractAmountEur = dashboardAmountTotal(rows.asSequence().mapNotNull { it[ProcurementRecordTable.contractAmountEur] })
        )
    }
}

/** Source workbooks identify tranches as batches 8 and 9; user-created records
 * use the application values 1 and 2. Both pairs represent the same A/B cut. */
private fun Int.matchesTrancheFilter(filter: Int?): Boolean = filter == null || when (filter) {
    1 -> this == 1 || this == 8
    2 -> this == 2 || this == 9
    else -> false
}

/**
 * Procurement workbooks use batch IDs 8 and 9, while legacy application rows
 * use 1 and 2.  Filtering at the database boundary avoids reading the whole
 * procurement registry just to discard the other tranche in memory.
 */
private fun procurementBatchIdsForTranche(filter: Int?): List<Int>? = when (filter) {
    null -> null
    1 -> listOf(1, 8)
    2 -> listOf(2, 9)
    else -> emptyList()
}

/**
 * Fetch only the project scope needed by a dashboard request.  The final
 * in-memory predicate preserves the established A/B mapping for legacy data,
 * while the common manager and tranche filters now narrow the database read.
 */
private fun dashboardProjects(
    allowedProjectIds: Set<Long>?,
    trancheNumber: Int?
): List<org.jetbrains.exposed.v1.core.ResultRow> {
    if (allowedProjectIds?.isEmpty() == true) return emptyList()
    val trancheValues = procurementBatchIdsForTranche(trancheNumber)
    if (trancheValues?.isEmpty() == true) return emptyList()

    val rows = when {
        allowedProjectIds != null -> ProjectTable.selectAll()
            .where { ProjectTable.id inList allowedProjectIds.toList() }
            .toList()
        trancheValues != null -> ProjectTable.selectAll()
            .where { ProjectTable.trancheNumber inList trancheValues }
            .toList()
        else -> ProjectTable.selectAll().toList()
    }
    return rows.filter { row ->
        (allowedProjectIds == null || row[ProjectTable.id].value in allowedProjectIds) &&
            row[ProjectTable.trancheNumber].matchesTrancheFilter(trancheNumber)
    }
}

private fun org.jetbrains.exposed.v1.core.ResultRow.frozenAmountCents(currency: String): Long? =
    frozenFinancialCents(this[FinancialRecordTable.amount], this[FinancialRecordTable.currency], currency,
        this[FinancialRecordTable.amountEurCents], this[FinancialRecordTable.eurExchangeRate])

private fun org.jetbrains.exposed.v1.core.ResultRow.amountUahCents(): Long? = frozenAmountCents("UAH")

private fun monthlyPayments(rows: List<org.jetbrains.exposed.v1.core.ResultRow>): List<MonthlyActPayment> =
    dashboardMonthlyPayments(rows.map { row ->
        DashboardPaymentAmount(row[FinancialRecordTable.paymentDate] ?: row[FinancialRecordTable.recordDate],
            row.frozenAmountCents("EUR"), row.amountUahCents())
    })

/** The imported snapshot stays authoritative even when a tranche has no payments. */
private fun monthlySourcePayments(
    transactions: List<PaymentMonitoringWorkbookSource.Transaction>,
    trancheNumber: Int?
): List<MonthlyActPayment> = dashboardMonthlyPayments(transactions.map {
    DashboardPaymentAmount(it.paymentDate, it.amountEur?.let { value -> moneyCents(value) },
        moneyCents(it.amountUah), it.batchId)
}, trancheNumber)

/**
 * Physical completion is shown on both dashboard API payloads. Keep the
 * calculation in one place so the compact overview and the legacy endpoint
 * cannot silently disagree after a monitoring or procurement import.
 */
private fun dashboardSubprojectProgress(
    projects: List<org.jetbrains.exposed.v1.core.ResultRow>,
    financialRecords: List<org.jetbrains.exposed.v1.core.ResultRow>,
    monitoringByProjectId: Map<Long, org.jetbrains.exposed.v1.core.ResultRow>,
    procurementRecords: List<org.jetbrains.exposed.v1.core.ResultRow>
): List<DashboardSubprojectProgress> {
    val projectsById = projects.associateBy { it[ProjectTable.id].value }
    val subprojects = projects.filter { it[ProjectTable.projectType] == "subproject" }
    val subprojectIdByCode = subprojects.mapNotNull { row ->
        row[ProjectTable.siteNumber].orEmpty().trim().takeIf(String::isNotBlank)?.lowercase()
            ?.let { code -> code to row[ProjectTable.id].value }
    }.toMap()
    fun subprojectFor(projectId: Long): Long? {
        var current = projectId
        while (true) {
            val project = projectsById[current] ?: return null
            if (project[ProjectTable.projectType] == "subproject") {
                val siteCode = project[ProjectTable.siteNumber].orEmpty().trim()
                val baseCode = siteCode.substringBefore('#').trim()
                return if (baseCode.equals(siteCode, ignoreCase = true)) current else
                    subprojectIdByCode[baseCode.lowercase()] ?: current
            }
            current = project[ProjectTable.parentProjectId]?.value ?: return null
        }
    }
    val actualBySubproject = financialPaymentTotals(financialRecords.asSequence()
        .filter(::isConstructionWorkAct)
        .mapNotNull { row ->
            subprojectFor(row[FinancialRecordTable.projectId].value)?.let { it to row.amountUahCents() }
        }.toList())
    val signedWorksContracts = procurementRecords.asSequence()
        .filter { isConstructionContractSigned(it[ProcurementRecordTable.purchaseStatus]) && isWorksContract(it) }
        .toList()
    val signedWorksAmountBySubprojectCode = signedWorksContracts
        .groupBy { dashboardSubprojectCode(it[ProcurementRecordTable.subProjectId]) }
        .mapValues { (_, rows) -> dashboardAmountTotal(rows.uniqueContracts().asSequence().map(::worksContractAmount)) }
    val signedWorksAmountBySourceCode = signedWorksContracts
        .groupBy { worksContractSourceCode(it[ProcurementRecordTable.subProjectId], it[ProcurementRecordTable.subProjectLotId]) }
        .mapValues { (_, rows) -> dashboardAmountTotal(rows.uniqueContracts().asSequence().map(::worksContractAmount)) }
    data class MonitoringProgress(var completedAmount: Double = 0.0, var hasReportedProgress: Boolean = false)
    val monitoringProgressBySubproject = mutableMapOf<Long, MonitoringProgress>()
    val invalidProgressSubprojects = mutableSetOf<Long>()
    monitoringByProjectId.forEach { (projectId, detail) ->
        val raw = detail[ProjectMonitoringDetailTable.completedWorkPct]
        val parentId = subprojectFor(projectId) ?: return@forEach
        val completion = monitoringCompletionFraction(raw)
        if (!raw.isNullOrBlank() && completion == null) invalidProgressSubprojects += parentId
        if (completion == null) return@forEach
        val sourceCode = detail[ProjectMonitoringDetailTable.sourceLotId]
            .ifBlank { projectsById[projectId]?.get(ProjectTable.siteNumber).orEmpty() }
            .trim().uppercase()
        val contract = signedWorksAmountBySourceCode[sourceCode]
            ?: projectsById[projectId]?.get(ProjectTable.subprojectContractAmount)?.toDouble()
            ?: 0.0
        if (contract > 0.0) {
            monitoringProgressBySubproject.getOrPut(parentId, ::MonitoringProgress).apply {
                completedAmount += contract * completion
                hasReportedProgress = true
            }
        }
    }
    return subprojects.asSequence()
        .filter { it[ProjectTable.status] == "active" }
        .mapNotNull { row ->
            val id = row[ProjectTable.id].value
            val contract = signedWorksAmountBySubprojectCode[dashboardSubprojectCode(row[ProjectTable.siteNumber])]
                ?.takeIf { it > 0.0 } ?: return@mapNotNull null
            val reportedProgress = monitoringProgressBySubproject[id]
            val completed = physicalWorkCompletedAmount(
                reportedProgress?.takeIf { it.hasReportedProgress }?.completedAmount,
                actualBySubproject[id], actualBySubproject.containsKey(id), id in invalidProgressSubprojects
            )
            DashboardSubprojectProgress(
                row[ProjectTable.uuid], row[ProjectTable.siteNumber].orEmpty(), row[ProjectTable.name],
                monitoringByProjectId[id]?.get(ProjectMonitoringDetailTable.nameEn), row[ProjectTable.region].orEmpty(),
                completed?.let { it * 100.0 / contract } ?: 0.0,
                hasCompleteAmounts = completed != null
            )
        }
        .sortedBy { it.name }
        .toList()
}
data class DashboardData(
    val projectsTotal:Long, val projectsActive:Long, val projectsCompletedThisMonth:Long, val budgetPlanned:Long,
    val amountSpent:Long, val inspectionsTotal:Long, val pendingInspections:Long, val findingsTotal:Long,
    val recentInspections:List<InspectionReport>, val activities:List<ActivityEntry>, val monthlyActPayments:List<MonthlyActPayment>,
    val subprojectFunding: List<DashboardSubprojectFunding>, val subprojectProgress: List<DashboardSubprojectProgress>,
    val procurementStatusCounts: List<DashboardMetric>, val monthlyInspectionCounts: List<DashboardMetric>,
    val monthlyEshsViolations: List<DashboardMetric>, val monthlyEquipmentPayments: List<MonthlyActPayment>,
    val monthlySignedConstructionContracts: List<DashboardMetric>
)

class DashboardService(
    private val auditLogService: AuditLogService,
    private val paymentMonitoringService: PaymentMonitoringService? = null
) {
    /**
     * Data used only by the visual Dashboard.  Keep it independent from the
     * broader administrative Dashboard payload so opening the workspace does
     * not wait for audit history, inspection findings or unused financial cuts.
     */
    fun getOverview(allowedProjectIds: Set<Long>? = null, trancheNumber: Int? = null): DashboardOverviewData {
        val sourcedSnapshot = paymentMonitoringService?.currentIfAvailable()
        val sourcedPayments = sourcedSnapshot?.transactions.orEmpty()
        return transaction {
        val projects = dashboardProjects(allowedProjectIds, trancheNumber)
        val projectIds = projects.map { it[ProjectTable.id].value }.toSet()
        // The overview renders only the five newest reports.  Apply that
        // window in SQL instead of transferring the full report history and
        // sorting it in application memory on every dashboard visit.
        val reports = if (projectIds.isEmpty()) emptyList() else InspectionReportTable.selectAll()
            .where { InspectionReportTable.projectId inList projectIds }
            .orderBy(InspectionReportTable.inspectionDate, SortOrder.DESC)
            .limit(5)
            .toList()
        // An empty project scope is a normal state for a freshly deployed or
        // fully filtered workspace. Do not send an empty IN predicate to the
        // database just to discover that there can be no ledger rows.
        val financialRecords = if (projectIds.isEmpty()) emptyList() else FinancialRecordTable.selectAll()
            .where { FinancialRecordTable.projectId inList projectIds }.toList()
        // Acts represent completed construction work and are used for the
        // subproject-completion chart below. Payments are a separate cash
        // flow used by the monthly disbursement chart.
        val paymentRecords = financialRecords.filter {
            it[FinancialRecordTable.recordType] in setOf("payment", "advance")
        }
        val monthlyActPayments = if (sourcedSnapshot != null) monthlySourcePayments(sourcedPayments, trancheNumber) else monthlyPayments(paymentRecords)
        val projectsById = projects.associateBy { it[ProjectTable.id].value }
        val monitoringByProjectId = if (projectIds.isEmpty()) emptyMap() else ProjectMonitoringDetailTable.selectAll()
            .where { ProjectMonitoringDetailTable.projectId inList projectIds }.associateBy {
                it[ProjectMonitoringDetailTable.projectId].value
            }
        val subprojects = projects.filter { it[ProjectTable.projectType] == "subproject" }
        // The portfolio headline describes the approved programme scope, not
        // the wider screening register.  Screening candidates are retained in
        // OMS for traceability, but only active subprojects belong in funding
        // and national summary indicators.
        val portfolioSubprojects = subprojects.filter { it[ProjectTable.status] == "active" }
        val subprojectIdByCode = subprojects.mapNotNull { row ->
            row[ProjectTable.siteNumber].orEmpty().trim().takeIf(String::isNotBlank)?.lowercase()
                ?.let { code -> code to row[ProjectTable.id].value }
        }.toMap()
        val amountsByProject = if (projectIds.isEmpty()) emptyMap() else ProjectAmountTable.selectAll()
            .where { ProjectAmountTable.projectId inList projectIds }
            .groupBy { it[ProjectAmountTable.projectId].value }
            .mapValues { (_, rows) -> rows.associate { it[ProjectAmountTable.kind] to ProjectAmount(
                it[ProjectAmountTable.amount], it[ProjectAmountTable.currency], it[ProjectAmountTable.convertedAmount],
                it[ProjectAmountTable.uahPerEur], it[ProjectAmountTable.rateDate], it[ProjectAmountTable.conversionEdited]
            ) } }
        fun subprojectFor(projectId: Long): Long? {
            var current = projectId
            while (true) {
                val project = projectsById[current] ?: return null
                if (project[ProjectTable.projectType] == "subproject") {
                    // Some legacy payment imports predate lot-to-part mapping
                    // and point at a temporary "CODE#LotN" subproject. Map
                    // it to CODE when present so Dashboard progress uses the
                    // real region and contract amount instead of a zero stub.
                    val siteCode = project[ProjectTable.siteNumber].orEmpty().trim()
                    val baseCode = siteCode.substringBefore('#').trim()
                    return if (baseCode.equals(siteCode, ignoreCase = true)) current else
                        subprojectIdByCode[baseCode.lowercase()] ?: current
                }
                current = project[ProjectTable.parentProjectId]?.value ?: return null
            }
        }
        val procurementRecords = if (allowedProjectIds == null) {
            procurementBatchIdsForTranche(trancheNumber)?.let { batchIds ->
                if (batchIds.isEmpty()) emptyList() else ProcurementRecordTable.selectAll()
                    .where { ProcurementRecordTable.batchId inList batchIds }.toList()
            } ?: ProcurementRecordTable.selectAll().toList()
        } else emptyList()
        // AT Work Table investment figures are persisted with every imported
        // contract row.  Select one approved value per SP rather than adding
        // W/TS/CSC rows together, which would inflate regional funding.
        val approvedFundingBySubprojectCode = procurementRecords.asSequence()
            .mapNotNull { record ->
                val eur = record[ProcurementRecordTable.estimatedEibEur]?.toDouble()
                val uah = record[ProcurementRecordTable.estimatedEibUah]?.toDouble()
                if (eur == null && uah == null) null else record[ProcurementRecordTable.subProjectId]
                    .substringBefore('#').trim().uppercase() to DashboardApprovedFunding(eur, uah)
            }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, values) -> values.firstOrNull { it.eur != null } ?: values.first() }
        val subprojectFunding = portfolioSubprojects.map { row ->
            val code = row[ProjectTable.siteNumber].orEmpty().substringBefore('#').trim().uppercase()
            row.toFunding(amountsByProject[row[ProjectTable.id].value], approvedFundingBySubprojectCode[code],
                monitoringByProjectId[row[ProjectTable.id].value])
        }
        val portfolioSubprojectsByCode = portfolioSubprojects.associateBy { row ->
            row[ProjectTable.siteNumber].orEmpty().substringBefore('#').trim().uppercase()
        }
        // This chart intentionally uses the same persisted snapshot as
        // Financial Monitoring → UR III payment monitoring. Supporting _W,
        // _TS and _CSC rows are contracts, not distinct subprojects.
        val subprojectPaymentProgress = if (!Deployment.legacy) {
            val paymentsBySubproject = paymentRecords.groupBy { subprojectFor(it[FinancialRecordTable.projectId].value) }
            portfolioSubprojects.map { project ->
                val id = project[ProjectTable.id].value
                val paid = dashboardPaymentTotals(paymentsBySubproject[id].orEmpty().map {
                    it.frozenAmountCents("EUR") to it.amountUahCents()
                }).uahCents?.div(100.0)
                val eligible = amountsByProject[id]?.get("contracted_eib")?.uah?.toDouble()
                DashboardSubprojectPaymentProgress(project[ProjectTable.uuid], project[ProjectTable.siteNumber],
                    project[ProjectTable.region].orEmpty(), eligible, paid, paymentMonitoringPaymentPct(eligible, paid))
            }.sortedBy { it.code }
        } else sourcedSnapshot?.items.orEmpty()
            .asSequence()
            .filter { isPrimaryPaymentMonitoringSubprojectCode(it.code) }
            .mapNotNull { item ->
                val code = item.code.substringBefore('#').substringBefore('$').trim().uppercase()
                val subproject = portfolioSubprojectsByCode[code] ?: return@mapNotNull null
                DashboardSubprojectPaymentProgress(
                    projectUuid = subproject[ProjectTable.uuid],
                    code = code,
                    region = subproject[ProjectTable.region].orEmpty(),
                    eligibleContractValueUah = item.eibInvestmentUah,
                    paidAmountUah = item.paidUah,
                    paymentPct = paymentMonitoringPaymentPct(item.eibInvestmentUah, item.paidUah)
                )
            }
            .sortedBy { it.code }
            .toList()
        val procurementStatusCounts = procurementStatusMetrics(procurementRecords)
        val signedContractsByType = signedContractTypeMetrics(procurementRecords)
        val subprojectProgress = dashboardSubprojectProgress(projects, financialRecords, monitoringByProjectId, procurementRecords)
        val signedContracts = procurementRecords.filter { record ->
            isConstructionContractSigned(record[ProcurementRecordTable.purchaseStatus])
        }
        val servicesPaid = dashboardPaymentTotals(paymentRecords.map {
            it.frozenAmountCents("EUR") to it.amountUahCents()
        })
        // Primary monitoring rows carry approved amounts actually paid.
        // Their factual-share column is an execution ratio, not a multiplier
        // for deriving an EIB contribution from these already-paid amounts.
        val selectedSubprojectCodes = portfolioSubprojects
            .map { it[ProjectTable.siteNumber].substringBefore('#').trim().uppercase() }
            .toSet()
        val eibPaidUnderContractsUah = runCatching {
            val monitoringSnapshot = AppContainer.paymentMonitoringService.currentIfAvailable()
                ?: return@runCatching null
            primaryMonitoringPaidUah(monitoringSnapshot.items, selectedSubprojectCodes)
        }.getOrNull()
        // Both totals use the same AT Work Table baseline as the regional
        // funding chart. Fall back only for legacy records that have not yet
        // been refreshed from the approved procurement source.
        val approvedFundingUah = dashboardAmountTotal(subprojectFunding.asSequence().map { BigDecimal.valueOf(it.amountUah) })
        val approvedFundingEur = dashboardAmountTotal(subprojectFunding.asSequence().map { BigDecimal.valueOf(it.amountEur) })
        val nationalSummary = DashboardNationalSummary(
            subprojectsCount = portfolioSubprojects.size.toLong(),
            regionsCount = portfolioSubprojects.mapNotNull { canonicalUkraineOblast(it[ProjectTable.region]) }.distinct().size.toLong(),
            municipalitiesCount = portfolioSubprojects.mapNotNull { row ->
                monitoringByProjectId[row[ProjectTable.id].value]?.get(ProjectMonitoringDetailTable.municipalityNameUk)
                    ?.trim()?.takeIf(String::isNotBlank)
            }.distinct().size.toLong(),
            settlementsCount = portfolioSubprojects.map { it[ProjectTable.city].orEmpty().trim() }.filter(String::isNotBlank).distinct().size.toLong(),
            approvedFundingUah = approvedFundingUah,
            approvedFundingEur = approvedFundingEur,
            signedContractsCount = signedContracts.uniqueProcurements().size.toLong(),
            signedContractsAmountUah = dashboardAmountTotal(signedContracts.uniqueProcurements().asSequence().map(::signedContractAmount)),
            projectBudgetEur = if (oms.urp3.config.Deployment.legacy) emptyMap() else projects
                .firstOrNull { it[ProjectTable.projectType] == "project" && it[ProjectTable.siteNumber] == "TVET-II" }
                ?.let { amountsByProject[it[ProjectTable.id].value] }.orEmpty()
                .filterKeys { it == "budget" || it.startsWith("plan_") }
                .mapValues { it.value.eur.toDouble() },
            signedContractsAmountEur = dashboardAmountTotal(signedContracts.uniqueProcurements().asSequence().mapNotNull { it[ProcurementRecordTable.contractAmountEur] }),
            // Retain the cached-client wire type; the completeness flag is authoritative.
            servicesPaidEurCents = servicesPaid.eurCents ?: 0L,
            servicesPaidUahCents = servicesPaid.uahCents,
            eibPaidUnderContractsUah = eibPaidUnderContractsUah,
            hasCompleteServicesPaidEurAmounts = servicesPaid.eurCents != null
        )
        fun report(row: org.jetbrains.exposed.v1.core.ResultRow) = InspectionReport(
            row[InspectionReportTable.id].value, UUID.fromString(row[InspectionReportTable.uuid]), row[InspectionReportTable.projectId].value,
            row[InspectionReportTable.reportCode], row[InspectionReportTable.inspectionType], row[InspectionReportTable.inspectionDate],
            row[InspectionReportTable.summary], InspectionReportStatus.valueOf(row[InspectionReportTable.status].uppercase()),
            row[InspectionReportTable.rejectionReason], row[InspectionReportTable.latitude]?.toDouble(), row[InspectionReportTable.longitude]?.toDouble(), row[InspectionReportTable.createdBy].value
        )
        DashboardOverviewData(
            reports.map { row ->
                val inspection = report(row)
                DashboardRecentInspection(
                    inspection,
                    subprojectFor(inspection.projectId)?.let { projectsById[it]?.get(ProjectTable.siteNumber) }
                )
            },
            monthlyActPayments, subprojectFunding, subprojectProgress, subprojectPaymentProgress, procurementStatusCounts, signedContractsByType, nationalSummary,
            if (!oms.urp3.config.Deployment.legacy) portfolioSubprojects.groupBy { it[ProjectTable.region].orEmpty() }.map { (region, group) ->
                val sources = group.map { amountsByProject[it[ProjectTable.id].value].orEmpty() }
                fun cents(key: String) = sources.mapNotNull { it[key]?.eur }.takeIf { it.isNotEmpty() }
                    ?.sumOf { it.movePointRight(2).longValueExact() }
                DashboardRegionalInvestment(region, cents("budget"), null, cents("local_financing"))
            } else dashboardRegionalInvestment(sourcedSnapshot?.items.orEmpty(), projects.filter { it[ProjectTable.projectType] == "subproject" }
                .associate { it[ProjectTable.siteNumber].orEmpty() to it[ProjectTable.region].orEmpty() })
        )
        }
    }

    fun get(allowedProjectIds: Set<Long>? = null, trancheNumber: Int? = null): DashboardData {
        val sourcedSnapshot = paymentMonitoringService?.currentIfAvailable()
        val sourcedPayments = sourcedSnapshot?.transactions.orEmpty()
        return transaction {
        val projects = dashboardProjects(allowedProjectIds, trancheNumber)
        val projectIds = projects.map { it[ProjectTable.id].value }.toSet()
        val reports = if (projectIds.isEmpty()) emptyList() else InspectionReportTable.selectAll()
            .where { InspectionReportTable.projectId inList projectIds }.toList()
        val reportIds = reports.map { it[InspectionReportTable.id].value }.toSet()
        // Read this table once for the scoped dashboard. The former two full
        // scans (acts and payments) were especially wasteful for the admin
        // screen, which also requests activity data.
        val financialRecords = if (projectIds.isEmpty()) emptyList() else FinancialRecordTable.selectAll()
            .where { FinancialRecordTable.projectId inList projectIds }.toList()
        val actRecords = financialRecords.filter(::isConstructionWorkAct)
        val paymentRecords = financialRecords.filter {
            it[FinancialRecordTable.recordType] in setOf("payment", "advance")
        }
        val spent = actRecords.sumOf { it[FinancialRecordTable.amount] }.toDouble()
        val monthlyActPayments = if (sourcedSnapshot != null) monthlySourcePayments(sourcedPayments, trancheNumber) else monthlyPayments(paymentRecords)
        val monitoringByProjectId = if (projectIds.isEmpty()) emptyMap() else ProjectMonitoringDetailTable.selectAll()
            .where { ProjectMonitoringDetailTable.projectId inList projectIds }
            .associateBy { it[ProjectMonitoringDetailTable.projectId].value }
        val subprojects = projects.filter { it[ProjectTable.projectType] == "subproject" }
        val amountsByProject = if (projectIds.isEmpty()) emptyMap() else ProjectAmountTable.selectAll()
            .where { ProjectAmountTable.projectId inList projectIds }
            .groupBy { it[ProjectAmountTable.projectId].value }
            .mapValues { (_, rows) -> rows.associate { it[ProjectAmountTable.kind] to ProjectAmount(
                it[ProjectAmountTable.amount], it[ProjectAmountTable.currency], it[ProjectAmountTable.convertedAmount],
                it[ProjectAmountTable.uahPerEur], it[ProjectAmountTable.rateDate], it[ProjectAmountTable.conversionEdited]
            ) } }
        val subprojectFunding = subprojects.filter { it[ProjectTable.status] == "active" }.map { row ->
            row.toFunding(amountsByProject[row[ProjectTable.id].value], monitoring = monitoringByProjectId[row[ProjectTable.id].value])
        }
        val procurementRecords = if (allowedProjectIds == null) {
            procurementBatchIdsForTranche(trancheNumber)?.let { batchIds ->
                if (batchIds.isEmpty()) emptyList() else ProcurementRecordTable.selectAll()
                    .where { ProcurementRecordTable.batchId inList batchIds }.toList()
            } ?: ProcurementRecordTable.selectAll().toList()
        } else emptyList()
        val subprojectProgress = dashboardSubprojectProgress(projects, financialRecords, monitoringByProjectId, procurementRecords)
        fun month(date: java.time.LocalDate) = date.toString().take(7)
        val monthlyInspectionCounts = reports.groupBy { month(it[InspectionReportTable.inspectionDate]) }
            .map { DashboardMetric(it.key, it.value.size.toLong()) }.sortedBy { it.label }
        val reportMonthById = reports.associate { it[InspectionReportTable.id].value to month(it[InspectionReportTable.inspectionDate]) }
        val findingsRows = if (reportIds.isEmpty()) emptyList() else InspectionFindingTable.selectAll()
            .where { InspectionFindingTable.inspectionReportId inList reportIds }.toList()
        val monthlyEshsViolations = findingsRows
            .filter { finding ->
                val category = finding[InspectionFindingTable.category].lowercase()
                category.contains("hse") || category.contains("eshs") || category.contains("health") || category.contains("safety") || category.contains("environment") || category.contains("social")
            }
            .groupBy { reportMonthById[it[InspectionFindingTable.inspectionReportId].value] }
            .filterKeys { it != null }
            .map { DashboardMetric(it.key!!, it.value.size.toLong()) }.sortedBy { it.label }
        val monthlyEquipmentPayments = monthlyPayments(financialRecords
            .filter { it[FinancialRecordTable.paymentPurpose] == "equipment" && it[FinancialRecordTable.recordType] in setOf("payment", "advance") }
        )
        // Procurement reference rows do not carry a project foreign key. Do not
        // expose their global aggregate to a manager whose dashboard is scoped.
        val procurementStatusCounts = procurementStatusMetrics(procurementRecords)
        val monthlySignedConstructionContracts = procurementRecords
            .filter {
                isConstructionContractSigned(it[ProcurementRecordTable.purchaseStatus]) &&
                    isWorksContract(it)
            }
            .mapNotNull { row -> (row[ProcurementRecordTable.contractDate] ?: row[ProcurementRecordTable.estimatedContractDate])?.let(::month) }
            .groupingBy { it }.eachCount().map { DashboardMetric(it.key, it.value.toLong()) }.sortedBy { it.label }
        val findings = findingsRows.size
        // The admin activity panel filters and sorts locally, so return a useful
        // recent window without introducing a separate request for every user.
        val activities = if (allowedProjectIds == null) auditLogService.recent(limit = 100) else emptyList()
        val currentMonth = LocalDate.now()
        DashboardData(projects.size.toLong(), projects.count { it[ProjectTable.status] == "active" }.toLong(), projects.count { it[ProjectTable.status] == "completed" && it[ProjectTable.endDate]?.let { date -> date.year == currentMonth.year && date.month == currentMonth.month } == true }.toLong(), projects.sumOf { it[ProjectTable.budgetPlanned] }, spent.toLong(), reports.size.toLong(), reports.count { it[InspectionReportTable.status] == "pending_review" }.toLong(), findings.toLong(), reports.sortedByDescending { it[InspectionReportTable.inspectionDate] }.take(5).map { r -> InspectionReport(r[InspectionReportTable.id].value, UUID.fromString(r[InspectionReportTable.uuid]), r[InspectionReportTable.projectId].value, r[InspectionReportTable.reportCode], r[InspectionReportTable.inspectionType], r[InspectionReportTable.inspectionDate], r[InspectionReportTable.summary], InspectionReportStatus.valueOf(r[InspectionReportTable.status].uppercase()), r[InspectionReportTable.rejectionReason], r[InspectionReportTable.latitude]?.toDouble(), r[InspectionReportTable.longitude]?.toDouble(), r[InspectionReportTable.createdBy].value) }, activities, monthlyActPayments, subprojectFunding, subprojectProgress, procurementStatusCounts, monthlyInspectionCounts, monthlyEshsViolations, monthlyEquipmentPayments, monthlySignedConstructionContracts)
        }
    }
}

/** Supporting payment-monitoring rows describe works/TS/CSC components, not standalone SPs. */
internal fun isPrimaryPaymentMonitoringSubprojectCode(code: String): Boolean =
    code.paymentMonitoringContractType() == null

private data class DashboardApprovedFunding(val eur: Double?, val uah: Double?)

private fun org.jetbrains.exposed.v1.core.ResultRow.toFunding(
    amounts: Map<String, ProjectAmount>?,
    approvedFunding: DashboardApprovedFunding? = null,
    monitoring: org.jetbrains.exposed.v1.core.ResultRow? = null
): DashboardSubprojectFunding {
    // A subproject without a signed procurement row still has approved funding
    // in its monitoring/allocation snapshot. Never substitute its works
    // contract (or the locally co-financed total cost) for that EIB baseline.
    val amount = amounts?.get("budget")
    val legacyUah = this[ProjectTable.budgetPlanned]
    val fallbackUah = amount?.uah?.toDouble() ?: legacyUah.toDouble()
    val uah = approvedFunding?.uah?.takeIf(Double::isFinite)
        ?: monitoringApprovedEibUah(monitoring?.get(ProjectMonitoringDetailTable.registryJson))
        ?: fallbackUah
    // Regional funding is one comparison.  Individual records can retain
    // their own frozen conversion dates, while legacy imports have no EUR
    // conversion at all.  For this aggregate we therefore use the canonical
    // UAH total and one programme presentation rate; a currency toggle can
    // change labels, but never a region's relative share or colour.
    val eur = if (!oms.urp3.config.Deployment.legacy) amount?.eur?.toDouble() ?: 0.0 else approvedFunding?.eur?.takeIf(Double::isFinite)
        ?: uah.toBigDecimal().divide(DASHBOARD_UAH_PER_EUR, 2, RoundingMode.HALF_UP).toDouble()
    return DashboardSubprojectFunding(
        this[ProjectTable.uuid], this[ProjectTable.name], this[ProjectTable.region].orEmpty(), uah, eur
    )
}

private val DASHBOARD_UAH_PER_EUR = BigDecimal("48.00")

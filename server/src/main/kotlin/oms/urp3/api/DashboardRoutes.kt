package oms.urp3.api

import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.request.*
import oms.urp3.config.AppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import oms.urp3.dto.DashboardResponse
import oms.urp3.dto.DashboardOverviewResponse
import oms.urp3.dto.ActivityResponse
import oms.urp3.dto.toResponse
import oms.urp3.dto.MonthlyActPaymentResponse
import oms.urp3.dto.SubprojectFundingResponse
import oms.urp3.dto.SubprojectProgressResponse
import oms.urp3.dto.SubprojectPaymentProgressResponse
import oms.urp3.dto.DashboardMetricResponse
import oms.urp3.dto.DashboardContractTypeMetricResponse
import oms.urp3.dto.DashboardNationalSummaryResponse
import java.time.ZoneOffset

fun Route.dashboardRoutes() {
    get("/api/v1/dashboard/export-pdf") {
        call.requireRole("ADMIN", "PROJECT_MANAGER", "INSPECTOR", "VIEWER", "GUEST") ?: return@get
        val rawTranche = call.request.queryParameters["tranche"]
        val tranche = rawTranche?.toIntOrNull()
        if (rawTranche != null && (tranche == null || tranche !in 1..2)) {
            call.respond(io.ktor.http.HttpStatusCode.BadRequest); return@get
        }
        val en = call.request.queryParameters["lang"] == "en"
        fun label(uk: String, eng: String) = if (en) eng else uk
        fun amount(value: Long?) = value?.let { java.math.BigDecimal.valueOf(it, 2).toPlainString() } ?: "—"
        val bytes = withContext(Dispatchers.IO) {
            val data = AppContainer.dashboardService.getOverview(null, tranche)
            val summary = data.nationalSummary
            val legacy = oms.urp3.config.Deployment.legacy
            fun moneyLabel(uk: String, eng: String) = label(uk, eng).let { if (legacy) it else it.replace("грн", "EUR").replace("UAH", "EUR") }
            val sections = listOfNotNull(
                oms.urp3.service.DashboardPdfExportService.Section(label("Головна панель", "Dashboard"), listOf(label("Показник", "Indicator"), label("Значення", "Value")), listOfNotNull(
                    summary.projectBudgetEur["budget"]?.let {
                        listOf(label("Загальний бюджет проєкту, EUR", "Total project budget, EUR"), java.math.BigDecimal.valueOf(it).setScale(2).toPlainString())
                    },
                    listOf(label("Субпроєкти", "Subprojects"), summary.subprojectsCount.toString()),
                    listOf(label("Області", "Oblasts"), summary.regionsCount.toString()),
                    listOf(label("Громади", "Communities"), summary.municipalitiesCount.toString()),
                    listOf(label("Населені пункти", "Settlements"), summary.settlementsCount.toString()),
                    listOf(if (legacy) moneyLabel("Затверджене фінансування, грн", "Approved financing, UAH") else label("Бюджети субпроєктів, EUR", "Subproject budgets, EUR"), (if (legacy) summary.approvedFundingUah else summary.approvedFundingEur).toString()),
                    listOf(label("Підписані контракти", "Signed contracts"), summary.signedContractsCount.toString()),
                    listOf(moneyLabel("Загальна вартість підписаних контрактів, грн", "Total signed contract value, UAH"), (if (legacy) summary.signedContractsAmountUah else summary.signedContractsAmountEur).toString()),
                    listOf(moneyLabel("Накопичено сплачено за послуги, грн", "Cumulative service payments, UAH"), amount(if (legacy) summary.servicesPaidUahCents else summary.servicesPaidEurCents.takeIf { summary.hasCompleteServicesPaidEurAmounts }))
                )),
                oms.urp3.service.DashboardPdfExportService.Section(label("Структура фінансування за областями", "Financing structure by oblast"),
                    listOfNotNull(label("Область", "Oblast"), moneyLabel("Загальна вартість, грн", "Total cost, UAH"), if (legacy) label("Без місцевого співфінансування, грн", "Excluding local co-financing, UAH") else null, moneyLabel("Місцеве співфінансування, грн", "Local co-financing, UAH")),
                    data.regionalInvestment.map { row -> listOfNotNull(if (en) oms.urp3.ukraineRegionNames.firstOrNull { it.ukrainianName == row.region }?.englishName ?: row.region else row.region,
                        amount(row.total), if (legacy) amount(row.eib) else null, amount(row.local)) }),
                oms.urp3.service.DashboardPdfExportService.Section(label("Виконання субпроєктів", "Subproject completion"), listOf(label("Код субпроєкту", "Subproject code"), "%"),
                    data.subprojectProgress.map { listOf(it.code, if (it.hasCompleteAmounts) it.completionPct.toString() else "—") }),
                if (legacy) oms.urp3.service.DashboardPdfExportService.Section(label("Сплачені кошти за договорами (частка ЄІБ)", "Contract payments (EIB share)"),
                    listOf(label("Код субпроєкту", "Subproject code"), label("Сплачено, грн", "Paid, UAH"), label("Вартість без місцевого співфінансування, грн", "Eligible cost, UAH"), "%"),
                    data.subprojectPaymentProgress.map { listOf(it.code, it.paidAmountUah?.toString() ?: "—", it.eligibleContractValueUah?.toString() ?: "—", it.paymentPct?.toString() ?: "—") }) else null,
                oms.urp3.service.DashboardPdfExportService.Section(label("Статус закупівель", "Procurement status"), listOf(label("Статус", "Status"), label("Кількість", "Count")),
                    data.procurementStatusCounts.map { listOf(if (en) it.label.substringAfter('/').trim() else it.label.substringBefore('/').trim(), it.value.toString()) }),
                oms.urp3.service.DashboardPdfExportService.Section(label("Щомісячні виплати", "Monthly payments"), listOf(label("Місяць", "Month"), "UAH", "EUR"),
                    data.monthlyActPayments.map { listOf(it.month, amount(it.amountUahCents), if (it.hasCompleteEurAmounts) amount(it.amountEurCents) else "—") }),
                oms.urp3.service.DashboardPdfExportService.Section(label("Підписані контракти за типом", "Signed contracts by type"), listOf(label("Тип", "Type"), label("Кількість", "Count"), if (legacy) "UAH" else "EUR"),
                    data.signedContractsByType.map { metric ->
                        val usifType = if (oms.urp3.config.Deployment.legacy) null else oms.urp3.StandaloneContractType.entries.find { it.key == metric.type }
                        listOf(usifType?.label(en) ?: label(when(metric.type) { "works" -> "Роботи"; "technical_supervision" -> "Технічний нагляд"; "engineer_consultant" -> "Інженер-консультант"; else -> metric.type }, metric.type.replace('_', ' ')), metric.contractsCount.toString(), (if (legacy) metric.contractAmountUah else metric.contractAmountEur).toString()) })
            )
            oms.urp3.service.DashboardPdfExportService().export(en, tranche, sections)
        }
        call.response.header(io.ktor.http.HttpHeaders.ContentDisposition, "attachment; filename=oms-dashboard.pdf")
        call.respondBytes(bytes, io.ktor.http.ContentType.Application.Pdf)
    }
    get("/api/v1/dashboard/overview") {
        val session = call.requireRole("ADMIN", "PROJECT_MANAGER", "INSPECTOR", "VIEWER", "GUEST") ?: return@get
        val trancheNumber = call.request.queryParameters["tranche"]?.toIntOrNull()?.takeIf { it in 1..2 }
        // Dashboard aggregation opens several database registries.  Keep that
        // synchronous JDBC work off Ktor's request dispatcher so a slow
        // overview never stalls login, navigation, or lightweight API calls.
        val overview = withContext(Dispatchers.IO) {
            AppContainer.dashboardService.getOverview(null, trancheNumber)
        }
        call.respond(
            DashboardOverviewResponse(
                recentInspections = overview.recentInspections.map { it.report.toResponse(it.subprojectCode) },
                monthlyActPayments = overview.monthlyActPayments.map { MonthlyActPaymentResponse(it.month, it.amountEurCents, it.amountUahCents, it.hasCompleteEurAmounts) },
                subprojectFunding = overview.subprojectFunding.map { SubprojectFundingResponse(it.projectUuid, it.name, it.region, it.amountUah, it.amountEur) },
                subprojectProgress = overview.subprojectProgress.map { SubprojectProgressResponse(it.projectUuid, it.code, it.name, it.nameEn, it.region, it.completionPct, it.hasCompleteAmounts) },
                subprojectPaymentProgress = overview.subprojectPaymentProgress.map {
                    SubprojectPaymentProgressResponse(
                        it.projectUuid, it.code, it.region, it.eligibleContractValueUah, it.paidAmountUah, it.paymentPct
                    )
                },
                procurementStatusCounts = overview.procurementStatusCounts.map { DashboardMetricResponse(it.label, it.value, it.subprojectCodes) },
                regionalInvestment = overview.regionalInvestment.map { oms.urp3.dto.DashboardRegionalInvestmentResponse(it.region, it.total, it.eib, it.local) },
                signedContractsByType = overview.signedContractsByType.map {
                    DashboardContractTypeMetricResponse(it.type, it.contractsCount, it.contractAmountUah, it.contractAmountEur)
                },
                nationalSummary = DashboardNationalSummaryResponse(
                    overview.nationalSummary.subprojectsCount,
                    overview.nationalSummary.regionsCount,
                    overview.nationalSummary.municipalitiesCount,
                    overview.nationalSummary.settlementsCount,
                    overview.nationalSummary.approvedFundingUah,
                    overview.nationalSummary.approvedFundingEur,
                    overview.nationalSummary.signedContractsCount,
                    overview.nationalSummary.signedContractsAmountUah,
                    overview.nationalSummary.servicesPaidEurCents,
                    overview.nationalSummary.servicesPaidUahCents,
                    overview.nationalSummary.eibPaidUnderContractsUah,
                    overview.nationalSummary.hasCompleteServicesPaidEurAmounts,
                    overview.nationalSummary.signedContractsAmountEur,
                    overview.nationalSummary.projectBudgetEur
                )
            )
        )
    }

    get("/api/v1/dashboard") {
        val session = call.requireRole("ADMIN", "PROJECT_MANAGER", "INSPECTOR", "VIEWER") ?: return@get
        val trancheNumber = call.request.queryParameters["tranche"]?.toIntOrNull()?.takeIf { it in 1..2 }
        val d = withContext(Dispatchers.IO) {
            AppContainer.dashboardService.get(null, trancheNumber)
        }
        val activities = if (session.roleCode.equals("ADMIN", ignoreCase = true)) {
            d.activities.map {
                ActivityResponse(
                    it.action,
                    it.entityType,
                    it.entityId,
                    it.userLogin,
                    it.createdAt.atOffset(ZoneOffset.UTC).toString()
                )
            }
        } else emptyList()
            call.respond(DashboardResponse(d.projectsTotal, d.projectsActive, d.projectsCompletedThisMonth, d.budgetPlanned, d.amountSpent, d.inspectionsTotal, d.pendingInspections, d.findingsTotal, d.recentInspections.map { it.toResponse() }, activities, d.monthlyActPayments.map { MonthlyActPaymentResponse(it.month, it.amountEurCents, it.amountUahCents, it.hasCompleteEurAmounts) }, d.subprojectFunding.map { SubprojectFundingResponse(it.projectUuid, it.name, it.region, it.amountUah, it.amountEur) }, d.subprojectProgress.map { SubprojectProgressResponse(it.projectUuid, it.code, it.name, it.nameEn, it.region, it.completionPct, it.hasCompleteAmounts) }, d.procurementStatusCounts.map { DashboardMetricResponse(it.label, it.value, it.subprojectCodes) }, d.monthlyInspectionCounts.map { DashboardMetricResponse(it.label, it.value) }, d.monthlyEshsViolations.map { DashboardMetricResponse(it.label, it.value) }, d.monthlyEquipmentPayments.map { MonthlyActPaymentResponse(it.month, it.amountEurCents, it.amountUahCents, it.hasCompleteEurAmounts) }, d.monthlySignedConstructionContracts.map { DashboardMetricResponse(it.label, it.value) }))
    }
}

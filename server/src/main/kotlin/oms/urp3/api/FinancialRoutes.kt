package oms.urp3.api

import oms.urp3.config.Deployment
import io.ktor.http.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.http.content.*
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.readByteArray
import oms.urp3.config.AppContainer
import oms.urp3.dto.*
import oms.urp3.domain.FinancialRecordType
import oms.urp3.domain.ProjectType
import oms.urp3.service.FinancialTablePdfExportService
import oms.urp3.service.PaymentMonitoringPdfExportService
import oms.urp3.service.GoogleDriveOAuth
import oms.urp3.service.paymentMonitoringContractType
import oms.urp3.service.isPrimaryPaymentMonitoringSubprojectCode
import kotlinx.serialization.Serializable

@Serializable
private data class PaymentMonitoringGoogleRefreshRequest(val ticket: String, val selectedFileId: String? = null)

fun Route.financialRoutes() {
    val financialTablePdfExportService = FinancialTablePdfExportService()
    val paymentMonitoringPdfExportService = PaymentMonitoringPdfExportService()
    get("/api/v1/financials/payment-monitoring") {
        call.requireRole("ADMIN", "PROJECT_MANAGER") ?: return@get
        try {
            val snapshot = withContext(Dispatchers.IO) { AppContainer.paymentMonitoringService.current() }
            // The approved dashboard uses the primary (non _W/_TS/_CSC)
            // rows for E4.  Those rows are cumulative by subproject, while
            // component rows are separate contracts and must not be added to
            // the total a second time.
            val totalPaid = snapshot.dashboardAmountPaidTotalUah
                ?.takeIf(Double::isFinite)
                ?: snapshot.items.asSequence()
                .filter { isPrimaryPaymentMonitoringSubprojectCode(it.code) }
                .mapNotNull { it.paidUah?.takeIf { value -> value.isFinite() } }
                .sum()
                .takeIf { it > 0.0 }
            fun paidFor(type: String): Double = snapshot.transactions.asSequence()
                .filter { it.code.paymentMonitoringContractType() == type }
                .map { it.amountUah }
                .filter { value -> value.isFinite() }
                .sum()
            call.respond(
                PaymentMonitoringResponse(
                    refreshedAt = snapshot.refreshedAt,
                    items = snapshot.items.map { item ->
                        PaymentMonitoringItemResponse(
                            code = item.code,
                            totalInvestmentUah = item.totalInvestmentUah,
                            eibInvestmentUah = item.eibInvestmentUah,
                            localCoFinancingUah = item.localCoFinancingUah,
                            paidAndInProgressUah = item.paidAndInProgressUah,
                            paidUah = item.paidUah,
                            remainingUah = item.remainingUah,
                            plannedEibSharePct = item.plannedEibSharePct,
                            factualEibSharePct = item.factualEibSharePct,
                            eibShareCompliance = item.eibShareCompliance
                        )
                    },
                    transactions = snapshot.transactions.map { transaction ->
                        PaymentMonitoringTransactionResponse(
                            sourceReference = transaction.sourceReference,
                            code = transaction.code,
                            batchId = transaction.batchId,
                            paymentDate = transaction.paymentDate.toString(),
                            amountUah = transaction.amountUah,
                            amountEur = transaction.amountEur
                        )
                    },
                    summary = PaymentMonitoringSummaryResponse(
                        amountPaidTotalUah = totalPaid,
                        constructionWorksPaidUah = paidFor("W"),
                        technicalSupervisionPaidUah = paidFor("TS"),
                        engineerConsultantPaidUah = paidFor("CSC")
                    )
                )
            )
        } catch (error: IllegalArgumentException) {
            call.respond(HttpStatusCode.ServiceUnavailable, mapOf("error" to error.message.orEmpty()))
        }
    }

    get("/api/v1/financials/payment-monitoring/export-pdf") {
        call.requireRole("ADMIN", "PROJECT_MANAGER") ?: return@get
        val query = try {
            oms.urp3.service.paymentMonitoringExportQuery(
                call.request.queryParameters["code"], call.request.queryParameters["sort"], call.request.queryParameters["ascending"],
                call.request.queryParameters["codes"], call.request.queryParameters["month"],
                call.request.queryParameters["year"], call.request.queryParameters["purpose"])
        } catch (failure: IllegalArgumentException) {
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("VALIDATION_ERROR", failure.message ?: "Invalid export selection."))
            return@get
        }
        val language = when (call.request.queryParameters["lang"]?.lowercase()) {
            "en" -> PaymentMonitoringPdfExportService.Language.EN
            else -> PaymentMonitoringPdfExportService.Language.UK
        }
        val snapshot = try {
            withContext(Dispatchers.IO) { AppContainer.paymentMonitoringService.current() }
        } catch (error: IllegalArgumentException) {
            call.respond(HttpStatusCode.ServiceUnavailable, mapOf("error" to error.message.orEmpty()))
            return@get
        }
        val pdf = withContext(Dispatchers.IO) {
            paymentMonitoringPdfExportService.export(
                oms.urp3.service.selectPaymentMonitoringExportItems(snapshot.items, query), language, query.code,
                transactions = oms.urp3.service.selectPaymentMonitoringExportTransactions(snapshot.transactions, query),
                paymentFilterSummary = listOfNotNull(query.month, query.year?.toString(), query.purpose?.let {
                    val uk = language == PaymentMonitoringPdfExportService.Language.UK
                    when (it) {
                        "works" -> if (uk) "Будівельні роботи" else "Construction works"
                        "technical_supervision" -> if (uk) "Технічний нагляд" else "Technical supervision"
                        "engineer_consultant" -> if (uk) "Інженер-консультант" else "Engineer-consultant"
                        else -> if (uk) "Обладнання" else "Equipment"
                    }
                }).joinToString(" · ")
            )
        }
        call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=oms-payment-monitoring.pdf")
        call.respondBytes(pdf, ContentType.Application.Pdf)
    }

    post("/api/v1/financials/payment-monitoring/refresh") {
        call.requireRole("ADMIN") ?: return@post
        if (!Deployment.legacy) return@post call.respond(HttpStatusCode.ServiceUnavailable,
            ErrorResponse("SOURCE_DISABLED", "Online source is disabled. Upload a workbook instead."))
        call.respondPaymentMonitoringRefresh(HttpStatusCode.Accepted) {
            AppContainer.paymentMonitoringService.startApprovedSourceRefresh().toResponse()
        }
    }

    post("/api/v1/financials/payment-monitoring/refresh/google") {
        val user = call.requireRole("ADMIN") ?: return@post
        if (!Deployment.legacy) return@post call.respond(HttpStatusCode.ServiceUnavailable,
            ErrorResponse("SOURCE_DISABLED", "Online source is disabled. Upload a workbook instead."))
        val request = call.receive<PaymentMonitoringGoogleRefreshRequest>()
        call.respondPaymentMonitoringRefresh(HttpStatusCode.Accepted) {
            require(call.request.headers["Origin"] == GoogleDriveOAuth.origin) { "Start the update on the OMS website." }
            val token = GoogleDriveOAuth.consume(user.userId, call.request.cookies[googleBrowserCookie].orEmpty(), request.ticket,
                oms.urp3.service.GoogleDriveImportTarget.PAYMENTS, request.selectedFileId)
            AppContainer.paymentMonitoringService.startGoogleSourceRefresh(token).toResponse()
        }
    }

    post("/api/v1/financials/payment-monitoring/refresh/upload") {
        call.requireRole("ADMIN") ?: return@post
        var workbook: ByteArray? = null
        try {
            call.receiveMultipart().forEachPart { part ->
                if (part is PartData.FileItem && part.name == "file") {
                    val fileName = part.originalFileName.orEmpty()
                    require(fileName.endsWith(".xlsx", true) || fileName.endsWith(".xls", true)) {
                        "Select an XLS or XLSX payment monitoring workbook."
                    }
                    val bytes = part.provider().readRemaining(20_000_001).readByteArray()
                    require(bytes.size <= 20_000_000) { "The payment monitoring workbook must not exceed 20 MB." }
                    workbook = bytes
                }
                part.dispose()
            }
            call.respondPaymentMonitoringRefresh(HttpStatusCode.Accepted) {
                AppContainer.paymentMonitoringService.startWorkbookRefresh(
                    workbook ?: throw IllegalArgumentException("Multipart field 'file' is required.")
                ).toResponse()
            }
        } catch (error: IllegalArgumentException) {
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("VALIDATION_ERROR", error.message ?: "Invalid payment monitoring workbook."))
        }
    }

    get("/api/v1/financials/payment-monitoring/refresh/{id}") {
        call.requireRole("ADMIN") ?: return@get
        val id = call.parameters["id"] ?: return@get call.respond(HttpStatusCode.BadRequest, ErrorResponse("VALIDATION_ERROR", "Refresh ID is required."))
        val status = AppContainer.paymentMonitoringService.getRefresh(id)
            ?: return@get call.respond(HttpStatusCode.NotFound, ErrorResponse("NOT_FOUND", "Payment-monitoring refresh not found."))
        call.respond(status.toResponse())
    }

    post("/api/v1/financials/payment-monitoring/refresh/{id}/cancel") {
        call.requireRole("ADMIN") ?: return@post
        val id = call.parameters["id"] ?: return@post call.respond(HttpStatusCode.BadRequest, ErrorResponse("VALIDATION_ERROR", "Refresh ID is required."))
        val status = AppContainer.paymentMonitoringService.cancelRefresh(id)
            ?: return@post call.respond(HttpStatusCode.NotFound, ErrorResponse("NOT_FOUND", "Payment-monitoring refresh not found."))
        call.respond(status.toResponse())
    }

    post("/api/v1/financials/payment-monitoring/import") {
        val session = call.requireRole("ADMIN") ?: return@post
        var workbook: ByteArray? = null
        try {
            call.receiveMultipart().forEachPart { part ->
                if (part is PartData.FileItem && part.name == "file") {
                    val fileName = part.originalFileName.orEmpty()
                    require(fileName.endsWith(".xlsx", true) || fileName.endsWith(".xls", true)) {
                        "Select an XLS or XLSX payment monitoring workbook."
                    }
                    val bytes = part.provider().readRemaining(20_000_001).readByteArray()
                    require(bytes.size <= 20_000_000) { "The payment monitoring workbook must not exceed 20 MB." }
                    workbook = bytes
                }
                part.dispose()
            }
            val snapshot = withContext(Dispatchers.IO) {
                AppContainer.paymentMonitoringService.importWorkbook(
                    workbook ?: throw IllegalArgumentException("Multipart field 'file' is required.")
                )
            }
            AppContainer.auditLogService.record(session.userId, "payment_monitoring_imported", "payment_monitoring", 0L)
            call.respond(PaymentMonitoringImportResponse(snapshot.items.size, snapshot.refreshedAt))
        } catch (error: IllegalArgumentException) {
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("VALIDATION_ERROR", error.message ?: "Invalid payment monitoring workbook."))
        }
    }

    get("/api/v1/financials/progress") {
        call.requireRole("ADMIN", "PROJECT_MANAGER") ?: return@get
        val requestedRegion = call.request.queryParameters["region"]
            ?.trim()
            ?.replace(Regex("\\s+(область|oblast|region)$", RegexOption.IGNORE_CASE), "")
            ?.takeIf(String::isNotBlank)
            ?.let(::canonicalFinancialRegion)
        val requestedTranche = call.request.queryParameters["tranche"]?.toIntOrNull()
        val requestedSubprojectUuid = call.request.queryParameters["subprojectUuid"]
            ?.trim()
            ?.takeIf(String::isNotBlank)
        val requestedYear = call.request.queryParameters["year"]?.toIntOrNull()
            ?.takeIf { it in 2000..2100 }
        // Region/sector progress reads both the hierarchy and the complete
        // ledger.  It is an aggregate, not a latency-sensitive mutation, so
        // keep its synchronous repository work off the request dispatcher.
        val response = withContext(Dispatchers.IO) {
        val projects = AppContainer.projectService.getAllProjects()
        val byId = projects.associateBy { it.id }
        val subprojects = projects.filter { project ->
            project.projectType == ProjectType.SUBPROJECT &&
                (requestedRegion == null || canonicalFinancialRegion(project.region.orEmpty())
                    .equals(requestedRegion, ignoreCase = true)) &&
                (requestedTranche == null || project.trancheNumber.matchesFinancialTranche(requestedTranche)) &&
                (requestedSubprojectUuid == null || project.uuid.toString() == requestedSubprojectUuid)
        }
        // Legacy lot records may use CODE#LotN while payments belong to the
        // base subproject. Build this lookup once: resolving each payment by
        // repeatedly scanning all subprojects becomes expensive as both the
        // financial registry and the subproject register grow.
        val subprojectByBaseCode = linkedMapOf<String, oms.urp3.domain.Project>()
        subprojects.forEach { subproject ->
            subprojectByBaseCode.putIfAbsent(
                subproject.siteNumber.substringBefore('#').trim().uppercase(),
                subproject
            )
        }
        fun parentSubproject(projectId: Long): oms.urp3.domain.Project? {
            var current = byId[projectId] ?: return null
            while (current.projectType != ProjectType.SUBPROJECT) {
                current = current.parentProjectId?.let(byId::get) ?: return null
            }
            // Early payment imports could create a temporary subproject with
            // a lot code (for example KH08_11#Lot1) before the real part was
            // available. Attribute that legacy row to its base subproject so
            // its region, sector and approved/contract amount are retained.
            val baseCode = current.siteNumber.substringBefore('#').trim()
            return if (baseCode.equals(current.siteNumber.trim(), ignoreCase = true)) current else
                subprojectByBaseCode[baseCode.uppercase()] ?: current
        }
        val selectedSubprojectIds = subprojects.map { it.id }.toSet()
        val partIdsBySubproject = projects.asSequence()
            .filter { it.projectType == ProjectType.SUBPROJECT_PART }
            .mapNotNull { part ->
                parentSubproject(part.id)?.id?.takeIf { it in selectedSubprojectIds }
                    ?.let { it to part.id }
            }.groupBy({ it.first }, { it.second })
        // Import details own both the classification and Works-only amounts.
        // Include parts: a synthetic parent may have no source detail at all.
        val monitoringByProjectId = AppContainer.projectService.monitoringDetailsByProjectIds(
            (selectedSubprojectIds + partIdsBySubproject.values.flatten()).toList()
        )
        fun readSourceWorksAmount(projectId: Long): Double? = monitoringByProjectId[projectId]?.registryValues
            ?.get("constructionAmount")?.let { oms.urp3.service.monitoringSourceAmount(it) }
        // Financial execution is cash disbursed for construction works against
        // the construction-contract/approved-work budget.  ACT records are
        // evidence of delivery rather than a payment, and TS/CSC/equipment
        // payments have different financing bases.  Mixing either of them
        // into this numerator previously made sector progress exceed 100%.
        val sourceTransactions = AppContainer.paymentMonitoringService.currentIfAvailable()?.transactions
        val standalone = !oms.urp3.config.Deployment.legacy
        val ledger by lazy { AppContainer.financialRecordService.getAll() }
        val euroPayments = if (standalone) oms.urp3.service.financialPaymentTotals(
            ledger.filter { it.recordType in setOf(FinancialRecordType.PAYMENT, FinancialRecordType.ADVANCE) &&
                it.paymentPurpose.equals("works", true) && (requestedYear == null || (it.paymentDate ?: it.recordDate).year == requestedYear)
            }.mapNotNull { record ->
                parentSubproject(record.projectId)?.id?.let { it to oms.urp3.service.financialDisplayCents(record, "EUR") }
            }
        ) else emptyMap()
        val disbursedBySubprojectId = oms.urp3.service.financialProgressPayments(
            sourceTransactions, subprojectByBaseCode.mapValues { it.value.id }, requestedYear
        ) {
            oms.urp3.service.financialPaymentTotals(ledger
                .asSequence()
                .filter { it.recordType == FinancialRecordType.PAYMENT || it.recordType == FinancialRecordType.ADVANCE }
                .filter { it.paymentPurpose.equals("works", ignoreCase = true) }
                .filter { requestedYear == null || (it.paymentDate ?: it.recordDate).year == requestedYear }
                .mapNotNull { record ->
                    val subproject = parentSubproject(record.projectId) ?: return@mapNotNull null
                    subproject.id to oms.urp3.service.financialDisplayCents(record, "UAH")
                }
                .toList())
        }
        fun aggregate(label: (oms.urp3.domain.Project) -> String, canonical: (String) -> String): List<FinancialProgressItemResponse> {
            val rows = linkedMapOf<String, MutableList<oms.urp3.service.FinancialProgressContribution>>()
            val euroRows = linkedMapOf<String, MutableList<oms.urp3.service.FinancialProgressContribution>>()
            subprojects.forEach { subproject ->
                val key = canonical(label(subproject).trim().ifBlank { "Unspecified" })
                // A source may explicitly store a zero/blank construction
                // contract while payments have already been imported.  Zero
                // must not become the denominator in that case: use the
                // approved subproject funding as the documented fallback.
                val sourceWorksAmount = oms.urp3.service.financialProgressSourceWorks(
                    readSourceWorksAmount(subproject.id),
                    partIdsBySubproject[subproject.id].orEmpty().map(::readSourceWorksAmount)
                )
                if (standalone) {
                    val base = listOf("construction", "plan_works", "budget").firstNotNullOfOrNull {
                        subproject.amounts[it]?.eur?.toDouble()?.takeIf { value -> value > 0 }
                    } ?: 0.0
                    euroRows.getOrPut(key) { mutableListOf() } += oms.urp3.service.FinancialProgressContribution(
                        base, euroPayments.getOrElse(subproject.id) { 0.0 })
                }
                val executionBase = financialProgressBase(sourceWorksAmount,
                    subproject.subprojectContractAmount?.toDouble(), subproject.budgetPlanned.toDouble())
                val paid = if (disbursedBySubprojectId.containsKey(subproject.id)) disbursedBySubprojectId[subproject.id] else 0.0
                rows.getOrPut(key) { mutableListOf() } += oms.urp3.service.FinancialProgressContribution(executionBase, paid)
            }
            return rows.map { (label, contributions) ->
                val totals = oms.urp3.service.financialProgressGroupTotal(contributions)
                val euros = euroRows[label]?.let { oms.urp3.service.financialProgressGroupTotal(it) }
                FinancialProgressItemResponse(
                    label = label,
                    contractAmountEur = euros?.contractUah,
                    completedAmountEur = euros?.paidUah,
                    contractAmountUah = totals.contractUah,
                    completedAmountUah = totals.paidUah ?: 0.0,
                    completionPct = (euros ?: totals).let { group -> group.paidUah?.let { financialProgressPercentage(it, group.contractUah) } ?: 0.0 },
                    hasCompleteAmounts = (euros ?: totals).paidUah != null
                )
            }.sortedBy { it.label }
        }
        FinancialProgressResponse(
                byRegion = aggregate({ it.region.orEmpty() }, ::canonicalFinancialRegion),
                byConstructionType = aggregate({ project ->
                    monitoringByProjectId[project.id]?.registryValues?.get("constructionType")
                        .orEmpty().ifBlank { project.constructionType.orEmpty() }
                }, ::canonicalFinancialConstructionType),
                bySector = aggregate({ project ->
                    monitoringByProjectId[project.id]?.priorityAreaSource
                        .orEmpty().ifBlank { project.sector.orEmpty() }
                }, ::canonicalFinancialSector)
        )
        }
        call.respond(response)
    }

    get("/api/v1/financials") {
        call.requireRole("ADMIN", "PROJECT_MANAGER") ?: return@get
        val response = withContext(Dispatchers.IO) {
            val records = AppContainer.financialRecordService.getAll()
            // An empty registry needs no project lookup.  This is common in a
            // new deployment and avoids loading the full project tree just to
            // return an empty result.
            if (records.isEmpty()) {
                emptyList<FinancialRecordListItemResponse>()
            } else {
                val accessibleProjects = AppContainer.projectService.getAllProjects()
                val projectUuidsById = accessibleProjects.associate { it.id to it.uuid.toString() }
                records.mapNotNull { record ->
                    projectUuidsById[record.projectId]?.let { projectUuid ->
                        FinancialRecordListItemResponse(projectUuid, record.toResponse())
                    }
                }
            }
        }
        call.respond(response)
    }

    /**
     * Builds the complete current registry view server-side. The browser sends
     * only its filter/sort state, never a pagination page or an unbounded list
     * of UUIDs, so a PDF remains complete even for large financial registers.
     */
    get("/api/v1/financials/export-table-pdf") {
        call.requireRole("ADMIN", "PROJECT_MANAGER") ?: return@get
        val language = if (call.request.queryParameters["lang"].equals("en", ignoreCase = true)) {
            FinancialTablePdfExportService.Language.EN
        } else FinancialTablePdfExportService.Language.UK
        val currency = call.request.queryParameters["currency"]?.uppercase().takeIf { it in setOf("EUR", "UAH") } ?: "EUR"
        val reference = oms.urp3.financialReferenceKey(call.request.queryParameters["reference"].orEmpty().take(500))
        val recordType = call.request.queryParameters["recordType"]?.takeIf { it in setOf("invoice", "act", "payment", "advance") }
        val paymentPurpose = call.request.queryParameters["paymentPurpose"]?.takeIf { it in setOf("works", "equipment", "technical_supervision", "engineer_consultant") }
        val tranche = call.request.queryParameters["tranche"]?.toIntOrNull()?.takeIf { it in setOf(1, 2) }
        val subprojectUuid = call.request.queryParameters["subproject"]?.trim()?.takeIf(String::isNotEmpty)
        val region = call.request.queryParameters["region"]?.trim()?.takeIf(String::isNotEmpty)
        val month = call.request.queryParameters["month"]?.takeIf { it.matches(Regex("\\d{4}-\\d{2}")) }
        val year = call.request.queryParameters["year"]?.toIntOrNull()?.takeIf { it in 2000..2100 }
        val sort = call.request.queryParameters["sort"].orEmpty()
        val ascending = call.request.queryParameters["ascending"]?.toBooleanStrictOrNull() ?: false
        val pdf = withContext(Dispatchers.IO) {
        val projectsById = AppContainer.projectService.getAllProjects().associateBy { it.id }
        fun rowFor(record: oms.urp3.domain.FinancialRecord): FinancialTablePdfExportService.Row? {
            val project = projectsById[record.projectId] ?: return null
            val ancestry = generateSequence(project) { current -> current.parentProjectId?.let(projectsById::get) }
                .toList().asReversed()
            val subproject = ancestry.firstOrNull { it.projectType == ProjectType.SUBPROJECT }
            val subprojectPart = ancestry.firstOrNull { it.projectType == ProjectType.SUBPROJECT_PART }
            return FinancialTablePdfExportService.Row(
                record = record,
                trancheNumber = subproject?.trancheNumber ?: project.trancheNumber,
                subprojectUuid = subproject?.uuid?.toString(),
                subprojectName = subproject?.name ?: project.name,
                subprojectCode = subproject?.siteNumber ?: project.siteNumber,
                subprojectPartName = subprojectPart?.name,
                region = subproject?.region ?: project.region.orEmpty()
            )
        }
        fun isRequestedTranche(value: Int) = when (tranche) {
            1 -> value == 1 || value == 8
            2 -> value == 2 || value == 9
            else -> true
        }
        fun displayedAmount(record: oms.urp3.domain.FinancialRecord): Long? =
            oms.urp3.service.financialDisplayCents(record, currency)
        val rows = AppContainer.financialRecordService.getAll().mapNotNull(::rowFor)
            .filter { row ->
                (reference.isEmpty() || oms.urp3.financialReferenceKey(row.record.referenceNumber).contains(reference, ignoreCase = true)) &&
                (recordType == null || row.record.recordType.name.equals(recordType, ignoreCase = true)) &&
                    (paymentPurpose == null || row.record.paymentPurpose == paymentPurpose) &&
                    isRequestedTranche(row.trancheNumber) &&
                    (subprojectUuid == null || row.subprojectUuid == subprojectUuid) &&
                    (region == null || sameRegion(region, row.region)) &&
                    (month == null || (row.record.paymentDate ?: row.record.recordDate).toString().take(7) == month) &&
                    (year == null || (row.record.paymentDate ?: row.record.recordDate).year == year)
            }
            .sortedByDescending { it.record.recordDate }
            .sortedWith(compareBy<FinancialTablePdfExportService.Row> {
                when (sort) {
                    "type" -> it.record.recordType.name
                    "purpose" -> it.record.paymentPurpose
                    "tranche" -> it.trancheNumber.toString()
                    "subproject" -> it.subprojectName
                    "subprojectCode" -> it.subprojectCode.orEmpty()
                    "subprojectPart" -> it.subprojectPartName.orEmpty()
                    "amount" -> (displayedAmount(it.record) ?: Long.MIN_VALUE).toString().padStart(20, '0')
                    "currency" -> currency
                    "description" -> it.record.description ?: it.record.milestone.orEmpty()
                    "author" -> ""
                    else -> it.record.recordDate.toString()
                }
            }.let { if (ascending) it else it.reversed() })
        val filterSummary = call.request.queryParameters["filters"]?.take(500)
            financialTablePdfExportService.export(rows, language, currency, filterSummary)
        }
        call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=oms-financial-monitoring.pdf")
        call.respondBytes(pdf, ContentType.Application.Pdf)
    }

    route("/api/v1/projects/{projectUuid}/financials") {
        get {
            val session = call.requireRole("ADMIN", "PROJECT_MANAGER") ?: return@get
            val project = call.project() ?: return@get
            if (!call.requireProjectAccess(session, project.uuid.toString())) return@get
            val service = AppContainer.financialRecordService
            try {
                val summary = if (call.request.queryParameters["summary_version"] == "2") {
                    service.normalizedSummary(project).toResponse()
                } else service.summary(project).let {
                    FinancialSummaryResponse(it.budgetPlanned, it.constructionContractAmount, it.amountSpent,
                        it.financialDocumentsAmount, it.budgetRemaining, it.completionPct, it.financialCompletionPct)
                }
                val records = service.filtered(
                    project.id,
                    call.request.queryParameters["record_type"],
                    call.request.queryParameters["date_from"],
                    call.request.queryParameters["date_to"]
                )
                call.respond(
                    FinancialRecordListResponse(
                        data = records.map { it.toResponse() },
                        summary = summary
                    )
                )
            } catch (e: IllegalArgumentException) {
                call.financeError(e)
            }
        }
        post {
            val session = call.requireRole("ADMIN", "PROJECT_MANAGER") ?: return@post
            val project = call.project() ?: return@post
            if (!call.requireProjectAccess(session, project.uuid.toString())) return@post
            val request = call.receive<CreateFinancialRecordRequest>()
            try { val record = AppContainer.financialRecordService.create(project.id, request.recordType, request.referenceNumber, request.amount, request.currency, request.recordDate, request.paymentDate, request.description, request.milestone, request.paymentPurpose); AppContainer.auditLogService.record(session.userId, "financial_record_created", "financial_record", record.id); call.respond(HttpStatusCode.Created, record.toResponse()) } catch (e: IllegalArgumentException) { call.financeError(e) }
        }
        post("import") {
            val session = call.requireRole("ADMIN", "PROJECT_MANAGER") ?: return@post
            val project = call.project() ?: return@post
            if (!call.requireProjectAccess(session, project.uuid.toString())) return@post
            var imported: oms.urp3.service.FinancialImportResult? = null

            try {
                call.receiveMultipart().forEachPart { part ->
                    if (part is PartData.FileItem && part.name == "file") {
                        require((part.originalFileName ?: "").substringAfterLast('.', "").lowercase() in setOf("xls", "xlsx")) { "Only XLS or XLSX files are supported." }
                        val bytes = part.provider().readRemaining(20_000_001).readByteArray()
                        require(bytes.size <= 20_000_000) { "File size must not exceed 20 MB." }
                        imported = withContext(Dispatchers.IO) {
                            AppContainer.financialRecordService.importWorkbook(
                                project.id,
                                java.io.ByteArrayInputStream(bytes)
                            )
                        }
                    }
                    part.dispose()
                }
                val result = imported ?: throw IllegalArgumentException("Field file is required.")
                if (result.imported > 0) AppContainer.auditLogService.record(session.userId, "financial_records_imported", "project", project.id)
                call.respond(
                    FinancialImportResponse(
                        imported = result.imported,
                        skipped = result.skipped,
                        errors = result.errors.map { FinancialImportErrorResponse(it.row, it.field, it.message) }
                    )
                )
            } catch (e: IllegalArgumentException) {
                call.financeError(e)
            }
        }
        get("export") {
            val session = call.requireRole("ADMIN", "PROJECT_MANAGER") ?: return@get
            val project = call.project() ?: return@get
            if (!call.requireProjectAccess(session, project.uuid.toString())) return@get
            call.response.header(HttpHeaders.ContentDisposition, "attachment; filename=financials.xlsx")
            call.respondOutputStream(
                ContentType.parse("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
            ) {
                AppContainer.financialRecordService.exportXlsx(project.id, this)
            }
        }
        get("{recordUuid}") {
            val session = call.requireRole("ADMIN", "PROJECT_MANAGER") ?: return@get
            val project = call.project() ?: return@get
            if (!call.requireProjectAccess(session, project.uuid.toString())) return@get
            val record = call.parameters["recordUuid"]?.let { AppContainer.financialRecordService.get(project.id, it) } ?: return@get call.financeNotFound("Financial record not found.")
            call.respond(record.toResponse())
        }
        put("{recordUuid}") {
            val session = call.requireRole("ADMIN", "PROJECT_MANAGER") ?: return@put
            val project = call.project() ?: return@put
            if (!call.requireProjectAccess(session, project.uuid.toString())) return@put
            val uuid = call.parameters["recordUuid"] ?: return@put call.financeNotFound("Financial record not found.")
            val request = call.receive<UpdateFinancialRecordRequest>()
            try {
                val target = request.targetProjectUuid?.trim()?.takeIf { it.isNotEmpty() }?.let { targetUuid ->
                    AppContainer.projectService.getProjectByUuid(targetUuid)
                        ?: return@put call.financeNotFound("Target project not found.")
                } ?: project
                if (!call.requireProjectAccess(session, target.uuid.toString())) return@put
                if (target.id != project.id && !AppContainer.financialRecordService.move(project.id, uuid, target.id)) {
                    return@put call.financeNotFound("Financial record not found.")
                }
                val record = AppContainer.financialRecordService.update(target.id, uuid, request.recordType, request.referenceNumber, request.amount, request.currency, request.recordDate, request.paymentDate, request.description, request.milestone, request.paymentPurpose)
                    ?: return@put call.financeNotFound("Financial record not found.")
                if (target.id != project.id) AppContainer.auditLogService.record(session.userId, "financial_record_moved", "financial_record", record.id)
                call.respond(record.toResponse())
            } catch (e: IllegalArgumentException) { call.financeError(e) }
        }
        delete("{recordUuid}") {
            val session = call.requireRole("ADMIN", "PROJECT_MANAGER") ?: return@delete
            val project = call.project() ?: return@delete
            if (!call.requireProjectAccess(session, project.uuid.toString())) return@delete
            val uuid = call.parameters["recordUuid"] ?: return@delete call.financeNotFound("Financial record not found.")
            if (!AppContainer.financialRecordService.delete(project.id, uuid)) return@delete call.financeNotFound("Financial record not found.")
            call.respond(HttpStatusCode.NoContent)
        }
    }
}

/** Source workbooks may contain a technical code or `UA / EN` display value.
 * Aggregate them under one stable key before producing chart rows. */
internal fun canonicalFinancialSector(value: String): String = oms.urp3.financialSectorKey(value)

internal fun canonicalFinancialConstructionType(value: String): String = oms.urp3.financialConstructionKey(value)

/** Prefer the source works contract, not the total of Works + TS + CSC contracts. */
internal fun financialProgressBase(sourceWorks: Double?, storedContract: Double?, approved: Double): Double =
    oms.urp3.service.financialWorksExecutionBase(sourceWorks, storedContract, approved)

internal fun canonicalFinancialRegion(value: String): String = oms.urp3.canonicalUkraineRegion(value)
    .replace(Regex("\\s+(область|oblast|region)$", RegexOption.IGNORE_CASE), "")
    .trim()
    .ifBlank { "Unspecified" }

/** The ratio is calculated from aggregated amounts, never averaged from per-SP percentages. */
internal fun financialProgressPercentage(completedAmount: Double, contractAmount: Double): Double =
    if (contractAmount > 0.0) completedAmount * 100.0 / contractAmount else 0.0

private fun oms.urp3.service.PaymentMonitoringService.RefreshStatus.toResponse() =
    PaymentMonitoringRefreshResponse(id, status, progress, phase, importedCount, error)

private suspend fun io.ktor.server.application.ApplicationCall.respondPaymentMonitoringRefresh(
    success: HttpStatusCode,
    block: () -> PaymentMonitoringRefreshResponse
) {
    try {
        respond(success, block())
    } catch (exception: IllegalStateException) {
        respond(HttpStatusCode.Conflict, ErrorResponse("CONFLICT", exception.message ?: "Payment-monitoring refresh is already running."))
    } catch (exception: IllegalArgumentException) {
        respond(HttpStatusCode.BadRequest, ErrorResponse("VALIDATION_ERROR", exception.message ?: "Invalid payment monitoring data."))
    }
}

/** DB imports use both 1/8 for tranche A and 2/9 for tranche B. */
private fun Int.matchesFinancialTranche(filter: Int): Boolean = when (filter) {
    1 -> this == 1 || this == 8
    2 -> this == 2 || this == 9
    else -> this == filter
}

private suspend fun io.ktor.server.application.ApplicationCall.project() = parameters["projectUuid"]?.let { AppContainer.projectService.getProjectByUuid(it) } ?: run { financeNotFound("Project not found."); null }
private suspend fun io.ktor.server.application.ApplicationCall.financeError(e: IllegalArgumentException) { respond(HttpStatusCode.BadRequest, ErrorResponse("VALIDATION_ERROR", e.message ?: "Invalid request.")) }
private suspend fun io.ktor.server.application.ApplicationCall.financeNotFound(message: String) { respond(HttpStatusCode.NotFound, ErrorResponse("NOT_FOUND", message)) }

/** Matches the browser's canonical region filter without relying on translated display labels. */
private fun sameRegion(left: String, right: String?): Boolean =
    canonicalFinancialRegion(left).equals(canonicalFinancialRegion(right.orEmpty()), ignoreCase = true)

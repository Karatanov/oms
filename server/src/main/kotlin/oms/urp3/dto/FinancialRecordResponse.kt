package oms.urp3.dto

import kotlinx.serialization.Serializable

@Serializable
data class FinancialRecordResponse(
    val uuid: String, val recordType: String, val referenceNumber: String,
    val amount: Double, val currency: String, val recordDate: String,
    val paymentDate: String?, val description: String?, val milestone: String?,
    val paymentPurpose: String = "works",
    val eurExchangeRate: Double? = null,
    val eurExchangeDate: String? = null,
    val amountEurCents: Long? = null
)

@Serializable
data class FinancialProgressItemResponse(
    val label: String,
    val contractAmountUah: Double,
    val completedAmountUah: Double,
    val completionPct: Double,
    val hasCompleteAmounts: Boolean = true,
    val contractAmountEur: Double? = null,
    val completedAmountEur: Double? = null
)

@Serializable
data class FinancialProgressResponse(
    val byRegion: List<FinancialProgressItemResponse> = emptyList(),
    val byConstructionType: List<FinancialProgressItemResponse> = emptyList(),
    val bySector: List<FinancialProgressItemResponse> = emptyList()
)

/** Read-only cumulative indicators from the approved UR III payment workbook. */
@Serializable
data class PaymentMonitoringItemResponse(
    val code: String,
    val totalInvestmentUah: Double? = null,
    val eibInvestmentUah: Double? = null,
    val localCoFinancingUah: Double? = null,
    val paidAndInProgressUah: Double? = null,
    val paidUah: Double? = null,
    val remainingUah: Double? = null,
    val plannedEibSharePct: Double? = null,
    val factualEibSharePct: Double? = null,
    val eibShareCompliance: String? = null
)

/** Dated source payment, intentionally distinct from editable financial records. */
@Serializable
data class PaymentMonitoringTransactionResponse(
    val sourceReference: String,
    val code: String,
    val batchId: Int? = null,
    val paymentDate: String,
    val amountUah: Double,
    val amountEur: Double? = null
)

/** Programme-level values calculated from the same approved payment workbook. */
@Serializable
data class PaymentMonitoringSummaryResponse(
    /** `UR III UAH Payment Dashboard!E4` — Amount paid, Total UAH. */
    val amountPaidTotalUah: Double? = null,
    val constructionWorksPaidUah: Double = 0.0,
    val technicalSupervisionPaidUah: Double = 0.0,
    val engineerConsultantPaidUah: Double = 0.0
)

@Serializable
data class PaymentMonitoringResponse(
    val refreshedAt: String,
    val items: List<PaymentMonitoringItemResponse> = emptyList(),
    val transactions: List<PaymentMonitoringTransactionResponse> = emptyList(),
    val summary: PaymentMonitoringSummaryResponse = PaymentMonitoringSummaryResponse()
)

@Serializable
data class PaymentMonitoringImportResponse(
    val imported: Int,
    val refreshedAt: String
)

/** Progress payload for a cancellable payment-monitoring workbook refresh. */
@Serializable
data class PaymentMonitoringRefreshResponse(
    val id: String,
    val status: String,
    val progress: Int,
    val phase: String,
    val importedCount: Int? = null,
    val error: String? = null
)

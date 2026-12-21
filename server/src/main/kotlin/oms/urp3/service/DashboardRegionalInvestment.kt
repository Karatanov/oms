package oms.urp3.service

import oms.urp3.canonicalUkraineRegion
import oms.urp3.paymentSubprojectKey
import oms.urp3.decimalMoneyCents

data class DashboardRegionalInvestment(val region: String, val total: Long?, val eib: Long?, val local: Long?)

/** Same investment columns and highest-filled-parent rule as Financial Monitoring. */
internal fun dashboardRegionalInvestment(items: List<PaymentMonitoringWorkbookSource.Item>, regionsByCode: Map<String, String>): List<DashboardRegionalInvestment> {
    val regions = regionsByCode.mapKeys { it.key.trim().uppercase() }
    return items.filter { paymentSubprojectKey(it.code).uppercase() in regions }
        .groupBy { canonicalUkraineRegion(regions.getValue(paymentSubprojectKey(it.code).uppercase())) }
        .map { (region, rows) ->
            fun sum(value: (PaymentMonitoringWorkbookSource.Item) -> Double?): Long? {
                val filled = rows.filter { value(it) != null }.map { it.code.trim().uppercase() }.toSet()
                var total = 0L
                var found = false
                for (row in rows) {
                    val code = row.code.trim().uppercase()
                    if (code.indices.any { code[it] in "_#\$" && code.substring(0, it) in filled }) continue
                    val amount = value(row) ?: continue
                    val cents = decimalMoneyCents(amount) ?: return null
                    total = runCatching { Math.addExact(total, cents) }.getOrNull() ?: return null
                    found = true
                }
                return if (found || rows.isEmpty()) total else null
            }
            DashboardRegionalInvestment(region, sum { it.totalInvestmentUah }, sum { it.eibInvestmentUah }, sum { it.localCoFinancingUah })
        }.sortedBy { it.region }
}

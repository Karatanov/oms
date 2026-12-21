package oms.urp3.service

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DashboardRegionalInvestmentTest {
    private fun row(code: String, total: Double?, eib: Double?, local: Double?) =
        PaymentMonitoringWorkbookSource.Item(code, total, eib, local, null, null, null, null, null, null)
    @Test fun sameFinanceSourceDoesNotDoubleCountParentsAndLots() {
        val result = dashboardRegionalInvestment(listOf(row("KH08_01", 100.0, 80.0, 20.0), row("KH08_01#Lot1_W", 100.0, 80.0, 20.0)),
            mapOf("KH08_01" to "Харківська область")).single()
        assertEquals(10000L, result.total); assertEquals(8000L, result.eib); assertEquals(2000L, result.local)
    }
    @Test fun missingParentColumnsFallBackIndependentlyAndScopeDoesNotLeak() {
        val result = dashboardRegionalInvestment(listOf(row("KH08_01", 100.0, null, null), row("KH08_01_W", 90.0, 75.0, null), row("VN08_01", 500.0, 400.0, 100.0)),
            mapOf("KH08_01" to "Харківська область")).single()
        assertEquals(10000L, result.total); assertEquals(7500L, result.eib); assertNull(result.local)
    }
}

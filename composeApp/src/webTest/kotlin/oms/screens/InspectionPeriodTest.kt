package oms.screens

import kotlin.test.Test
import kotlin.test.assertEquals

class InspectionPeriodTest {
    private val dates = listOf("2025-11-15", "2026-10-23", "2026-11-10", "2026-11-30", "2026-12-02")
    @Test fun selectedMonthUsesItsYearAndIncludesBothMonthEdges() {
        assertEquals(listOf("2026-11-10", "2026-11-30"), dates.filter { inspectionMatchesPeriod(it, null, "2026-11") })
    }
    @Test fun yearAndMonthCanBeClearedWithoutLosingReports() {
        assertEquals(4, dates.count { inspectionMatchesPeriod(it, "2026", null) })
        assertEquals(0, dates.count { inspectionMatchesPeriod(it, "2025", "2026-11") })
        assertEquals(dates, dates.filter { inspectionMatchesPeriod(it, null, null) })
    }
}

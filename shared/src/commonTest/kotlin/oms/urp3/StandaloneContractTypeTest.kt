package oms.urp3

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StandaloneContractTypeTest {
    @Test fun tvetTypesFollowPlanOrder() {
        val types = listOf(" C ", "w", "G").map { StandaloneContractType.resolve(it, null) }
        assertEquals(StandaloneContractType.entries.toList(), types)
        assertEquals(listOf("Проєктування", "Будівельні роботи", "Обладнання"), types.map { it?.uk })
        assertNull(StandaloneContractType.resolve("C", "Source description: Implementation Consultant"))
        assertNull(StandaloneContractType.resolve("TS", null))
        assertNull(procurementSourceType("TVET-II-PP-202607-R06"))
    }
}

package oms.urp3

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UsifContractTypeTest {
    @Test fun tvetTypesFollowPlanOrder() {
        val types = listOf(" C ", "w", "G").map { UsifContractType.resolve(it, null) }
        assertEquals(UsifContractType.entries.toList(), types)
        assertEquals(listOf("Проєктування", "Будівельні роботи", "Обладнання"), types.map { it?.uk })
        assertNull(UsifContractType.resolve("C", "Source description: Implementation Consultant"))
        assertNull(UsifContractType.resolve("TS", null))
        assertNull(procurementSourceType("TVET-II-PP-202607-R06"))
    }
}

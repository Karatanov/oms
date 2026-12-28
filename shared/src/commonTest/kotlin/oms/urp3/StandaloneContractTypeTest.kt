package oms.urp3

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StandaloneContractTypeTest {
    @Test fun tvetTypesFollowPlanOrder() {
        val types = listOf(" C ", "w", "G", "IC").map { StandaloneContractType.resolve(it, null) }
        assertEquals(StandaloneContractType.entries.toList(), types)
        assertEquals(listOf("Проєктування", "Будівельні роботи", "Обладнання", "Консультант з впровадження"), types.map { it?.uk })
        assertEquals(StandaloneContractType.IMPLEMENTATION_CONSULTANT,
            StandaloneContractType.resolve("C", "Source description: Implementation Consultant"))
        assertEquals(StandaloneContractType.DESIGN, StandaloneContractType.resolve("C", "Stage 1 DED"))
        assertEquals("Implementation Consultant", StandaloneContractType.resolve("Консультант з впровадження", null)?.en)
        assertNull(StandaloneContractType.resolve("TS", null))
        assertNull(procurementSourceType("TVET-II-PP-202607-R06"))
    }
}

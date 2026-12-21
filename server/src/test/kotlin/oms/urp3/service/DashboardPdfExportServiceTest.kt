package oms.urp3.service

import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.text.PDFTextStripper
import kotlin.test.Test
import kotlin.test.assertTrue

class DashboardPdfExportServiceTest {
    fun preview(english: Boolean) = DashboardPdfExportService().export(english, 2, listOf(
        DashboardPdfExportService.Section(if (english) "Dashboard" else "Головна панель", listOf("SP", "UAH"), listOf(listOf("KH08_01", "1234.56"))),
        DashboardPdfExportService.Section(if (english) "Completion" else "Виконання", listOf("SP", "%"), listOf(listOf("KH08_01", "50")))
    ))
    @Test fun snapshotContainsAllSectionsAndTrancheInBothLanguages() {
        for (en in listOf(false, true)) PDDocument.load(preview(en)).use { pdf ->
            val text = PDFTextStripper().getText(pdf)
            assertTrue(text.contains("KH08_01")); assertTrue(text.contains("1234.56"))
            assertTrue(text.contains(if (en) "Completion" else "Виконання"))
            assertTrue(text.contains(if (en) "Tranche: B" else "Транш: B"))
        }
    }
}

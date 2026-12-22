package oms.urp3.service

import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PdfInspectionMetadataTest {
    private fun pdf(vararg lines: String): ByteArray = PDDocument().use { document ->
        val page = PDPage().also(document::addPage)
        PDPageContentStream(document, page).use { out ->
            out.beginText(); out.setFont(PDType1Font.HELVETICA, 12f); out.newLineAtOffset(30f, 700f)
            lines.forEach { out.showText(it); out.newLineAtOffset(0f, -16f) }
            out.endText()
        }
        ByteArrayOutputStream().use { out -> document.save(out); out.toByteArray() }
    }
    @Test fun identifiesSpotCheckAndUsesVisitDateNotFilenameDate() {
        val value = readPdfInspectionMetadata(pdf("SUB-PROJECT SPOT CHECK REPORT", "KS08_03 10-Nov-2026", "Footer KS08_03 10-Nov-2026"), "KS08_03")
        assertEquals("KS08_03", value.code)
        assertEquals("2026-11-10", value.date.toString())
        assertEquals("Spot Check", value.title)
    }
    @Test fun supportsRegularSiteVisits() {
        assertEquals("Site visit report", readPdfInspectionMetadata(pdf("REGULAR SITE MONITORING VISIT REPORT", "CK08_05 24-Sep-2026"), "CK08_05").title)
    }
    @Test fun rejectsWrongOrAmbiguousSubprojectPlacement() {
        for (line in listOf("KS08_03 10-Nov-2026", "KM08_01 KS08_03 10-Nov-2026", "10-Nov-2026")) {
            assertFailsWith<IllegalArgumentException> { readPdfInspectionMetadata(pdf("SUB-PROJECT SPOT CHECK REPORT", line), "KM08_01") }
        }
    }
    @Test fun rejectsMissingInvalidOrAmbiguousDates() {
        for (line in listOf("KS08_03", "KS08_03 31-Feb-2026", "KS08_03 10-Nov-2026 11-Nov-2026")) {
            assertFailsWith<IllegalArgumentException> { readPdfInspectionMetadata(pdf("SUB-PROJECT SPOT CHECK REPORT", line), "KS08_03") }
        }
    }
    @Test fun rejectsOtherDocumentsAndInvalidFiles() {
        for (bytes in listOf(byteArrayOf(), "not a PDF".toByteArray(), "%PDF-broken".toByteArray(), pdf("Invoice KS08_03 10-Nov-2026"))) {
            assertFailsWith<IllegalArgumentException> { readPdfInspectionMetadata(bytes, "KS08_03") }
        }
    }
    @Test fun supportsAllocationStyleCode() {
        assertEquals("PL05A_03", readPdfInspectionMetadata(pdf("SUB-PROJECT SPOT CHECK REPORT", "PL05A_03 04-Dec-2026"), "PL05A_03").code)
    }
    @Test fun suppliedReportsIdentifyAllSixProjectsAndDates() {
        val directory = System.getenv("OMS_SPOT_CHECK_DIR")
        assumeTrue("Optional local supplied-PDF integration", !directory.isNullOrBlank())
        val names = listOf("KS08_03_Spot Check_10-Nov-2026 (1).pdf", "ZP08_05_Spot Check_23-Oct-2026.pdf",
            "CK08_05_Site visit report_24-Sep-2026.pdf", "PL05A_03_Spot Check_04-Dec-2026.pdf",
            "KM08_03_Spot Check_02-Dec-2026.pdf", "KM08_01_Spot Check_02-Dec-2026.pdf")
        val dates = listOf("2026-11-10", "2026-10-23", "2026-09-24", "2026-12-04", "2026-12-02", "2026-12-02")
        names.forEachIndexed { index, name ->
            val code = name.split('_').take(2).joinToString("_")
            assertEquals(dates[index], readPdfInspectionMetadata(Files.readAllBytes(Path.of(directory!!, name)), code).date.toString())
        }
    }
}

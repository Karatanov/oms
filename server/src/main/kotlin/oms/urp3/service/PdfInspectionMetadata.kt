package oms.urp3.service

import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.text.PDFTextStripper
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

internal data class PdfInspectionMetadata(val code: String, val date: LocalDate, val title: String)

/** Identify the source, without inventing SIR fields or extracting assumed findings. */
internal fun readPdfInspectionMetadata(bytes: ByteArray, expectedCode: String): PdfInspectionMetadata {
    require(bytes.size in 1..20_000_000) { "Inspection PDF must be between 1 byte and 20 MB." }
    require(bytes.take(5).toByteArray().contentEquals("%PDF-".toByteArray())) { "Invalid PDF file." }
    val text = try {
        PDDocument.load(bytes).use { document ->
            require(!document.isEncrypted && document.numberOfPages in 1..200)
            PDFTextStripper().apply { startPage = 1; endPage = 1 }.getText(document)
        }
    } catch (_: Exception) { throw IllegalArgumentException("The inspection PDF cannot be read. Supply an unencrypted PDF with selectable text.") }
    val codes = Regex("\\b[A-Z]{2}[0-9]{2}[A-Z]?_[0-9]{2}\\b").findAll(text).map { it.value }.toSet()
    require(codes.size == 1 && codes.single().equals(expectedCode.trim(), true)) {
        "The PDF subproject code must match the selected subproject (${expectedCode.trim()})."
    }
    val dates = Regex("\\b[0-9]{2}-[A-Za-z]{3}-[0-9]{4}\\b").findAll(text).map { it.value }.toSet()
    require(dates.size == 1) { "The first PDF page must identify one unambiguous visit date (DD-MMM-YYYY)." }
    val date = runCatching { LocalDate.parse(dates.single(), DateTimeFormatter.ofPattern("dd-MMM-uuuu", Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT)) }
        .getOrElse { throw IllegalArgumentException("Invalid inspection visit date in PDF.") }
    val title = when {
        text.contains("SUB-PROJECT SPOT CHECK REPORT", true) -> "Spot Check"
        text.contains("REGULAR SITE MONITORING VISIT REPORT", true) -> "Site visit report"
        else -> throw IllegalArgumentException("Expected a UNDP Spot Check or Site visit inspection report.")
    }
    return PdfInspectionMetadata(codes.single(), date, title)
}

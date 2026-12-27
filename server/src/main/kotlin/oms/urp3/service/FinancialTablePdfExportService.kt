package oms.urp3.service

import oms.urp3.domain.FinancialRecord
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.format.DateTimeFormatter
import java.util.Locale

/** PDF export of the current Financial Monitoring registry view. */
class FinancialTablePdfExportService(
    private val tableExporter: LandscapeTablePdfExportService = LandscapeTablePdfExportService()
) {
    enum class Language { UK, EN }

    data class Row(
        val record: FinancialRecord,
        val trancheNumber: Int,
        val subprojectUuid: String?,
        val subprojectName: String,
        val subprojectCode: String?,
        val subprojectPartName: String?,
        val region: String
    )

    fun export(rows: List<Row>, language: Language, currency: String, filterSummary: String?): ByteArray {
        val labels = Labels(language)
        val normalizedCurrency = currency.uppercase().takeIf { it in setOf("EUR", "UAH") } ?: "EUR"
        // Keep compact fields close to the width their values need. The
        // subproject name is deliberately the dominant column: it is the
        // primary identifier users need when reading a printed registry.
        val columns = listOf(
            "type" to 45f, "purpose" to 90f, "tranche" to 35f, "subproject" to 260f, "code" to 65f,
            "part" to 85f, "date" to 60f, "amount" to 76f, "currency" to 42f, "description" to 100f
        ).map { LandscapeTablePdfExportService.Column(labels[it.first], it.second) }
        return tableExporter.export(
            LandscapeTablePdfExportService.Request(
                title = if (language == Language.UK) "OMS — Фінансовий моніторинг" else "OMS — Financial Monitoring",
                totalLabel = if (language == Language.UK) "Усього записів" else "Total records",
                filtersLabel = if (language == Language.UK) "Фільтри" else "Filters",
                noRecordsLabel = labels["no_records"],
                exportDateLabel = if (language == Language.UK) "Дата експорту" else "Export date",
                pageLabel = { current, total -> if (language == Language.UK) "Сторінка $current з $total" else "Page $current of $total" },
                columns = columns,
                rows = rows.map { row -> values(row, normalizedCurrency, language) },
                filterSummary = filterSummary
            )
        )
    }

    private fun values(row: Row, currency: String, language: Language): List<String> {
        val record = row.record
        return listOf(
            buildString {
                append(type(record.recordType.name.lowercase(), language))
                val reference = record.referenceNumber.trim()
                if (reference.isNotEmpty()) append(if (reference.startsWith("№")) " $reference" else " № $reference")
            },
            if (record.recordType.name.lowercase() in setOf("payment", "advance")) purpose(record.paymentPurpose, language) else "—",
            if (row.trancheNumber == 2 || row.trancheNumber == 9) "B" else "A",
            row.subprojectName,
            row.subprojectCode.orEmpty(),
            row.subprojectPartName.orEmpty(),
            record.recordDate.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")),
            financialDisplayCents(record, currency)?.let { money(it, language) } ?: "—",
            currency,
            record.description ?: record.milestone ?: "—"
        )
    }

    private fun money(cents: Long, language: Language): String {
        val locale = if (language == Language.UK) Locale("uk", "UA") else Locale.US
        return DecimalFormat("#,##0.00", DecimalFormatSymbols(locale)).format(cents / 100.0)
    }

    private fun type(value: String, language: Language) = when (value) {
        "invoice" -> if (language == Language.UK) "Рахунок" else "Invoice"
        "act" -> if (language == Language.UK) "Акт" else "Act"
        "payment" -> if (language == Language.UK) "Платіж" else "Payment"
        "advance" -> if (language == Language.UK) "Аванс" else "Advance"
        else -> value
    }

    private fun purpose(value: String, language: Language) = when (value) {
        "equipment" -> if (language == Language.UK) "Оплата за обладнання" else "Equipment payment"
        "technical_supervision" -> if (language == Language.UK) "Оплата технічного нагляду" else "Technical supervision payment"
        "engineer_consultant" -> if (language == Language.UK) "Оплата інженера-консультанта" else "Engineer-consultant payment"
        else -> if (language == Language.UK) "Оплата за будівельним контрактом" else "Construction contract payment"
    }

    private class Labels(private val language: Language) {
        private val values = mapOf(
            "type" to pair("Тип", "Type"), "purpose" to pair("Призначення", "Purpose"), "tranche" to pair("Транш", "Tranche"), "subproject" to pair("Субпроєкт", "Subproject"), "code" to pair("Код субпроєкту", "Subproject code"), "part" to pair("Частина субпроєкту", "Subproject part"), "date" to pair("Дата", "Date"), "amount" to pair("Сума", "Amount"), "currency" to pair("Валюта", "Currency"), "description" to pair("Опис", "Description"), "no_records" to pair("Немає фінансових записів для експорту", "No financial records to export")
        )
        private fun pair(uk: String, en: String) = if (language == Language.UK) uk else en
        operator fun get(key: String) = values[key].orEmpty()
    }
}

/** Printable snapshot of the read-only UR III subproject payment-monitoring register. */
class PaymentMonitoringPdfExportService(
    private val tableExporter: LandscapeTablePdfExportService = LandscapeTablePdfExportService()
) {
    enum class Language { UK, EN }

    fun export(items: List<PaymentMonitoringWorkbookSource.Item>, language: Language, codeQuery: String = "",
        transactions: List<PaymentMonitoringWorkbookSource.Transaction> = emptyList(), paymentFilterSummary: String? = null): ByteArray {
        val labels = Labels(language)
        val uk = language == Language.UK
        val codeSummary = if (codeQuery.isBlank()) "" else
            if (uk) "Код субпроєкту: $codeQuery" else "Subproject code: $codeQuery"
        val paymentRows = transactions.map { row -> listOf(
            row.paymentDate.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")), row.code,
            when (row.batchId) { 1, 8 -> "A"; 2, 9 -> "B"; else -> "—" },
            row.amountUah.money(), row.amountEur.money()
        ) }.let { rows ->
            if (rows.isEmpty()) rows else rows + listOf(listOf(
                if (uk) "Усього" else "Total", "—", "—",
                transactions.map { it.amountUah }.totalMoney(), transactions.map { it.amountEur }.totalMoney()
            ))
        }
        val payments = LandscapeTablePdfExportService.Request(
            title = if (uk) "Реєстр платежів" else "Payment register",
            totalLabel = if (uk) "Усього платежів" else "Total payments",
            filtersLabel = if (uk) "Фільтри" else "Filters",
            noRecordsLabel = if (uk) "Немає платежів за вибраними фільтрами" else "No payments match the selected filters",
            exportDateLabel = if (uk) "Дата експорту" else "Export date",
            pageLabel = { current, total -> if (uk) "Сторінка $current з $total" else "Page $current of $total" },
            columns = listOf(
                LandscapeTablePdfExportService.Column(if (uk) "Дата" else "Date", 65f),
                LandscapeTablePdfExportService.Column(labels["code"], 200f),
                LandscapeTablePdfExportService.Column(if (uk) "Транш" else "Tranche", 45f),
                LandscapeTablePdfExportService.Column(if (uk) "Сплачено, грн" else "Amount paid, UAH", 90f),
                LandscapeTablePdfExportService.Column(if (uk) "Сплачено, EUR" else "Amount paid, EUR", 90f)
            ), rows = paymentRows, recordCount = transactions.size,
            filterSummary = listOfNotNull(codeSummary.takeIf(String::isNotBlank), paymentFilterSummary).joinToString(" · ")
        )
        return tableExporter.export(
            LandscapeTablePdfExportService.Request(
                title = if (language == Language.UK) {
                    "OMS — Моніторинг платежів за субпроєктами"
                } else {
                    "OMS — Subproject payment monitoring"
                },
                totalLabel = if (language == Language.UK) "Усього записів" else "Total records",
                filtersLabel = if (language == Language.UK) "Фільтр" else "Filter",
                noRecordsLabel = if (language == Language.UK) "Немає даних для експорту" else "No data to export",
                exportDateLabel = if (language == Language.UK) "Дата експорту" else "Export date",
                pageLabel = { current, total ->
                    if (language == Language.UK) "Сторінка $current з $total" else "Page $current of $total"
                },
                columns = listOf(
                    "code" to 64f, "total" to 83f, "eib" to 83f, "local" to 83f,
                    "progress" to 88f, "paid" to 78f, "remaining" to 80f,
                    "planned" to 60f, "factual" to 60f, "compliance" to 90f
                ).map { (key, width) ->
                    LandscapeTablePdfExportService.Column(labels[key], width, legacyOnly = key in setOf("eib", "planned", "factual", "compliance"))
                },
                rows = items.map(::values),
                filterSummary = codeSummary
            ), followingTables = listOf(payments)
        )
    }

    private fun List<Double?>.totalMoney(): String {
        if (any { it == null || !it.isFinite() }) return "—"
        return fold(java.math.BigDecimal.ZERO) { sum, amount ->
            sum + java.math.BigDecimal.valueOf(amount!!).setScale(2, java.math.RoundingMode.HALF_UP)
        }.toPlainString()
    }

    private fun values(item: PaymentMonitoringWorkbookSource.Item) = listOf(
        item.code,
        item.totalInvestmentUah.money(), item.eibInvestmentUah.money(), item.localCoFinancingUah.money(),
        item.paidAndInProgressUah.money(), item.paidUah.money(), item.remainingUah.money(),
        item.plannedEibSharePct.percent(), item.factualEibSharePct.percent(), item.eibShareCompliance.cleanStatus()
    )

    private fun Double?.money(): String = this?.let { "%.2f".format(java.util.Locale.US, it) } ?: "—"
    private fun Double?.percent(): String = this?.let { "%.2f%%".format(java.util.Locale.US, it) } ?: "—"
    private fun String?.cleanStatus(): String = this
        ?.replace("✓", "")?.replace("✅", "")?.replace("🔴", "")?.trim()?.ifBlank { null } ?: "—"

    private class Labels(language: Language) {
        private val values = if (language == Language.UK) mapOf(
            "code" to "Код субпроєкту", "total" to "Загальна вартість, грн", "eib" to "ЄІБ, грн",
            "local" to "Місцеве співфінансування, грн", "progress" to "Сплачено і в роботі, грн",
            "paid" to "Сплачено, грн", "remaining" to "Залишилось, грн", "planned" to "План ЄІБ, %",
            "factual" to "Факт ЄІБ, %", "compliance" to "Відповідність частки ЄІБ"
        ) else mapOf(
            "code" to "Subproject code", "total" to "Total cost, UAH", "eib" to "EIB financing, UAH",
            "local" to "Local co-financing, UAH", "progress" to "Paid and in progress, UAH",
            "paid" to "Paid, UAH", "remaining" to "Remaining, UAH", "planned" to "Planned EIB, %",
            "factual" to "Actual EIB, %", "compliance" to "EIB share compliance"
        )
        operator fun get(key: String) = values.getValue(key)
    }
}

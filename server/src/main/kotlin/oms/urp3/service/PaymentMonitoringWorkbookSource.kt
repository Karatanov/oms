package oms.urp3.service

import java.util.Locale
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import com.google.auth.oauth2.ServiceAccountCredentials
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.DateUtil
import org.apache.poi.ss.usermodel.Row
import org.apache.poi.ss.usermodel.WorkbookFactory
import org.apache.poi.ss.usermodel.Workbook
import org.apache.poi.EncryptedDocumentException
import org.apache.poi.ooxml.POIXMLException
import org.apache.poi.util.RecordFormatException

/**
 * Reads the approved UR III SP Payment Monitoring workbook without turning its
 * aggregate rows into financial documents. The source contains cumulative
 * monitoring indicators, whereas OMS financial records remain individual acts
 * and payments.
 */
object PaymentMonitoringWorkbookSource {
    private val SOURCE_FILE_ID = GoogleDriveImportTarget.PAYMENTS.fileId
    private const val XLSX_MIME_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    data class Item(
        val code: String,
        val totalInvestmentUah: Double?,
        val eibInvestmentUah: Double?,
        val localCoFinancingUah: Double?,
        val paidAndInProgressUah: Double?,
        val paidUah: Double?,
        val remainingUah: Double?,
        val plannedEibSharePct: Double?,
        val factualEibSharePct: Double?,
        val eibShareCompliance: String?
    )

    /** One real payment from a dated monthly worksheet in the approved book. */
    data class Transaction(
        val sourceReference: String,
        val code: String,
        val batchId: Int?,
        val paymentDate: java.time.LocalDate,
        val amountUah: Double,
        val amountEur: Double?,
        val sourceSheet: String
    )

    data class WorkbookData(
        val items: List<Item>,
        val transactions: List<Transaction>,
        /** Exact source aggregate from UR III UAH Payment Dashboard!E4. */
        val dashboardAmountPaidTotalUah: Double? = null
    )

    /**
     * The first release deliberately uses a versioned bundled snapshot. The
     * source sheet is private and its public XLSX URL returns 401 to the OMS
     * server, so a live request would leave the screen empty for users.
     */
    fun bundledSnapshot(): List<Item> {
        val csv = checkNotNull(javaClass.classLoader.getResourceAsStream(RESOURCE_PATH)) {
            "The bundled UR III payment monitoring snapshot is missing."
        }.bufferedReader(Charsets.UTF_8).use { it.readText() }
        return parseCsv(csv)
    }

    /** Parses an administrator-uploaded copy of the approved source workbook. */
    fun parseWorkbook(bytes: ByteArray): List<Item> = parseWorkbookData(bytes).items

    /**
     * Reads both the cumulative SP register and the dated payment rows.  The
     * two are deliberately kept separate: a monthly payment is evidence for
     * charts, not an OMS financial document.
     */
    fun parseWorkbookData(bytes: ByteArray): WorkbookData {
        openWorkbook(bytes).use { workbook ->
            val sheet = workbook.getSheet(SHEET_NAME)
                ?: throw IllegalArgumentException("The workbook has no '$SHEET_NAME' sheet.")
            val headerIndex = (sheet.firstRowNum..sheet.lastRowNum).firstOrNull { index ->
                workbookHeaders(sheet.getRow(index)).containsKey("id")
            } ?: throw IllegalArgumentException("The workbook has no ID header on '$SHEET_NAME'.")
            val headers = workbookHeaders(sheet.getRow(headerIndex))
            requireHeaders(headers)
            val items = (headerIndex + 1..sheet.lastRowNum).mapNotNull { index ->
                val row = sheet.getRow(index) ?: return@mapNotNull null
                val code = workbookText(row, headers.getValue("id")).trim()
                if (code.isBlank() || code.equals("TOTAL", true) || code.equals("TOTAL:", true)) return@mapNotNull null
                item(
                    code = code,
                    number = { heading -> headers[heading]?.let { column ->
                        val number = workbookNumber(row, column, percentage = heading.endsWith(", %"))
                        if (heading.endsWith(", %")) {
                            val cell = row.getCell(column)
                            val numeric = cell != null && (cell.cellType == CellType.NUMERIC ||
                                cell.cellType == CellType.FORMULA && cell.cachedFormulaResultType == CellType.NUMERIC)
                            oms.urp3.excelPercentagePoints(number, numeric && cell.cellStyle.dataFormatString.contains('%'))
                        } else number
                    } },
                    text = { heading -> headers[heading]?.let { workbookText(row, it).trim().takeIf(String::isNotBlank) } }
                )
            }.filter(::hasIndicator)
            return WorkbookData(
                items = items,
                transactions = paymentTransactions(workbook),
                dashboardAmountPaidTotalUah = dashboardAmountPaidTotalUah(workbook)
            )
        }
    }

    private fun openWorkbook(bytes: ByteArray): Workbook = try {
        WorkbookFactory.create(ByteArrayInputStream(bytes))
    } catch (failure: Exception) {
        // POI uses checked IO and several runtime exceptions for invalid files.
        // Normalize only file-opening failures, before parsing or replacement;
        // database/programming failures must not be relabelled as bad uploads.
        when (failure) {
            is IOException, is IllegalArgumentException, is EncryptedDocumentException,
            is POIXMLException, is RecordFormatException -> throw IllegalArgumentException(
                "Файл пошкоджений, захищений паролем або не є книгою Excel. " +
                    "Завантажте нову копію XLS/XLSX. Збережені дані не змінено. / " +
                    "The file is damaged, password-protected or not an Excel workbook. " +
                    "Upload a fresh XLS/XLSX copy. Saved data was not changed.", failure)
            else -> throw failure
        }
    }

    /** E4 is the approved `Amount paid, Total UAH` dashboard indicator. */
    private fun dashboardAmountPaidTotalUah(workbook: org.apache.poi.ss.usermodel.Workbook): Double? {
        val sheet = workbook.getSheet("UR III UAH Payment Dashboard") ?: return null
        return sheet.getRow(3)?.getCell(4)?.let { cell ->
            when (cell.cellType) {
                CellType.NUMERIC -> cell.numericCellValue
                CellType.FORMULA -> if (cell.cachedFormulaResultType == CellType.NUMERIC) cell.numericCellValue
                    else parseNumber(workbookText(sheet.getRow(3), 4))
                else -> parseNumber(workbookText(sheet.getRow(3), 4))
            }
        }?.takeIf(Double::isFinite)
    }

    private fun paymentTransactions(workbook: org.apache.poi.ss.usermodel.Workbook): List<Transaction> = buildList {
        workbook.forEach { sheet ->
            if (!sheet.sheetName.contains("payments", ignoreCase = true)) return@forEach
            val headerIndex = (sheet.firstRowNum..sheet.lastRowNum).firstOrNull { index ->
                val headers = workbookHeaders(sheet.getRow(index))
                headers.containsKey("id") && headers.containsKey("date") && headers.containsKey("amount, uah")
            } ?: return@forEach
            val headers = workbookHeaders(sheet.getRow(headerIndex))
            for (rowIndex in headerIndex + 1..sheet.lastRowNum) {
                val row = sheet.getRow(rowIndex) ?: continue
                val code = headers["id"]?.let { workbookText(row, it).trim() }.orEmpty()
                if (code.isBlank() || code.equals("total", true) || code.equals("total:", true)) continue
                val date = headers["date"]?.let { workbookDate(row, it) } ?: continue
                val amountUah = headers["amount, uah"]?.let { workbookNumber(row, it) } ?: continue
                add(Transaction(
                    sourceReference = "${sheet.sheetName}:${rowIndex + 1}",
                    code = code,
                    batchId = headers["batch"]?.let { workbookNumber(row, it)?.toInt() },
                    paymentDate = date,
                    amountUah = amountUah,
                    amountEur = headers["estimated amount, eur"]?.let { workbookNumber(row, it) },
                    sourceSheet = sheet.sheetName
                ))
            }
        }
    }

    /**
     * Downloads the approved Google workbook using a service account when one
     * is configured. A custom URL stays anonymous, which makes it suitable for
     * a separately hosted approved XLSX snapshot.
     */
    internal fun downloadWorkbook(
        overrideUrl: String? = System.getenv("PAYMENT_MONITORING_SOURCE_URL")?.trim()?.takeIf(String::isNotBlank),
        credentialsPath: String? = System.getenv("GOOGLE_APPLICATION_CREDENTIALS")?.trim()?.takeIf(String::isNotBlank),
        accessToken: String? = null,
        readToken: (String) -> String = ::serviceAccountToken,
        openConnection: (URI) -> HttpURLConnection = { it.toURL().openConnection() as HttpURLConnection }
    ): ByteArray {
        val authenticated = overrideUrl == null && (credentialsPath != null || accessToken != null)
        val url = overrideUrl ?: "https://www.googleapis.com/drive/v3/files/$SOURCE_FILE_ID/export?mimeType=$XLSX_MIME_TYPE"
        try {
            val token = accessToken ?: if (authenticated) readToken(requireNotNull(credentialsPath)) else null
            val connection = openConnection(URI(url))
            try {
                connection.apply {
                    instanceFollowRedirects = !authenticated
                    connectTimeout = 15_000
                    readTimeout = 60_000
                    setRequestProperty("Accept", XLSX_MIME_TYPE)
                    token?.let { setRequestProperty("Authorization", "Bearer $it") }
                }
                require(connection.responseCode in 200..299) {
                    "Payment-monitoring workbook download failed (HTTP ${connection.responseCode}). Check Google Drive sharing or the source URL."
                }
                require(!connection.contentType.orEmpty().contains("text/html", ignoreCase = true)) {
                    "The payment-monitoring source returned a sign-in page instead of an XLSX workbook."
                }
                return connection.inputStream.use { input ->
                    val bytes = input.readBytes()
                    require(bytes.size >= 2 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4b.toByte()) {
                        "The payment-monitoring source did not return an XLSX workbook."
                    }
                    bytes
                }
            } finally {
                connection.disconnect()
            }
        } catch (error: IllegalArgumentException) {
            throw error
        } catch (_: Exception) {
            throw IllegalArgumentException("The approved payment-monitoring source is unavailable.")
        }
    }

    /** Uses the administrator's temporary Google OAuth token for one refresh. */
    internal fun downloadWithUserToken(accessToken: String): ByteArray =
        downloadWorkbook(accessToken = accessToken)

    internal fun parseCsv(csv: String): List<Item> {
        val rows = csv.lineSequence().filter(String::isNotBlank).map(::csvCells).toList()
        val headerIndex = rows.indexOfFirst { row -> headerMap(row).containsKey("id") }
        require(headerIndex >= 0) { "The payment monitoring snapshot has no ID header." }
        val headers = headerMap(rows[headerIndex])
        requireHeaders(headers)
        return rows.drop(headerIndex + 1).mapNotNull { row ->
            val code = cell(row, headers.getValue("id")).trim()
            if (code.isBlank() || code.equals("TOTAL", true) || code.equals("TOTAL:", true)) return@mapNotNull null
            item(code, { heading -> headers[heading]?.let { number(row, it, percentage = heading.endsWith(", %")) } }, { heading -> headers[heading]?.let { cell(row, it).trim().takeIf(String::isNotBlank) } })
        }.filter(::hasIndicator)
    }

    private fun item(code: String, number: (String) -> Double?, text: (String) -> String?) = Item(
        code = code,
        totalInvestmentUah = number("total investment cost, uah"),
        eibInvestmentUah = number("investment cost, uah (excl. local co-financing)"),
        localCoFinancingUah = number("local co-financing, uah"),
        paidAndInProgressUah = number("amount paid + in progress, total uah"),
        paidUah = number("amount paid, total uah"),
        remainingUah = number("remaining payment under sp, uah"),
        plannedEibSharePct = number("eib share planned, %"),
        factualEibSharePct = number("eib share factual, %"),
        eibShareCompliance = text("eib share compliance")
    )

    private fun hasIndicator(item: Item) = item.totalInvestmentUah != null || item.paidAndInProgressUah != null || item.paidUah != null

    private fun requireHeaders(headers: Map<String, Int>) {
        setOf("id", "amount paid, total uah", "remaining payment under sp, uah").forEach { header ->
            require(headers.containsKey(header)) { "The payment monitoring workbook is missing '$header'." }
        }
    }

    private fun headerMap(row: List<String>): Map<String, Int> = buildMap {
        row.forEachIndexed { column, value ->
            value.trim().takeIf(String::isNotBlank)?.let { put(normalize(it), column) }
        }
    }

    private fun cell(row: List<String>, column: Int): String = row.getOrElse(column) { "" }

    private fun number(row: List<String>, column: Int?, percentage: Boolean = false): Double? = column?.let { index ->
        parseNumber(cell(row, index), percentage)
    }

    private fun workbookHeaders(row: Row?): Map<String, Int> = buildMap {
        row ?: return@buildMap
        for (index in row.firstCellNum.coerceAtLeast(0) until row.lastCellNum.coerceAtLeast(0)) {
            workbookText(row, index).trim().takeIf(String::isNotBlank)?.let { put(normalize(it), index) }
        }
    }

    private fun workbookText(row: Row, index: Int): String = row.getCell(index)?.let { cell ->
        when (cell.cellType) {
            CellType.FORMULA -> when (cell.cachedFormulaResultType) {
                CellType.NUMERIC -> DATA_FORMATTER.formatRawCellContents(cell.numericCellValue, cell.cellStyle.dataFormat.toInt(), cell.cellStyle.dataFormatString)
                CellType.STRING -> cell.stringCellValue
                else -> ""
            }
            else -> DATA_FORMATTER.formatCellValue(cell)
        }
    }.orEmpty()

    private fun workbookNumber(row: Row, index: Int, percentage: Boolean = false): Double? = row.getCell(index)?.let { cell ->
        when (cell.cellType) {
            CellType.NUMERIC -> cell.numericCellValue
            CellType.FORMULA -> if (cell.cachedFormulaResultType == CellType.NUMERIC) cell.numericCellValue else parseNumber(workbookText(row, index), percentage)
            else -> parseNumber(workbookText(row, index), percentage)
        }
    }?.also { value ->
        require(value.isFinite()) { "Non-finite number at ${row.sheet.sheetName}!${row.getCell(index).address}." }
    }

    private fun workbookDate(row: Row, index: Int): java.time.LocalDate? = row.getCell(index)?.let { cell ->
        when {
            cell.cellType == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell) ->
                cell.localDateTimeCellValue.toLocalDate()
            cell.cellType == CellType.FORMULA && cell.cachedFormulaResultType == CellType.NUMERIC && DateUtil.isCellDateFormatted(cell) ->
                cell.localDateTimeCellValue.toLocalDate()
            else -> parsePaymentWorkbookDate(workbookText(row, index))
        }
    }

    private fun parseNumber(value: String, percentage: Boolean = false): Double? {
        val decimal = normalizeSourceNumericText(value.trim().removeSuffix("%"), percentage)
            ?: throw IllegalArgumentException("Invalid mixed numeric separators in payment source: '$value'.")
        if (decimal.isBlank()) return null
        return decimal.toDoubleOrNull().also {
            require(it == null || it.isFinite()) { "Non-finite numeric value in payment source: '$value'." }
        }
    }

    /** Minimal RFC-4180 compatible reader for the quoted CSV snapshot. */
    private fun csvCells(line: String): List<String> {
        val values = mutableListOf<String>()
        val value = StringBuilder()
        var quoted = false
        var index = 0
        while (index < line.length) {
            when (val char = line[index]) {
                '"' -> if (quoted && line.getOrNull(index + 1) == '"') { value.append(char); index++ } else quoted = !quoted
                ',' -> if (quoted) value.append(char) else { values += value.toString(); value.clear() }
                else -> value.append(char)
            }
            index++
        }
        values += value.toString()
        return values
    }

    private fun normalize(value: String): String = value.replace(Regex("\\s+"), " ").trim().lowercase(Locale.US)

    private const val RESOURCE_PATH = "payment-monitoring/ur-iii-sp-payment-monitoring.csv"
    private const val SHEET_NAME = "UR III SP Payment Monitoring"
    private val DATA_FORMATTER = DataFormatter(Locale.US)

    private fun serviceAccountToken(path: String): String = try {
        File(path).inputStream().use {
            ServiceAccountCredentials.fromStream(it)
                .createScoped(listOf("https://www.googleapis.com/auth/drive.readonly"))
                .refreshAccessToken().tokenValue
        }
    } catch (_: Exception) {
        throw IllegalArgumentException("Google Drive authentication failed. Check GOOGLE_APPLICATION_CREDENTIALS.")
    }
}

private val paymentSourceUsDateFormat = java.time.format.DateTimeFormatter
    .ofPattern("M/d/uuuu", Locale.US).withResolverStyle(java.time.format.ResolverStyle.STRICT)

/** Approved monthly sheets mix Excel dates, ISO and US month/day/year text.
 * Do not extract dates from "Sent for payment ...": those are not paid rows.
 */
internal fun parsePaymentWorkbookDate(value: String): java.time.LocalDate? {
    val text = value.trim()
    // Consume the whole field: a valid ISO prefix followed by a status is not proof of payment.
    val timestamp = if (text.getOrNull(10) == ' ') text.replaceRange(10, 11, "T") else text
    return runCatching { java.time.LocalDate.parse(text, java.time.format.DateTimeFormatter.ISO_DATE) }.getOrNull()
        ?: runCatching { java.time.LocalDate.parse(text, paymentSourceUsDateFormat) }.getOrNull()
        ?: runCatching {
            java.time.LocalDate.from(java.time.format.DateTimeFormatter.ISO_DATE_TIME.parse(timestamp))
        }.getOrNull()
}

/** Handles both plain `CODE_TS` and contract-row `CODE_TS$1` identifiers. */
internal fun String.paymentMonitoringContractType(): String? = substringBefore('$')
    .substringAfterLast('_')
    .trim()
    .uppercase()
    .takeIf { it in setOf("W", "TS", "CSC") }

/** Returns the owning subproject code, omitting an optional lot and contract suffix. */
internal fun String.paymentMonitoringSubprojectCode(): String = oms.urp3.paymentSubprojectKey(this)

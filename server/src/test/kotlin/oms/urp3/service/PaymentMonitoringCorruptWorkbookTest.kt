package oms.urp3.service

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import oms.urp3.repository.PaymentMonitoringRepository
import oms.urp3.repository.PaymentMonitoringSnapshot
import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.poifs.crypt.EncryptionInfo
import org.apache.poi.poifs.crypt.EncryptionMode
import org.apache.poi.poifs.filesystem.POIFSFileSystem
import org.apache.poi.ss.usermodel.Workbook
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PaymentMonitoringCorruptWorkbookTest {
    private fun workbook(workbook: Workbook = XSSFWorkbook()): ByteArray = ByteArrayOutputStream().use { output ->
        workbook.use {
            it.createSheet("UR III SP Payment Monitoring").apply {
                createRow(0).apply {
                    createCell(0).setCellValue("ID")
                    createCell(1).setCellValue("Amount paid, Total UAH")
                    createCell(2).setCellValue("Remaining payment under SP, UAH")
                }
                createRow(1).apply {
                    createCell(0).setCellValue("DM08_01")
                    createCell(1).setCellValue(21000.0)
                    createCell(2).setCellValue(63000.0)
                }
            }
            it.write(output)
        }
        output.toByteArray()
    }

    private fun invalidXmlWorkbook(): ByteArray {
        val output = ByteArrayOutputStream()
        ZipInputStream(ByteArrayInputStream(workbook())).use { input ->
            ZipOutputStream(output).use { zip ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    zip.putNextEntry(ZipEntry(entry.name))
                    if (entry.name == "xl/workbook.xml") zip.write("<workbook><broken".toByteArray())
                    else input.copyTo(zip)
                    zip.closeEntry()
                }
            }
        }
        return output.toByteArray()
    }

    private fun encryptedWorkbook(): ByteArray = POIFSFileSystem().use { fs ->
        val encryptor = EncryptionInfo(EncryptionMode.agile).encryptor
        encryptor.confirmPassword("test-only-password")
        encryptor.getDataStream(fs).use { it.write(workbook()) }
        ByteArrayOutputStream().use { output ->
            fs.writeFilesystem(output)
            output.toByteArray()
        }
    }

    private fun assertFriendlyFailure(bytes: ByteArray) {
        val failure = assertFailsWith<IllegalArgumentException> {
            PaymentMonitoringWorkbookSource.parseWorkbookData(bytes)
        }
        assertTrue(failure.message.orEmpty().contains("Збережені дані не змінено"))
        assertTrue(failure.message.orEmpty().contains("Upload a fresh XLS/XLSX copy"))
        assertNotNull(failure.cause)
    }

    @Test fun `non Excel bytes return actionable validation`() = assertFriendlyFailure("not a workbook".toByteArray())
    @Test fun `empty file returns actionable validation`() = assertFriendlyFailure(byteArrayOf())
    @Test fun `truncated XLSX returns actionable validation`() = assertFriendlyFailure(workbook().copyOf(100))
    @Test fun `corrupt workbook XML returns actionable validation`() = assertFriendlyFailure(invalidXmlWorkbook())
    @Test fun `password protected workbook returns actionable validation`() = assertFriendlyFailure(encryptedWorkbook())

    @Test fun `valid XLSX and XLS still parse normally`() {
        for (bytes in listOf(workbook(), workbook(HSSFWorkbook()))) {
            val row = PaymentMonitoringWorkbookSource.parseWorkbookData(bytes).items.single()
            assertEquals("DM08_01", row.code)
            assertEquals(21000.0, row.paidUah)
        }
    }

    @Test fun `wrong workbook schema retains its specific validation message`() {
        val bytes = ByteArrayOutputStream().use { output ->
            XSSFWorkbook().use { it.createSheet("Wrong sheet"); it.write(output) }
            output.toByteArray()
        }
        val failure = assertFailsWith<IllegalArgumentException> { PaymentMonitoringWorkbookSource.parseWorkbookData(bytes) }
        assertEquals("The workbook has no 'UR III SP Payment Monitoring' sheet.", failure.message)
    }

    @Test fun `corrupt uploads preserve persisted rows transactions totals and cached snapshot`() {
        val saved = PaymentMonitoringSnapshot(LocalDateTime.of(2026, 1, 1, 0, 0),
            listOf(PaymentMonitoringWorkbookSource.Item("DM08_01", 105000.0, 84000.0, 21000.0,
                22000.0, 21000.0, 63000.0, 80.0, 80.0, "OK")),
            listOf(PaymentMonitoringWorkbookSource.Transaction("fixture:1", "DM08_01_W", 8,
                LocalDate.of(2026, 1, 5), 21000.0, 420.0, "UR III Payments")), 21000.0)
        var writes = 0
        val repository = object : PaymentMonitoringRepository {
            override fun findSnapshot() = saved
            override fun replaceAll(items: List<PaymentMonitoringWorkbookSource.Item>,
                transactions: List<PaymentMonitoringWorkbookSource.Transaction>,
                dashboardAmountPaidTotalUah: Double?, updatedAt: LocalDateTime): PaymentMonitoringSnapshot {
                writes++
                error("Invalid upload must never reach replacement")
            }
        }
        val service = PaymentMonitoringService(repository)
        val cached = service.currentIfAvailable()
        for (bytes in listOf("not a workbook".toByteArray(), byteArrayOf(), workbook().copyOf(100),
            invalidXmlWorkbook(), encryptedWorkbook())) {
            assertFailsWith<IllegalArgumentException> { service.importWorkbook(bytes) }
            assertSame(cached, service.currentIfAvailable())
            assertSame(saved, repository.findSnapshot())
            assertEquals(0, writes)
        }
    }
}

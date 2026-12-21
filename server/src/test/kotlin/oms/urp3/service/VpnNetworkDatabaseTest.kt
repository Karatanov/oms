package oms.urp3.service

import java.io.File
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue

class VpnNetworkDatabaseTest {
    private val clock = Clock.fixed(Instant.parse("2026-12-21T12:00:00Z"), ZoneOffset.UTC)
    private fun database(date: String = "2026-12-21", ranges: String = "8.8.8.0/24\n2001:4860::/32"): VpnNetworkDatabase {
        val file = Files.createTempFile("oms-vpn-", ".txt").toFile()
        return try {
            file.writeText("# OMS known VPN snapshot=$date\n$ranges\n")
            VpnNetworkDatabase(file, clock)
        } finally { file.delete() }
    }

    @Test fun matchesBothFamiliesAndBoundaryAddressesWithoutDns() {
        val db = database()
        assertTrue(db.available)
        assertEquals("2026-12-21", db.buildDate)
        for (ip in listOf("8.8.8.0", "8.8.8.255", "2001:4860::", "2001:4860:ffff:ffff:ffff:ffff:ffff:ffff")) {
            assertEquals(true, db.indication(ip), ip)
        }
        for (ip in listOf("8.8.7.255", "8.8.9.0", "2001:4861::", "1.1.1.1")) {
            assertEquals(false, db.indication(ip), ip)
        }
    }
    @Test fun invalidPrivateAndUnknownAddressesAreNotNegativeVerdicts() {
        val db = database()
        for (ip in listOf(null, "", "localhost", "1.1.1.1:443", "127.0.0.1", "10.0.0.1", "172.18.0.2",
            "192.168.1.1", "100.64.0.1", "::1", "fd00::1", "fe80::1")) assertNull(db.indication(ip), ip)
    }
    @Test fun overlappingAndUnsortedRangesDoNotHideParentCoverage() {
        val db = database(ranges = "8.8.8.128/25\n8.8.8.0/24\n8.8.8.64/26\n2001:4860:1::/48\n2001:4860::/32")
        assertEquals(true, db.indication("8.8.8.250"))
        assertEquals(true, db.indication("2001:4860:ffff::1"))
    }
    @Test fun staleFutureMissingOrCorruptDataAreUnknown() {
        for (db in listOf(database("2026-09-21"), database("2026-12-22"), database("invalid"),
            database(ranges = "8.8.8.0/24"), database(ranges = "8.8.8.1/24\n2001:4860::/32"),
            database(ranges = "0.0.0.0/0\n2001:4860::/32"), database(ranges = "bad data\n2001:4860::/32"),
            VpnNetworkDatabase(File("missing-vpn-file-${System.nanoTime()}"), clock))) {
            assertFalse(db.available)
            assertNull(db.indication("8.8.8.8"))
        }
        assertTrue(database("2026-09-22").available) // Exactly 90 days is accepted.
    }
    @Test fun packagedPinnedSnapshotLoadsWithRealIpv4AndIpv6Ranges() {
        val path = System.getenv("OMS_VPN_TEST_DATABASE")
        assumeTrue("Set OMS_VPN_TEST_DATABASE to test the pinned integration snapshot", !path.isNullOrBlank())
        val db = VpnNetworkDatabase(File(path!!), clock)
        assertTrue(db.available)
        assertEquals(true, db.indication("2.26.8.1"))
        assertEquals(true, db.indication("2001:550:1d05::1"))
        assertNull(db.indication("172.18.0.2"))
    }
}

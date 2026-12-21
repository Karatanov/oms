package oms.urp3.service

import java.io.File
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GeoIpCountryDatabaseTest {
    @Test fun missingOrInvalidDatabaseIsExplicitlyUnavailable() {
        GeoIpCountryDatabase(File("does-not-exist-geoip.mmdb")).use { db ->
            assertFalse(db.available); assertNull(db.countryCode("8.8.8.8"))
        }
        val file = File.createTempFile("oms-invalid-geoip-", ".mmdb")
        try {
            file.writeText("not an MMDB database")
            GeoIpCountryDatabase(file).use { assertFalse(it.available) }
        } finally { file.delete() }
    }

    @Test fun pinnedCountryDatabaseSupportsIpv4Ipv6AndLocalizedNames() {
        val path = System.getenv("OMS_GEOIP_TEST_DATABASE")
        assumeTrue("Set OMS_GEOIP_TEST_DATABASE to run real-database integration checks", path != null)
        assertTrue(File(path!!).isFile, "The configured integration-test database must exist")
        GeoIpCountryDatabase(File(path)).use { db ->
            assertTrue(db.available); assertTrue(!db.buildDate.isNullOrBlank())
            assertEquals("US", db.countryCode("8.8.8.8"))
            // The pinned December provider snapshot maps this IPv6 address to
            // CA. Preserve the dataset result, not an assumption about its ISP.
            assertEquals("CA", db.countryCode("2001:4860:4860::8888"))
            assertEquals("United States", db.countryName("8.8.8.8", true))
            assertTrue(!db.countryName("8.8.8.8", false).isNullOrBlank())
            for (ip in listOf("127.0.0.1", "10.0.0.2", "172.18.0.2", "192.168.0.1", "::1", "fd00::1", "169.254.1.1", "100.64.0.1", "203.0.113.1", "example.com")) {
                assertNull(db.countryCode(ip), ip)
            }
        }
    }
}

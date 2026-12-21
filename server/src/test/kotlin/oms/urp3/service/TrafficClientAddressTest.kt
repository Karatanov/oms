package oms.urp3.service

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TrafficClientAddressTest {
    private val proxies = listOf("172.16.0.0/12", "10.0.0.0/8", "fc00::/7").map { TrafficProxyRange.parse(it)!! }

    @Test fun directRequestsCannotSpoofTheirIpWithAHeader() {
        assertEquals("8.8.8.8", trafficClientIp("8.8.8.8", "1.1.1.1", proxies))
        assertEquals("172.18.0.2", trafficClientIp("172.18.0.2", "8.8.8.8", emptyList()))
    }
    @Test fun trustedTraefikChainStopsAtTheFirstUntrustedHopFromTheRight() {
        assertEquals("8.8.8.8", trafficClientIp("172.18.0.2", "1.1.1.1, 8.8.8.8", proxies))
        assertEquals("8.8.8.8", trafficClientIp("172.18.0.2", "1.1.1.1, 8.8.8.8, 10.0.0.2", proxies))
        assertEquals(trafficIpLiteral("2001:4860:4860::8888")!!.hostAddress,
            trafficClientIp("fd00::2", "2001:4860:4860::8888", proxies))
    }
    @Test fun invalidOrExcessiveForwardingDataFailsClosedToThePeer() {
        for (value in listOf("8.8.8.8, example.com", "8.8.8.8:443", "8.8.8.8,", "8.8.8.8,".repeat(21), "x".repeat(1100))) {
            assertEquals("172.18.0.2", trafficClientIp("172.18.0.2", value, proxies))
        }
    }
    @Test fun numericParserRejectsHostnamesAndAmbiguousFormsWithoutDns() {
        for (value in listOf("localhost", "example.com", "2130706433", "127.1", "256.1.1.1", "[::1]", "fe80::1%eth0", "", "1.2.3.-1")) {
            assertNull(trafficIpLiteral(value), value)
        }
        assertNull(TrafficProxyRange.parse("0.0.0.0/0"))
        assertNull(TrafficProxyRange.parse("10.0.0.0/99"))
    }
}

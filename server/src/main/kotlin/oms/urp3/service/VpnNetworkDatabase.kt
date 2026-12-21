package oms.urp3.service

import java.io.File
import java.math.BigInteger
import java.time.Clock
import java.time.LocalDate
import org.slf4j.LoggerFactory

/** Offline reputation signal only; never used for authentication or access control. */
internal class VpnNetworkDatabase(file: File, private val clock: Clock = Clock.systemUTC()) {
    private data class Interval(val first: BigInteger, val last: BigInteger)
    private data class Snapshot(val date: LocalDate, val ipv4: List<Interval>, val ipv6: List<Interval>)
    private val snapshot = runCatching {
        require(file.length() in 1..4L * 1024 * 1024) { "Missing/oversized VPN database" }
        val lines = file.readLines(Charsets.UTF_8)
        require(lines.size in 3..200_000)
        val header = "# OMS known VPN snapshot="
        require(lines.first().startsWith(header))
        val date = LocalDate.parse(lines.first().removePrefix(header))
        val families = lines.drop(1).filter(String::isNotBlank).map { line ->
            val parts = line.split('/')
            require(parts.size == 2)
            val ip = requireNotNull(trafficIpLiteral(parts[0]))
            val bits = ip.address.size * 8
            val prefix = requireNotNull(parts[1].toIntOrNull()).also { require(it in 1..bits) }
            val first = BigInteger(1, ip.address)
            val mask = BigInteger.ONE.shiftLeft(bits - prefix).subtract(BigInteger.ONE)
            require(first.and(mask) == BigInteger.ZERO) { "Unaligned VPN range" }
            bits to Interval(first, first.add(mask))
        }.groupBy({ it.first }, { it.second })
        // Merge overlaps before binary search: a more-specific CIDR must not hide its parent.
        fun merged(bits: Int): List<Interval> {
            val result = mutableListOf<Interval>()
            for (range in requireNotNull(families[bits]).sortedBy { it.first }) {
                val previous = result.lastOrNull()
                if (previous != null && range.first <= previous.last.add(BigInteger.ONE)) {
                    result[result.lastIndex] = Interval(previous.first, maxOf(previous.last, range.last))
                } else result.add(range)
            }
            return result
        }
        Snapshot(date, merged(32), merged(128))
    }.onFailure {
        LoggerFactory.getLogger(javaClass).warn("Local VPN database is unavailable: {}", it.javaClass.simpleName)
    }.getOrNull()

    val buildDate: String? get() = snapshot?.date?.toString()
    val available: Boolean get() = snapshot?.date?.let { date ->
        val today = LocalDate.now(clock)
        !date.isAfter(today) && !date.isBefore(today.minusDays(90))
    } ?: false

    /** null means uncheckable, false means no list match, NOT "VPN absent". */
    fun indication(ip: String?): Boolean? {
        if (!available) return null
        val address = trafficIpLiteral(ip)?.takeIf(::publicGeoIpAddress) ?: return null
        val ranges = if (address.address.size == 4) snapshot!!.ipv4 else snapshot!!.ipv6
        val value = BigInteger(1, address.address)
        var low = 0
        var high = ranges.lastIndex
        while (low <= high) {
            val middle = (low + high).ushr(1)
            val range = ranges[middle]
            when {
                value < range.first -> high = middle - 1
                value > range.last -> low = middle + 1
                else -> return true
            }
        }
        return false
    }
}

internal object VpnNetworks {
    val current by lazy { VpnNetworkDatabase(File(System.getenv("OMS_VPN_DATABASE") ?: "/opt/oms/vpn/networks.txt")) }
}

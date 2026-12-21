package oms.urp3.service

import com.maxmind.db.Reader
import java.io.Closeable
import java.io.File
import java.net.InetAddress
import java.util.Locale
import org.slf4j.LoggerFactory

/** Memory-mapped local country lookup; no HTTP request or DNS lookup per visitor. */
internal class GeoIpCountryDatabase(file: File) : Closeable {
    private val reader = runCatching {
        Reader(file).also { db ->
            if (!db.metadata.databaseType().contains("Country", ignoreCase = true)) {
                db.close(); error("Expected a country MMDB database")
            }
        }
    }.onFailure { LoggerFactory.getLogger(javaClass).warn("Local GeoIP country database is unavailable: {}", it.javaClass.simpleName) }.getOrNull()
    val available: Boolean get() = reader != null
    val buildDate: String? get() = reader?.metadata?.buildTime()?.toString()?.take(10)

    fun countryCode(ip: String?): String? {
        val address = trafficIpLiteral(ip)?.takeIf(::publicGeoIpAddress) ?: return null
        return runCatching {
            val result = reader?.get(address, Map::class.java)
            val country = result?.get("country") as? Map<*, *>
            (country?.get("iso_code") as? String)?.takeIf { it in Locale.getISOCountries() }
        }.getOrNull()
    }

    fun countryName(ip: String?, english: Boolean): String? = countryCode(ip)?.let {
        Locale.forLanguageTag("und-$it").getDisplayCountry(Locale.forLanguageTag(if (english) "en" else "uk"))
    }
    override fun close() { reader?.close() }
}

internal fun publicGeoIpAddress(ip: InetAddress): Boolean {
    if (ip.isAnyLocalAddress || ip.isLoopbackAddress || ip.isSiteLocalAddress || ip.isLinkLocalAddress || ip.isMulticastAddress) return false
    val b = ip.address.map { it.toInt() and 255 }
    return if (b.size == 16) (b[0] and 254) != 252 // IPv6 unique-local addresses.
    else !(b[0] == 0 || b[0] >= 240 || b[0] == 100 && b[1] in 64..127 ||
        b[0] == 192 && b[1] == 0 && b[2] in setOf(0, 2) ||
        b[0] == 198 && b[1] in 18..19 || b[0] == 198 && b[1] == 51 && b[2] == 100 ||
        b[0] == 203 && b[1] == 0 && b[2] == 113)
}

internal object GeoIpCountries {
    private val database = lazy { GeoIpCountryDatabase(File(System.getenv("OMS_GEOIP_DATABASE") ?: "/opt/oms/geoip/country.mmdb")) }
    fun current() = database.value
    fun close() { if (database.isInitialized()) database.value.close() }
}

package oms.urp3.service

import java.net.InetAddress

/** Numeric addresses only: never send an attacker-controlled hostname to DNS. */
internal fun trafficIpLiteral(raw: String?): InetAddress? {
    val text = raw?.trim()?.takeIf { it.isNotEmpty() && it.length <= 45 } ?: return null
    if (':' in text) {
        if (!text.all { it in "0123456789abcdefABCDEF:." }) return null
        return runCatching { InetAddress.getByName(text) }.getOrNull()
    }
    val bytes = text.split('.').takeIf { it.size == 4 }?.map { piece ->
        if (piece.isEmpty() || !piece.all(Char::isDigit)) return null
        piece.toIntOrNull()?.takeIf { it in 0..255 }?.toByte() ?: return null
    } ?: return null
    return InetAddress.getByAddress(bytes.toByteArray())
}

internal class TrafficProxyRange private constructor(private val address: ByteArray, private val prefix: Int) {
    fun contains(ip: InetAddress): Boolean {
        val candidate = ip.address
        if (address.size != candidate.size) return false
        return address.indices.all { index ->
            val bits = (prefix - index * 8).coerceIn(0, 8)
            val mask = if (bits == 0) 0 else (255 shl (8 - bits)) and 255
            (address[index].toInt() and mask) == (candidate[index].toInt() and mask)
        }
    }
    companion object {
        fun parse(raw: String): TrafficProxyRange? {
            val parts = raw.trim().split('/', limit = 2)
            val address = trafficIpLiteral(parts[0]) ?: return null
            val prefix = if (parts.size == 1) address.address.size * 8 else parts[1].toIntOrNull() ?: return null
            if (prefix !in 1..address.address.size * 8) return null
            return TrafficProxyRange(address.address, prefix)
        }
    }
}

/** Walk from the socket towards the client; never take a forged leftmost XFF value. */
internal fun trafficClientIp(peer: String?, forwarded: String?, trusted: List<TrafficProxyRange>): String? {
    val socket = trafficIpLiteral(peer) ?: return null
    if (trusted.none { it.contains(socket) } || forwarded.isNullOrBlank()) return socket.hostAddress
    if (forwarded.length > 1024) return socket.hostAddress
    val chain = forwarded.split(',')
    if (chain.size > 20) return socket.hostAddress
    val addresses = chain.map { trafficIpLiteral(it) ?: return socket.hostAddress }
    return addresses.asReversed().firstOrNull { ip -> trusted.none { it.contains(ip) } }?.hostAddress ?: socket.hostAddress
}

internal object TrafficClientAddresses {
    private val trusted = System.getenv("OMS_TRUSTED_PROXY_CIDRS").orEmpty().split(',').mapNotNull(TrafficProxyRange::parse)
    fun resolve(peer: String?, forwarded: String?) = trafficClientIp(peer, forwarded, trusted)
}

package io.nekohasekai.sagernet.kombain

/**
 * DNS endpoints used by the VPN.
 *
 * [BOOTSTRAP] is the only resolver allowed to leave the tunnel, and only to learn the
 * proxy server's own address. [DIRECT] and [REMOTE] are IP DoH URLs so their names are
 * not looked up on the carrier network. User-facing "direct" DNS then goes through the tunnel.
 */
object TunnelDns {
    const val BOOTSTRAP = "https://1.1.1.1/dns-query"
    const val DIRECT = "https://1.0.0.1/dns-query"
    const val REMOTE = "https://1.1.1.1/dns-query"
    const val LEGACY_DIRECT = "https://223.5.5.5/dns-query"
    const val LEGACY_REMOTE = "https://dns.google/dns-query"

    fun directAddress(stored: String): String =
        if (stored.trim() == LEGACY_DIRECT) DIRECT else stored.trim()

    fun remoteAddress(stored: String): String =
        if (stored.trim() == LEGACY_REMOTE) REMOTE else stored.trim()

    fun hostOf(url: String): String {
        val rest = url.substringAfter("://", url).substringBefore("/")
        return rest.substringBefore(":").removePrefix("[").removeSuffix("]").trim()
    }

    /** `direct` leaves the tunnel. Null means the default outbound, which is the proxy. */
    fun detourFor(tag: String): String? = when (tag) {
        "dns-bootstrap", "dns-local" -> "direct"
        else -> null
    }

    fun hostIsIp(url: String): Boolean {
        val host = hostOf(url)
        if (host.isEmpty()) return false
        if (host.contains(":")) {
            return host.all { it.isDigit() || it == ':' || it in 'a'..'f' || it in 'A'..'F' }
        }
        val parts = host.split(".")
        return parts.size == 4 && parts.all { part -> part.toIntOrNull() in 0..255 }
    }
}

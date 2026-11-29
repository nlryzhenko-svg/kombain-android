package io.nekohasekai.sagernet.kombain

/** IPv6 is always captured by the VPN. When the user turns it off, egress is rejected. */
object Ipv6Policy {
    fun route(bypassLan: Boolean): Pair<String, Int> =
        if (bypassLan) "2000::" to 3 else "::" to 0

    fun rejectEgressWhenDisabled(ipv6Disabled: Boolean): Boolean = ipv6Disabled
}

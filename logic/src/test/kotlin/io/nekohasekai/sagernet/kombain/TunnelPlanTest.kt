package io.nekohasekai.sagernet.kombain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TunnelPlanTest {
    @Test
    fun legacyResolversMoveOffTheCarrier() {
        assertEquals(TunnelDns.DIRECT, TunnelDns.directAddress(TunnelDns.LEGACY_DIRECT))
        assertEquals(TunnelDns.REMOTE, TunnelDns.remoteAddress(TunnelDns.LEGACY_REMOTE))
        assertTrue(TunnelDns.hostIsIp(TunnelDns.directAddress(TunnelDns.LEGACY_DIRECT)))
        assertTrue(TunnelDns.hostIsIp(TunnelDns.remoteAddress(TunnelDns.LEGACY_REMOTE)))
        assertFalse(TunnelDns.hostIsIp("https://dns.google/dns-query"))
    }

    @Test
    fun userDnsStaysInTheTunnelAndBootstrapDoesNot() {
        assertNull(TunnelDns.detourFor("dns-direct"))
        assertNull(TunnelDns.detourFor("dns-remote"))
        assertEquals("direct", TunnelDns.detourFor("dns-bootstrap"))
        assertEquals("direct", TunnelDns.detourFor("dns-local"))
    }

    @Test
    fun ipv6IsCapturedAndRejectedWhenDisabled() {
        assertEquals("::" to 0, Ipv6Policy.route(bypassLan = false))
        assertEquals("2000::" to 3, Ipv6Policy.route(bypassLan = true))
        assertTrue(Ipv6Policy.rejectEgressWhenDisabled(true))
        assertFalse(Ipv6Policy.rejectEgressWhenDisabled(false))
    }

    @Test
    fun parsesVlessRealityAndXhttpMode() {
        val vless = ShareLink.parse(
            "vless://11111111-1111-1111-1111-111111111111@203.0.113.10:443" +
                "?encryption=none&flow=xtls-rprx-vision&security=reality&sni=example.com" +
                "&fp=firefox&pbk=PUB&sid=abcd&type=tcp#home"
        )
        assertEquals("vless", vless.scheme)
        assertEquals("203.0.113.10", vless.host)
        assertEquals(443, vless.port)
        assertEquals("reality", vless.query["security"])
        assertEquals("tcp", vless.query["type"])
        assertEquals("example.com", vless.query["sni"])

        val xhttp = ShareLink.parse(
            "vless://11111111-1111-1111-1111-111111111111@203.0.113.10:8443" +
                "?encryption=mlkem&security=reality&type=xhttp&mode=stream-one&path=%2Fsecret"
        )
        assertEquals("stream-one", xhttp.query["mode"])
        assertEquals("/secret", xhttp.query["path"])
        assertEquals("xhttp", xhttp.query["type"])
    }
}

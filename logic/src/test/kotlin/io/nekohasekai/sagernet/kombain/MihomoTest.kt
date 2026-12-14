package io.nekohasekai.sagernet.kombain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.File
import java.util.concurrent.TimeUnit

class MihomoTest {

    @Test
    fun newInstallDefaultsToMihomo() {
        assertEquals(EngineIds.GLOBAL_DEFAULT, "mihomo")
        val decision = resolveEngine(vless(), EngineIds.FOLLOW, EngineIds.GLOBAL_DEFAULT)
        assertEquals(ActiveEngine.MIHOMO, decision.engine)
        assertFalse(decision.fallback)
    }

    @Test
    fun explicitXrayMigratesToDefaultButCanBeRestored() {
        val migrated = migrateProfile(storedChoice = EngineIds.FOLLOW, explicitXray = true)
        assertEquals(EngineIds.FOLLOW, migrated.choice)
        assertTrue(migrated.canRestoreXray)
        val onMihomo = resolveEngine(vless().copy(explicitXray = true), migrated.choice, EngineIds.GLOBAL_DEFAULT)
        assertEquals(ActiveEngine.MIHOMO, onMihomo.engine)
        assertFalse(onMihomo.fallback)

        val restored = restoreXray(migrated)
        assertEquals(EngineIds.XRAY, restored.choice)
        assertFalse(restored.canRestoreXray)
        val onXray = resolveEngine(vless(), restored.choice, EngineIds.GLOBAL_DEFAULT)
        assertEquals(ActiveEngine.XRAY, onXray.engine)
        assertFalse(onXray.fallback)
    }

    @Test
    fun explicitProfileChoiceBeatsTheDefault() {
        assertEquals(ActiveEngine.SINGBOX, resolveEngine(vless(), EngineIds.SINGBOX, "mihomo").engine)
        assertEquals(ActiveEngine.XRAY, resolveEngine(vless(), EngineIds.XRAY, "mihomo").engine)
        assertEquals(ActiveEngine.MIHOMO, resolveEngine(vless(), EngineIds.MIHOMO, "xray").engine)
        val plain = migrateProfile(EngineIds.FOLLOW, explicitXray = false)
        assertFalse(plain.canRestoreXray)
        assertEquals(plain, restoreXray(plain))
    }

    @Test
    fun vlessRealityVisionYaml() {
        val yaml = buildMihomoYaml(vless(), 1080, 1)
        assertTrue(yaml.contains("mixed-port: 1080"))
        assertTrue(yaml.contains("mode: rule"))
        assertTrue(yaml.contains("log-level: warning"))
        assertTrue(yaml.contains("external-controller: \"\""))
        assertTrue(yaml.contains("dns-hijack: []"))
        assertTrue(yaml.contains("type: vless"))
        assertTrue(yaml.contains("flow: \"xtls-rprx-vision\""))
        assertTrue(yaml.contains("client-fingerprint: \"firefox\""))
        assertTrue(yaml.contains("public-key: \"PUBKEY\""))
        assertTrue(yaml.contains("short-id: \"abcd\""))
        assertTrue(yaml.contains("MATCH,proxy"))
        assertFalse(yaml.contains("tun:\n  enable: true"))
        assertFalse(yaml.contains("proxy-groups:"))
    }

    @Test
    fun vlessEncryptionAndXhttp() {
        val yaml = buildMihomoYaml(
            vless().copy(
                realityPublicKey = "",
                flow = "",
                network = "xhttp",
                path = "/xh",
                host = "cdn.example",
                encryption = "mlkem768x25519plus.native.xxx",
                xhttpMode = "stream-one",
                xhttpExtra = """{"xmux":{"maxConnections":"2","hMaxReusableSecs":"300-600"}}""",
                sni = "cdn.example",
            ),
            2000, 0,
        )
        assertTrue(yaml.contains("network: \"xhttp\""))
        assertTrue(yaml.contains("encryption: \"mlkem768x25519plus.native.xxx\""))
        assertTrue(yaml.contains("mode: \"stream-one\""))
        assertTrue(yaml.contains("max-connections: \"2\"") || yaml.contains("max-connections: 2"))
        assertTrue(yaml.contains("h-max-reusable-secs: \"300-600\""))
        assertTrue(yaml.contains("h-keep-alive-period: 20"))
        assertTrue(yaml.contains("log-level: silent"))
    }

    @Test
    fun kbsniBecomesLoadBalance() {
        val yaml = buildMihomoYaml(vless().copy(sniAlts = listOf("b.example", "c.example")), 1, 2)
        assertTrue(yaml.contains("name: \"p0\""))
        assertTrue(yaml.contains("name: \"p1\""))
        assertTrue(yaml.contains("name: \"p2\""))
        assertTrue(yaml.contains("servername: \"example.com\""))
        assertTrue(yaml.contains("servername: \"b.example\""))
        assertTrue(yaml.contains("type: load-balance"))
        assertTrue(yaml.contains("strategy: round-robin"))
        assertTrue(yaml.contains("log-level: info"))
    }

    @Test
    fun vmessWsAndTrojanGrpc() {
        val vmess = buildMihomoYaml(
            MihomoProfile(
                kind = ProtocolKind.VMESS, server = "10.0.0.1", port = 443, uuid = UUID,
                encryption = "auto", alterId = 0, network = "ws", host = "h.example", path = "/v",
                sni = "h.example", fingerprint = "chrome", packetEncoding = 2,
            ),
            1, 3,
        )
        assertTrue(vmess.contains("type: vmess"))
        assertTrue(vmess.contains("network: \"ws\""))
        assertTrue(vmess.contains("cipher: \"auto\""))
        assertTrue(vmess.contains("packet-encoding: xudp"))
        assertTrue(vmess.contains("client-fingerprint: \"chrome\""))
        assertTrue(vmess.contains("log-level: debug"))

        val trojan = buildMihomoYaml(
            MihomoProfile(
                kind = ProtocolKind.TROJAN, server = "10.0.0.2", port = 443, password = "secret",
                network = "grpc", path = "svc", sni = "t.example", fingerprint = "safari",
            ),
            1, 4,
        )
        assertTrue(trojan.contains("type: trojan"))
        assertTrue(trojan.contains("network: \"grpc\""))
        assertTrue(trojan.contains("grpc-service-name: \"svc\""))
        assertTrue(trojan.contains("client-fingerprint: \"safari\""))
        assertFalse(trojan.contains("tls: true"))
    }

    @Test
    fun httpUpgradeAndRealityFingerprintFallback() {
        val yaml = buildMihomoYaml(
            vless().copy(network = "httpupgrade", path = "/up", host = "h", fingerprint = "ios"),
            1, 1,
        )
        assertTrue(yaml.contains("network: \"ws\""))
        assertTrue(yaml.contains("v2ray-http-upgrade: true"))
        assertTrue(yaml.contains("client-fingerprint: \"firefox\""))
    }

    @Test
    fun shadowsocksPluginsAndUnknownPluginFallback() {
        val obfs = buildMihomoYaml(
            MihomoProfile(
                kind = ProtocolKind.SHADOWSOCKS, server = "1.1.1.1", port = 8388,
                cipher = "chacha20-ietf-poly1305", password = "pw",
                plugin = "obfs-local;obfs=http;obfs-host=ex.com",
            ),
            1, 1,
        )
        assertTrue(obfs.contains("type: ss"))
        assertTrue(obfs.contains("plugin: obfs"))
        assertTrue(obfs.contains("mode: \"http\""))

        val v2 = buildMihomoYaml(
            MihomoProfile(
                kind = ProtocolKind.SHADOWSOCKS, cipher = "aes-128-gcm", password = "pw",
                plugin = "v2ray-plugin;mode=websocket;host=ex.com;path=/ws;tls=true",
            ),
            1, 1,
        )
        assertTrue(v2.contains("plugin: v2ray-plugin"))
        assertTrue(v2.contains("tls: true"))

        val bad = MihomoProfile(kind = ProtocolKind.SHADOWSOCKS, plugin = "kcptun;key=1", password = "pw", cipher = "aes-128-gcm")
        val decision = resolveEngine(bad, EngineIds.FOLLOW, "mihomo")
        assertEquals(ActiveEngine.SINGBOX, decision.engine)
        assertTrue(decision.fallback)
        assertTrue(decision.note.contains("kcptun"))
    }

    @Test
    fun hysteria2PortHopping() {
        val yaml = buildMihomoYaml(
            MihomoProfile(
                kind = ProtocolKind.HYSTERIA2, server = "203.0.113.5", port = 443,
                ports = "20000-21000", hopInterval = 3, password = "pw", obfs = "obfs-secret",
                sni = "hy.example", insecure = true,
            ),
            1, 1,
        )
        assertTrue(yaml.contains("type: hysteria2"))
        assertTrue(yaml.contains("ports: \"20000-21000\""))
        assertTrue(yaml.contains("hop-interval: \"5\""))
        assertTrue(yaml.contains("obfs: salamander"))
        assertTrue(yaml.contains("obfs-password: \"obfs-secret\""))
        assertTrue(yaml.contains("skip-cert-verify: true"))
        assertTrue(isPortRange("20000-21000"))
        assertFalse(isPortRange("443"))
        val decision = resolveEngine(
            MihomoProfile(
                kind = ProtocolKind.HYSTERIA2, server = "203.0.113.5", port = 443,
                ports = "20000-21000", password = "pw",
            ),
            EngineIds.FOLLOW, "mihomo",
        )
        assertEquals(ActiveEngine.SINGBOX, decision.engine)
        assertTrue(decision.fallback)
    }

    @Test
    fun hysteria1TuicAnytlsSocksHttpSshWireguardMieru() {
        val hy1 = buildMihomoYaml(
            MihomoProfile(kind = ProtocolKind.HYSTERIA, server = "203.0.113.8", port = 443, authStr = "auth", upMbps = 20, downMbps = 50, sni = "h"),
            1, 1,
        )
        assertTrue(hy1.contains("type: hysteria"))
        assertTrue(hy1.contains("auth-str: \"auth\""))
        assertTrue(hy1.contains("up: \"20 Mbps\""))

        val tuic = buildMihomoYaml(
            MihomoProfile(
                kind = ProtocolKind.TUIC, server = "203.0.113.9", port = 443, uuid = UUID, password = "pw",
                congestion = "bbr", udpRelayMode = "native", reduceRtt = true, sni = "t",
            ),
            1, 1,
        )
        assertTrue(tuic.contains("type: tuic"))
        assertTrue(tuic.contains("congestion-controller: \"bbr\""))
        assertTrue(tuic.contains("udp-relay-mode: \"native\""))
        assertTrue(tuic.contains("reduce-rtt: true"))

        val any = buildMihomoYaml(
            MihomoProfile(kind = ProtocolKind.ANYTLS, password = "pw", sni = "a.example", fingerprint = "chrome", alpn = listOf("h2")),
            1, 1,
        )
        assertTrue(any.contains("type: anytls"))
        assertTrue(any.contains("client-fingerprint: \"chrome\""))

        val socks = buildMihomoYaml(MihomoProfile(kind = ProtocolKind.SOCKS, socksVersion = 5, username = "u", password = "p", port = 1080), 1, 1)
        assertTrue(socks.contains("type: socks5"))

        val http = buildMihomoYaml(MihomoProfile(kind = ProtocolKind.HTTP, username = "u", password = "p", sni = "h.example", port = 443), 1, 1)
        assertTrue(http.contains("type: http"))
        assertTrue(http.contains("tls: true"))

        val ssh = buildMihomoYaml(
            MihomoProfile(
                kind = ProtocolKind.SSH, username = "root", password = "pw", port = 22,
                hostKeys = listOf("ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAITestKey"),
            ),
            1, 1,
        )
        assertTrue(ssh.contains("type: ssh"))
        assertTrue(ssh.contains("host-key:"))
        assertTrue(ssh.contains("ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAITestKey"))

        val wg = buildMihomoYaml(
            MihomoProfile(
                kind = ProtocolKind.WIREGUARD, server = "203.0.113.7", port = 51820,
                privateKey = "PRIV", peerPublicKey = "PUB", preSharedKey = "PSK",
                localAddresses = listOf("10.0.0.2/32", "fd00::2/128"), mtu = 1280, reserved = listOf(1, 2, 3),
            ),
            1, 1,
        )
        assertTrue(wg.contains("type: wireguard"))
        assertTrue(wg.contains("ip: \"10.0.0.2/32\""))
        assertTrue(wg.contains("ipv6: \"fd00::2/128\""))
        assertTrue(wg.contains("reserved: [1, 2, 3]"))
        assertFalse(wg.contains("amnezia"))

        val mieru = buildMihomoYaml(
            MihomoProfile(kind = ProtocolKind.MIERU, username = "u", password = "p", transport = "TCP", port = 2999),
            1, 1,
        )
        assertTrue(mieru.contains("type: mieru"))
        assertTrue(mieru.contains("transport: \"TCP\""))
    }

    @Test
    fun unsupportedProfilesFallBackToThePreviousEngine() {
        fun fell(profile: MihomoProfile, engine: ActiveEngine) {
            val d = resolveEngine(profile, EngineIds.FOLLOW, "mihomo")
            assertEquals(engine, d.engine, profile.kind.name)
            assertTrue(d.fallback, profile.kind.name)
            assertTrue(d.note.isNotBlank(), profile.kind.name)
        }
        fell(MihomoProfile(kind = ProtocolKind.WIREGUARD, amnezia = true), ActiveEngine.SINGBOX)
        fell(MihomoProfile(kind = ProtocolKind.SUDOKU), ActiveEngine.PLUGIN)
        fell(MihomoProfile(kind = ProtocolKind.NAIVE), ActiveEngine.PLUGIN)
        fell(MihomoProfile(kind = ProtocolKind.TROJAN_GO), ActiveEngine.PLUGIN)
        fell(MihomoProfile(kind = ProtocolKind.SHADOWTLS), ActiveEngine.SINGBOX)
        fell(MihomoProfile(kind = ProtocolKind.SOCKS, socksVersion = 4), ActiveEngine.SINGBOX)
        fell(MihomoProfile(kind = ProtocolKind.TUIC, tuicVersion = 4), ActiveEngine.SINGBOX)
        fell(MihomoProfile(kind = ProtocolKind.HYSTERIA, hyProtocol = "faketcp"), ActiveEngine.PLUGIN)
        fell(vless().copy(network = "quic"), ActiveEngine.XRAY)
        fell(vless().copy(mux = true), ActiveEngine.SINGBOX)
        fell(vless().copy(customJson = true), ActiveEngine.SINGBOX)
        fell(MihomoProfile(kind = ProtocolKind.SSH, privateKey = "not-a-pem"), ActiveEngine.SINGBOX)

        val xrayOnWg = resolveEngine(MihomoProfile(kind = ProtocolKind.WIREGUARD), EngineIds.XRAY, "mihomo")
        assertEquals(ActiveEngine.SINGBOX, xrayOnWg.engine)
        assertTrue(xrayOnWg.fallback)

        assertThrows<IllegalStateException> {
            buildMihomoYaml(MihomoProfile(kind = ProtocolKind.SUDOKU), 1, 1)
        }
    }

    @Test
    fun subscriptionTextCannotEscapeTheProxyMapping() {
        val injected = "firefox\nallow-lan: true\nexternal-controller: 0.0.0.0:9090"
        val yaml = buildMihomoYaml(
            vless().copy(realityPublicKey = "", fingerprint = injected, sni = "ex.com"),
            1080, 1,
        )
        assertTrue(yaml.lines().count { it.trim() == "allow-lan: false" } == 1)
        assertTrue(yaml.lines().none { it.trim() == "allow-lan: true" })
        assertTrue(yaml.contains("external-controller: \"\""))
        assertTrue(yaml.contains("client-fingerprint: \"firefox\\nallow-lan: true\\n"))

        val mode = buildMihomoYaml(
            vless().copy(
                realityPublicKey = "", network = "xhttp", path = "/", host = "h", sni = "h",
                xhttpMode = "auto\nallow-lan: true", encryption = "none",
                xhttpExtra = """{"xmux":{"evil\nallow-lan":"true"}}""",
            ),
            1, 1,
        )
        assertTrue(mode.lines().none { it.trim() == "allow-lan: true" })
        assertTrue(mode.contains("mode: \"auto\\nallow-lan: true\""))

        val plugin = buildMihomoYaml(
            MihomoProfile(
                kind = ProtocolKind.SHADOWSOCKS, cipher = "aes-128-gcm", password = "pw",
                plugin = "obfs-local;obfs=http\nallow-lan: true;obfs-host=ex.com",
            ),
            1, 1,
        )
        assertTrue(plugin.lines().none { it.trim() == "allow-lan: true" })

        val tuic = buildMihomoYaml(
            MihomoProfile(
                kind = ProtocolKind.TUIC, uuid = UUID, password = "pw",
                congestion = "bbr\nallow-lan: true", udpRelayMode = "native\nbind-address: 0.0.0.0",
            ),
            1, 1,
        )
        assertTrue(tuic.lines().none { it.trim() == "allow-lan: true" })
        assertTrue(tuic.lines().none { it.trim().startsWith("bind-address:") && it.contains("0.0.0.0") })
        assertTrue(tuic.contains("udp-relay-mode: \"native\\nbind-address: 0.0.0.0\""))

        val mieru = buildMihomoYaml(
            MihomoProfile(
                kind = ProtocolKind.MIERU, username = "u", password = "p",
                transport = "TCP\nallow-lan: true",
            ),
            1, 1,
        )
        assertTrue(mieru.lines().none { it.trim() == "allow-lan: true" })
        assertTrue(mieru.contains("transport: \"TCP\\nallow-lan: true\""))
    }

    @Test
    fun mihomoBinaryAcceptsEverySupportedSample() {
        val bin = System.getenv("MIHOMO_BIN") ?: return
        val samples = listOf(
            "vless" to vless().copy(realityPublicKey = REALITY_PUB, uuid = UUID),
            "xhttp" to vless().copy(
                realityPublicKey = "", flow = "", network = "xhttp", path = "/xh", host = "cdn.example",
                sni = "cdn.example", encryption = "none", uuid = UUID,
            ),
            "vmess" to MihomoProfile(kind = ProtocolKind.VMESS, server = "203.0.113.2", port = 443, uuid = UUID, encryption = "auto", network = "tcp"),
            "trojan" to MihomoProfile(kind = ProtocolKind.TROJAN, server = "203.0.113.3", port = 443, password = "secret", sni = "t.example"),
            "ss" to MihomoProfile(kind = ProtocolKind.SHADOWSOCKS, server = "203.0.113.4", port = 8388, cipher = "chacha20-ietf-poly1305", password = "pw"),
            "hy2" to MihomoProfile(kind = ProtocolKind.HYSTERIA2, server = "203.0.113.5", port = 443, ports = "20000-20100", password = "pw", sni = "hy.example", insecure = true),
            "tuic" to MihomoProfile(kind = ProtocolKind.TUIC, server = "203.0.113.6", port = 443, uuid = UUID, password = "pw", sni = "tuic.example", insecure = true),
            "anytls" to MihomoProfile(kind = ProtocolKind.ANYTLS, server = "203.0.113.7", port = 443, password = "pw", sni = "any.example", insecure = true),
            "socks" to MihomoProfile(kind = ProtocolKind.SOCKS, server = "203.0.113.8", port = 1080),
            "http" to MihomoProfile(kind = ProtocolKind.HTTP, server = "203.0.113.9", port = 8080),
            "ssh" to MihomoProfile(kind = ProtocolKind.SSH, server = "203.0.113.10", port = 22, username = "root", password = "pw"),
            "wg" to MihomoProfile(
                kind = ProtocolKind.WIREGUARD, server = "203.0.113.11", port = 51820,
                privateKey = WG_PRIV, peerPublicKey = WG_PUB, localAddresses = listOf("10.7.0.2/32"),
            ),
            "mieru" to MihomoProfile(kind = ProtocolKind.MIERU, server = "203.0.113.12", port = 2999, username = "user", password = "pw", transport = "TCP"),
            "hysteria1" to MihomoProfile(kind = ProtocolKind.HYSTERIA, server = "203.0.113.13", port = 443, authStr = "auth", sni = "h.example", insecure = true),
        )
        val dir = File("build/mihomo-samples").apply { mkdirs() }
        val failures = ArrayList<String>()
        for ((name, profile) in samples) {
            val file = File(dir, "$name.yaml")
            file.writeText(buildMihomoYaml(profile, 18000, 1))
            val home = File(dir, "$name-home").apply { mkdirs() }
            val proc = ProcessBuilder(bin, "-d", home.absolutePath, "-f", file.absolutePath, "-t")
                .redirectErrorStream(true)
                .start()
            val output = proc.inputStream.bufferedReader().readText()
            val ok = proc.waitFor(30, TimeUnit.SECONDS) && proc.exitValue() == 0
            if (!ok) failures += "$name\n$output"
        }
        assertTrue(failures.isEmpty(), failures.joinToString("\n---\n"))
    }

    private fun vless() = MihomoProfile(
        kind = ProtocolKind.VLESS,
        server = "203.0.113.10",
        port = 443,
        uuid = UUID,
        flow = "xtls-rprx-vision",
        network = "tcp",
        sni = "example.com",
        fingerprint = "firefox",
        realityPublicKey = "PUBKEY",
        realityShortId = "abcd",
    )

    companion object {
        const val UUID = "11111111-1111-4111-8111-111111111111"
        const val REALITY_PUB = "CrrQSjAG_YkHLwvM2M-7XkKJilgL5upBKCp0od0tLhE"
        const val WG_PRIV = "YMHh+h1mTqQ0iZjq0w6n4m2m0m2m0m2m0m2m0m2m0m0="
        const val WG_PUB = "YMHh+h1mTqQ0iZjq0w6n4m2m0m2m0m2m0m2m0m2m0m0="
    }
}

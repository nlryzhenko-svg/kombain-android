package io.nekohasekai.sagernet.kombain

/**
 * mihomo (Clash.Meta) as a local SOCKS engine behind sing-box.
 *
 * sing-box keeps the TUN. A profile that resolves to [ActiveEngine.MIHOMO] is
 * described by a minimal YAML: one proxy (or several, when a Reality profile
 * rotates masking names), a localhost mixed port, rule mode, no TUN and no DNS
 * hijack. Protocols mihomo cannot express fall back to the engine that used to
 * serve them.
 *
 * Pinned against MetaCubeX/mihomo v1.19.35 proxy fields.
 */
object EngineIds {
    const val FOLLOW = 0
    const val MIHOMO = 1
    const val XRAY = 2
    const val SINGBOX = 3

    /** Global default for new installs and for profiles that follow the default. */
    const val GLOBAL_DEFAULT = "mihomo"
}

enum class ActiveEngine {
    MIHOMO, XRAY, SINGBOX, PLUGIN;

    fun label(): String = when (this) {
        MIHOMO -> "mihomo"
        XRAY -> "Xray"
        SINGBOX -> "sing-box"
        PLUGIN -> "плагин"
    }
}

enum class ProtocolKind {
    VLESS, VMESS, TROJAN, SHADOWSOCKS, HYSTERIA, HYSTERIA2, TUIC, ANYTLS,
    SOCKS, HTTP, SSH, WIREGUARD, MIERU, SUDOKU,
    NAIVE, TROJAN_GO, SHADOWTLS, CONFIG, NEKO, CHAIN, UNKNOWN,
}

/**
 * Everything the converter needs from a DAK profile. Android beans are mapped
 * onto this in the app module; tests build it directly.
 */
data class MihomoProfile(
    val kind: ProtocolKind,
    val server: String = "127.0.0.1",
    val port: Int = 443,
    val sni: String = "",
    val alpn: List<String> = emptyList(),
    val insecure: Boolean = false,
    val fingerprint: String = "",
    val certificate: String = "",
    val ech: Boolean = false,
    val echConfig: String = "",
    val realityPublicKey: String = "",
    val realityShortId: String = "",
    val sniAlts: List<String> = emptyList(),
    val uuid: String = "",
    val flow: String = "",
    val encryption: String = "",
    val alterId: Int = 0,
    val network: String = "",
    val host: String = "",
    val path: String = "",
    val wsMaxEarlyData: Int = 0,
    val earlyDataHeaderName: String = "",
    val packetEncoding: Int = 0,
    val xhttpMode: String = "",
    val xhttpExtra: String = "",
    val password: String = "",
    val username: String = "",
    val cipher: String = "",
    val plugin: String = "",
    val udpOverTcp: Boolean = false,
    val ports: String = "",
    val hopInterval: Int = 0,
    val upMbps: Int = 0,
    val downMbps: Int = 0,
    val obfs: String = "",
    val hyProtocol: String = "udp",
    val auth: String = "",
    val authStr: String = "",
    val tuicVersion: Int = 5,
    val congestion: String = "",
    val udpRelayMode: String = "",
    val reduceRtt: Boolean = false,
    val disableSni: Boolean = false,
    val privateKey: String = "",
    val privateKeyPassphrase: String = "",
    /** OpenSSH host keys (`ssh-ed25519 AAAA…`). Empty means the profile had no pin. */
    val hostKeys: List<String> = emptyList(),
    val peerPublicKey: String = "",
    val preSharedKey: String = "",
    val localAddresses: List<String> = emptyList(),
    val mtu: Int = 0,
    val reserved: List<Int> = emptyList(),
    val amnezia: Boolean = false,
    val transport: String = "TCP",
    val socksVersion: Int = 5,
    val sudokuKey: String = "",
    val aead: String = "",
    val tableType: String = "",
    val paddingMin: Int = 0,
    val paddingMax: Int = 0,
    val pureDownlink: Boolean = true,
    val customTables: List<String> = emptyList(),
    val httpMask: String = "",
    val httpMaskTls: Boolean = false,
    val httpMaskHost: String = "",
    val httpMaskPath: String = "",
    val multiplex: String = "",
    val customJson: Boolean = false,
    val mux: Boolean = false,
    val explicitXray: Boolean = false,
)

data class EngineDecision(
    val engine: ActiveEngine,
    val requested: ActiveEngine,
    val fallback: Boolean,
    val note: String,
)

data class Migration(
    val choice: Int,
    val explicitXray: Boolean,
    val canRestoreXray: Boolean,
)

/**
 * Existing profiles follow the default engine, including ones where Xray was
 * switched on. [Migration.explicitXray] stays so that switch can be put back
 * in one tap.
 */
fun migrateProfile(storedChoice: Int, explicitXray: Boolean): Migration {
    val choice = when (storedChoice) {
        EngineIds.MIHOMO, EngineIds.XRAY, EngineIds.SINGBOX -> storedChoice
        else -> EngineIds.FOLLOW
    }
    return Migration(
        choice = choice,
        explicitXray = explicitXray,
        canRestoreXray = explicitXray && choice != EngineIds.XRAY,
    )
}

fun restoreXray(migration: Migration): Migration {
    if (!migration.explicitXray) return migration
    return migration.copy(choice = EngineIds.XRAY, canRestoreXray = false)
}

fun requestedEngine(choice: Int, globalDefault: String): ActiveEngine {
    val which = when (choice) {
        EngineIds.MIHOMO -> EngineIds.GLOBAL_DEFAULT
        EngineIds.XRAY -> "xray"
        EngineIds.SINGBOX -> "singbox"
        else -> globalDefault.ifBlank { EngineIds.GLOBAL_DEFAULT }
    }
    return when (which) {
        "xray" -> ActiveEngine.XRAY
        "singbox", "sing-box" -> ActiveEngine.SINGBOX
        else -> ActiveEngine.MIHOMO
    }
}

/** Why mihomo cannot carry this profile, or null when it can. */
fun mihomoBlocker(profile: MihomoProfile): String? {
    if (profile.customJson) return "свой JSON остаётся на sing-box"
    if (profile.mux) return "мультиплексирование sing-box"
    if (profile.amnezia) return "AmneziaWG остаётся на sing-box"
    return when (profile.kind) {
        ProtocolKind.NAIVE -> "Naive остаётся отдельным плагином"
        ProtocolKind.TROJAN_GO -> "Trojan-Go остаётся отдельным плагином"
        ProtocolKind.SUDOKU -> "Sudoku остаётся отдельным клиентом"
        ProtocolKind.SHADOWTLS -> "ShadowTLS остаётся на sing-box"
        ProtocolKind.CONFIG, ProtocolKind.NEKO, ProtocolKind.CHAIN, ProtocolKind.UNKNOWN ->
            "этот тип остаётся на прежнем движке"
        ProtocolKind.SOCKS -> if (profile.socksVersion < 5) "SOCKS4 остаётся на sing-box" else null
        ProtocolKind.TUIC -> if (profile.tuicVersion != 5) "TUIC v${profile.tuicVersion} остаётся на sing-box" else null
        ProtocolKind.HYSTERIA -> if (!profile.hyProtocol.equals("udp", true))
            "этот режим Hysteria остаётся на прежнем движке" else null
        ProtocolKind.SSH -> if (profile.privateKey.isNotBlank() && !profile.privateKey.contains("PRIVATE KEY"))
            "ключ SSH не в формате PEM — остаётся на sing-box" else null
        ProtocolKind.SHADOWSOCKS -> ssPluginBlocker(profile.plugin)
        ProtocolKind.VLESS, ProtocolKind.VMESS, ProtocolKind.TROJAN ->
            if (!transportSupported(profile.network)) "транспорт ${profile.network} остаётся на Xray" else null
        else -> null
    }
}

fun resolveEngine(profile: MihomoProfile, choice: Int, globalDefault: String): EngineDecision {
    val requested = requestedEngine(choice, globalDefault)
    val blocker = mihomoBlocker(profile)
    return when (requested) {
        ActiveEngine.MIHOMO -> {
            // A hop range cannot go through the single local mapping port, and dialing the
            // real addresses from mihomo re-enters the tunnel. sing-box already hops inside it.
            val why = blocker ?: if (isPortRange(profile.ports) &&
                (profile.kind == ProtocolKind.HYSTERIA || profile.kind == ProtocolKind.HYSTERIA2)
            ) "прыжки портов остаются на sing-box" else null
            if (why == null) {
                EngineDecision(ActiveEngine.MIHOMO, requested, false, "")
            } else {
                val previous = previousEngine(profile)
                EngineDecision(previous, requested, true, why)
            }
        }
        ActiveEngine.XRAY -> if (xraySupports(profile.kind)) {
            EngineDecision(ActiveEngine.XRAY, requested, false, "")
        } else {
            val previous = previousEngine(profile).let {
                if (it == ActiveEngine.XRAY) ActiveEngine.SINGBOX else it
            }
            EngineDecision(previous, requested, true, "Xray не умеет этот протокол — ${previous.label()}")
        }
        ActiveEngine.SINGBOX -> {
            val plugin = pluginKind(profile)
            if (plugin) EngineDecision(ActiveEngine.PLUGIN, requested, false, "")
            else EngineDecision(ActiveEngine.SINGBOX, requested, false, "")
        }
        ActiveEngine.PLUGIN -> EngineDecision(ActiveEngine.PLUGIN, requested, false, "")
    }
}

fun isPortRange(ports: String): Boolean {
    val s = ports.trim()
    if (s.isEmpty() || s.toIntOrNull() != null) return false
    return s.any { it == '-' || it == ',' || it == '/' || it == ':' }
}

/** App log level (none/warn/info/debug/trace) to a mihomo log level. */
fun mihomoLogLevel(appLevel: Int): String = when (appLevel) {
    0 -> "silent"
    1 -> "warning"
    2 -> "info"
    3 -> "debug"
    else -> "debug"
}

fun buildMihomoYaml(profile: MihomoProfile, listenPort: Int, appLogLevel: Int): String {
    val why = mihomoBlocker(profile)
    if (why != null) error(why)
    val names = realityNames(profile)
    val doc = YDoc()
    val root = YMap(doc, 0)
    root.numAlways("mixed-port", listenPort)
    root.str("bind-address", "127.0.0.1")
    root.raw("allow-lan", "false")
    root.raw("mode", "rule")
    root.raw("log-level", mihomoLogLevel(appLogLevel))
    root.raw("ipv6", "true")
    root.raw("find-process-mode", "off")
    root.raw("geo-auto-update", "false")
    root.strForce("external-controller", "")
    root.map("tun") {
        raw("enable", "false")
        raw("dns-hijack", "[]")
    }
    // Resolver for the proxy address only. No listener, so it does not hijack device DNS.
    root.map("dns") {
        raw("enable", "true")
        raw("ipv6", "true")
        raw("enhanced-mode", "normal")
        raw("use-hosts", "false")
        raw("use-system-hosts", "false")
        map("fallback-filter") { raw("geoip", "false") }
        list("default-nameserver", listOf("1.1.1.1"))
        list("nameserver", listOf("1.1.1.1"))
        list("proxy-server-nameserver", listOf("1.1.1.1"))
    }
    root.proxies(names.indices.map { i ->
        { proxyBody(profile, if (names.size == 1) "proxy" else "p$i", names[i]) }
    })
    if (names.size > 1) {
        root.mapList("proxy-groups") {
            str("name", "proxy")
            raw("type", "load-balance")
            raw("strategy", "round-robin")
            list("proxies", names.indices.map { "p$it" })
        }
    }
    root.listRaw("rules", listOf("MATCH,proxy"))
    return doc.text()
}

private fun xraySupports(kind: ProtocolKind) =
    kind == ProtocolKind.VLESS || kind == ProtocolKind.VMESS || kind == ProtocolKind.TROJAN

private fun pluginKind(profile: MihomoProfile) = when (profile.kind) {
    ProtocolKind.NAIVE, ProtocolKind.TROJAN_GO, ProtocolKind.SUDOKU -> true
    ProtocolKind.HYSTERIA -> !profile.hyProtocol.equals("udp", true)
    else -> false
}

private fun previousEngine(profile: MihomoProfile): ActiveEngine = when (profile.kind) {
    ProtocolKind.NAIVE, ProtocolKind.TROJAN_GO, ProtocolKind.SUDOKU -> ActiveEngine.PLUGIN
    ProtocolKind.HYSTERIA -> if (!profile.hyProtocol.equals("udp", true)) ActiveEngine.PLUGIN else ActiveEngine.SINGBOX
    ProtocolKind.VLESS, ProtocolKind.VMESS, ProtocolKind.TROJAN ->
        if (profile.mux || profile.customJson) ActiveEngine.SINGBOX else ActiveEngine.XRAY
    else -> ActiveEngine.SINGBOX
}

private fun transportSupported(network: String): Boolean = when (network.lowercase()) {
    "", "tcp", "ws", "http", "h2", "grpc", "httpupgrade", "xhttp", "splithttp" -> true
    else -> false
}

private fun realityNames(profile: MihomoProfile): List<String?> {
    if (profile.realityPublicKey.isBlank()) return listOf(null)
    val alts = profile.sniAlts.map { it.trim() }.filter { it.isNotEmpty() && it != profile.sni }
    if (alts.isEmpty()) return listOf(null)
    return listOf<String?>(null) + alts
}

private fun YMap.proxyBody(profile: MihomoProfile, name: String, serverNameOverride: String?) {
    str("name", name)
    when (profile.kind) {
        ProtocolKind.VLESS -> vless(profile, serverNameOverride)
        ProtocolKind.VMESS -> vmess(profile, serverNameOverride)
        ProtocolKind.TROJAN -> trojan(profile, serverNameOverride)
        ProtocolKind.SHADOWSOCKS -> shadowsocks(profile)
        ProtocolKind.HYSTERIA2 -> hysteria2(profile)
        ProtocolKind.HYSTERIA -> hysteria1(profile)
        ProtocolKind.TUIC -> tuic(profile)
        ProtocolKind.ANYTLS -> anytls(profile)
        ProtocolKind.SOCKS -> socks(profile)
        ProtocolKind.HTTP -> http(profile)
        ProtocolKind.SSH -> ssh(profile)
        ProtocolKind.WIREGUARD -> wireguard(profile)
        ProtocolKind.MIERU -> mieru(profile)
        else -> error("no mihomo proxy for ${profile.kind}")
    }
}

private fun YMap.vless(p: MihomoProfile, serverNameOverride: String?) {
    raw("type", "vless")
    endpoint(p)
    str("uuid", p.uuid)
    val flow = p.flow
    if (flow.startsWith("xtls-")) str("flow", flow)
    val enc = p.encryption
    if (enc.isNotBlank() && enc != "none") str("encryption", enc)
    bool("udp", true)
    when (p.packetEncoding) {
        1 -> raw("packet-encoding", "packetaddr")
        2 -> raw("packet-encoding", "xudp")
    }
    stream(p, serverNameOverride, serverNameKey = "servername")
}

private fun YMap.vmess(p: MihomoProfile, serverNameOverride: String?) {
    raw("type", "vmess")
    endpoint(p)
    str("uuid", p.uuid)
    numAlways("alterId", p.alterId.coerceAtLeast(0))
    str("cipher", p.encryption.ifBlank { "auto" })
    bool("udp", true)
    when (p.packetEncoding) {
        1 -> raw("packet-encoding", "packetaddr")
        2 -> raw("packet-encoding", "xudp")
    }
    stream(p, serverNameOverride, serverNameKey = "servername")
}

private fun YMap.trojan(p: MihomoProfile, serverNameOverride: String?) {
    raw("type", "trojan")
    endpoint(p)
    str("password", p.password)
    bool("udp", true)
    stream(p, serverNameOverride, serverNameKey = "sni", tlsByDefault = true)
}

private fun YMap.stream(p: MihomoProfile, serverNameOverride: String?, serverNameKey: String, tlsByDefault: Boolean = false) {
    val network = when (p.network.lowercase()) {
        "", "tcp" -> "tcp"
        "splithttp" -> "xhttp"
        "httpupgrade" -> "ws"
        else -> p.network.lowercase()
    }
    if (network != "tcp") str("network", network)
    val reality = p.realityPublicKey.isNotBlank()
    val tls = reality || tlsByDefault || p.sni.isNotBlank() || p.fingerprint.isNotBlank() ||
        p.alpn.isNotEmpty() || p.certificate.isNotBlank() || p.ech || p.insecure ||
        network == "h2" || network == "xhttp"
    if (tls && p.kind != ProtocolKind.TROJAN) bool("tls", true)
    val serverName = serverNameOverride ?: p.sni.ifBlank { p.host }
    if (serverName.isNotBlank()) str(serverNameKey, serverName)
    if (p.alpn.isNotEmpty()) list("alpn", p.alpn)
    if (p.insecure) bool("skip-cert-verify", true)
    if (p.certificate.isNotBlank()) str("certificate", p.certificate)
    if (tls || reality) {
        val fp = clientFingerprint(p.fingerprint, reality)
        if (fp.isNotBlank()) str("client-fingerprint", fp)
    }
    if (reality) {
        map("reality-opts") {
            str("public-key", p.realityPublicKey)
            if (p.realityShortId.isNotBlank()) str("short-id", p.realityShortId)
        }
    }
    if (p.ech) {
        map("ech-opts") {
            raw("enable", "true")
            if (p.echConfig.isNotBlank()) str("config", p.echConfig)
        }
    }
    when (network) {
        "ws" -> map("ws-opts") {
            if (p.path.isNotBlank()) str("path", p.path.substringBefore("?ed="))
            if (p.host.isNotBlank()) map("headers") { str("Host", p.host) }
            val early = p.wsMaxEarlyData.takeIf { it > 0 }
                ?: p.path.substringAfter("?ed=", "").toIntOrNull()
            if (early != null && early > 0) num("max-early-data", early)
            val header = p.earlyDataHeaderName.ifBlank {
                if (p.path.contains("?ed=")) "Sec-WebSocket-Protocol" else ""
            }
            if (header.isNotBlank()) str("early-data-header-name", header)
            if (p.network.equals("httpupgrade", true)) raw("v2ray-http-upgrade", "true")
        }
        "grpc" -> map("grpc-opts") {
            if (p.path.isNotBlank()) str("grpc-service-name", p.path)
        }
        "h2" -> map("h2-opts") {
            if (p.host.isNotBlank()) list("host", p.host.split(',').map { it.trim() }.filter { it.isNotEmpty() })
            if (p.path.isNotBlank()) str("path", p.path)
        }
        "http" -> map("http-opts") {
            val paths = listOf(p.path.ifBlank { "/" })
            list("path", paths)
            if (p.host.isNotBlank()) {
                map("headers") {
                    list("Host", p.host.split(',').map { it.trim() }.filter { it.isNotEmpty() })
                }
            }
        }
        "xhttp" -> map("xhttp-opts") {
            if (p.path.isNotBlank()) str("path", p.path)
            if (p.host.isNotBlank()) str("host", p.host)
            val mode = p.xhttpMode.ifBlank {
                if (p.encryption.isNotBlank() && p.encryption != "none") "stream-one" else "auto"
            }
            str("mode", mode)
            val reuse = xmux(p.xhttpExtra)
            if (reuse.isNotEmpty()) {
                map("reuse-settings") {
                    reuse.forEach { (k, v) ->
                        if (k !in XMUX_KEYS || k.any { it == '\n' || it == '\r' || it == ':' }) return@forEach
                        if (v.toIntOrNull() != null && !v.contains('-')) numAlways(k, v.toInt())
                        else str(k, v)
                    }
                }
            }
        }
    }
}

private fun xmux(extra: String): Map<String, String> {
    val body = Regex("\"xmux\"\\s*:\\s*\\{([^}]*)}").find(extra)?.groupValues?.get(1).orEmpty()
    val found = LinkedHashMap<String, String>()
    Regex("\"([^\"]+)\"\\s*:\\s*(\"((?:\\\\.|[^\"])*)\"|[^,}\\s]+)").findAll(body).forEach { m ->
        val key = camelToKebab(m.groupValues[1])
        val raw = m.groupValues[3].ifEmpty { m.groupValues[2].trim('"') }
        found[key] = raw
    }
    if (!found.containsKey("h-max-reusable-secs")) found["h-max-reusable-secs"] = "300-600"
    if (!found.containsKey("h-keep-alive-period")) found["h-keep-alive-period"] = "20"
    return found
}

private val XMUX_KEYS = setOf(
    "max-concurrency", "max-connections", "c-max-reuse-times",
    "h-max-request-times", "h-max-reusable-secs", "h-keep-alive-period",
)

private fun camelToKebab(name: String): String {
    val known = mapOf(
        "maxConcurrency" to "max-concurrency",
        "maxConnections" to "max-connections",
        "cMaxReuseTimes" to "c-max-reuse-times",
        "hMaxRequestTimes" to "h-max-request-times",
        "hMaxReusableSecs" to "h-max-reusable-secs",
        "hKeepAlivePeriod" to "h-keep-alive-period",
    )
    return known[name] ?: name
}

private fun clientFingerprint(raw: String, reality: Boolean): String {
    val fp = raw.ifBlank { "firefox" }.lowercase()
    return if (reality) when (fp) {
        "chrome", "safari" -> fp
        else -> "firefox"
    } else fp
}

private fun YMap.shadowsocks(p: MihomoProfile) {
    raw("type", "ss")
    endpoint(p)
    str("cipher", p.cipher.ifBlank { "chacha20-ietf-poly1305" })
    str("password", p.password)
    bool("udp", true)
    if (p.udpOverTcp) bool("udp-over-tcp", true)
    val plugin = parseSsPlugin(p.plugin) ?: return
    when (plugin) {
        is SsPlugin.Obfs -> {
            raw("plugin", "obfs")
            map("plugin-opts") {
                str("mode", plugin.mode)
                if (plugin.host.isNotBlank()) str("host", plugin.host)
            }
        }
        is SsPlugin.V2ray -> {
            raw("plugin", "v2ray-plugin")
            map("plugin-opts") {
                str("mode", plugin.mode)
                if (plugin.host.isNotBlank()) str("host", plugin.host)
                if (plugin.path.isNotBlank()) str("path", plugin.path)
                if (plugin.tls) raw("tls", "true")
            }
        }
        is SsPlugin.Gost -> {
            raw("plugin", "gost-plugin")
            map("plugin-opts") {
                if (plugin.mode.isNotBlank()) str("mode", plugin.mode)
                if (plugin.host.isNotBlank()) str("host", plugin.host)
            }
        }
        is SsPlugin.ShadowTls -> {
            raw("plugin", "shadow-tls")
            map("plugin-opts") {
                str("password", plugin.password)
                str("host", plugin.host)
                numAlways("version", plugin.version)
            }
        }
    }
}

private sealed class SsPlugin {
    data class Obfs(val mode: String, val host: String) : SsPlugin()
    data class V2ray(val mode: String, val host: String, val path: String, val tls: Boolean) : SsPlugin()
    data class Gost(val mode: String, val host: String) : SsPlugin()
    data class ShadowTls(val host: String, val password: String, val version: Int) : SsPlugin()
}

private fun parseSsPlugin(raw: String): SsPlugin? {
    if (raw.isBlank()) return null
    val parts = raw.split(';').map { it.trim() }.filter { it.isNotEmpty() }
    val name = parts.first().substringBefore('=')
    val opts = parts.drop(1).mapNotNull {
        val k = it.substringBefore('=').trim()
        val v = it.substringAfter('=', "").trim()
        if (k.isEmpty()) null else k to v
    }.toMap()
    return when (name) {
        "obfs", "obfs-local", "simple-obfs" -> SsPlugin.Obfs(opts["obfs"] ?: opts["mode"] ?: "http", opts["obfs-host"] ?: opts["host"] ?: "")
        "v2ray-plugin" -> SsPlugin.V2ray(
            opts["mode"] ?: "websocket",
            opts["host"] ?: "",
            opts["path"] ?: "",
            opts["tls"] == "true" || opts["tls"] == "1",
        )
        "gost-plugin" -> SsPlugin.Gost(opts["mode"] ?: "", opts["host"] ?: "")
        "shadow-tls" -> SsPlugin.ShadowTls(opts["host"] ?: "", opts["password"] ?: "", opts["version"]?.toIntOrNull() ?: 3)
        else -> null
    }
}

private fun ssPluginBlocker(raw: String): String? {
    if (raw.isBlank()) return null
    val name = raw.substringBefore(';').substringBefore('=').trim()
    return if (name in setOf("obfs", "obfs-local", "simple-obfs", "v2ray-plugin", "gost-plugin", "shadow-tls")) null
    else "плагин Shadowsocks «$name» остаётся на sing-box"
}

private fun YMap.hysteria2(p: MihomoProfile) {
    raw("type", "hysteria2")
    str("server", p.server)
    if (p.ports.isNotBlank() && isPortRange(p.ports)) {
        str("ports", p.ports.replace(':', '-'))
        numAlways("port", firstPort(p.ports, p.port))
        val hop = p.hopInterval.coerceAtLeast(5)
        str("hop-interval", hop.toString())
    } else {
        numAlways("port", p.port)
    }
    str("password", p.password.ifBlank { p.auth })
    if (p.obfs.isNotBlank()) {
        raw("obfs", "salamander")
        str("obfs-password", p.obfs)
    }
    if (p.sni.isNotBlank()) str("sni", p.sni)
    if (p.insecure) bool("skip-cert-verify", true)
    if (p.certificate.isNotBlank()) str("certificate", p.certificate)
    list("alpn", p.alpn.ifEmpty { listOf("h3") })
    if (p.upMbps > 0) str("up", "${p.upMbps} Mbps")
    if (p.downMbps > 0) str("down", "${p.downMbps} Mbps")
}

private fun YMap.hysteria1(p: MihomoProfile) {
    raw("type", "hysteria")
    str("server", p.server)
    if (p.ports.isNotBlank() && isPortRange(p.ports)) {
        str("ports", p.ports.replace(':', '-'))
        numAlways("hop-interval", p.hopInterval.coerceAtLeast(5))
    }
    numAlways("port", if (isPortRange(p.ports)) firstPort(p.ports, p.port) else p.port)
    str("up", "${p.upMbps.coerceAtLeast(10)} Mbps")
    str("down", "${p.downMbps.coerceAtLeast(10)} Mbps")
    if (p.authStr.isNotBlank()) str("auth-str", p.authStr)
    else if (p.auth.isNotBlank()) str("auth", p.auth)
    else if (p.password.isNotBlank()) str("auth-str", p.password)
    if (p.obfs.isNotBlank()) str("obfs", p.obfs)
    if (p.sni.isNotBlank()) str("sni", p.sni)
    if (p.insecure) bool("skip-cert-verify", true)
    if (p.alpn.isNotEmpty()) list("alpn", p.alpn)
}

private fun firstPort(ports: String, fallback: Int): Int =
    ports.substringBefore(',').substringBefore('/').substringBefore('-').substringBefore(':').trim().toIntOrNull() ?: fallback

private fun YMap.tuic(p: MihomoProfile) {
    raw("type", "tuic")
    endpoint(p)
    str("uuid", p.uuid)
    str("password", p.password)
    if (p.sni.isNotBlank()) str("sni", p.sni)
    list("alpn", p.alpn.ifEmpty { listOf("h3") })
    if (p.congestion.isNotBlank()) str("congestion-controller", p.congestion)
    if (p.udpRelayMode.isNotBlank()) str("udp-relay-mode", p.udpRelayMode)
    if (p.reduceRtt) bool("reduce-rtt", true)
    if (p.disableSni) bool("disable-sni", true)
    if (p.insecure) bool("skip-cert-verify", true)
    if (p.certificate.isNotBlank()) str("certificate", p.certificate)
}

private fun YMap.anytls(p: MihomoProfile) {
    raw("type", "anytls")
    endpoint(p)
    str("password", p.password)
    bool("udp", true)
    if (p.sni.isNotBlank()) str("sni", p.sni)
    if (p.alpn.isNotEmpty()) list("alpn", p.alpn)
    val fp = clientFingerprint(p.fingerprint, false)
    if (fp.isNotBlank()) str("client-fingerprint", fp)
    if (p.insecure) bool("skip-cert-verify", true)
    if (p.certificate.isNotBlank()) str("certificate", p.certificate)
    if (p.ech) map("ech-opts") {
        raw("enable", "true")
        if (p.echConfig.isNotBlank()) str("config", p.echConfig)
    }
}

private fun YMap.socks(p: MihomoProfile) {
    raw("type", "socks5")
    endpoint(p)
    if (p.username.isNotBlank()) str("username", p.username)
    if (p.password.isNotBlank()) str("password", p.password)
    bool("udp", true)
}

private fun YMap.http(p: MihomoProfile) {
    raw("type", "http")
    endpoint(p)
    if (p.username.isNotBlank()) str("username", p.username)
    if (p.password.isNotBlank()) str("password", p.password)
    val tls = p.sni.isNotBlank() || p.insecure || p.network.equals("tls", true)
    if (tls) bool("tls", true)
    if (p.sni.isNotBlank()) str("sni", p.sni)
    if (p.insecure) bool("skip-cert-verify", true)
}

private fun YMap.ssh(p: MihomoProfile) {
    raw("type", "ssh")
    endpoint(p)
    str("username", p.username.ifBlank { "root" })
    if (p.password.isNotBlank()) str("password", p.password)
    if (p.privateKey.contains("PRIVATE KEY")) {
        str("private-key", p.privateKey)
        if (p.privateKeyPassphrase.isNotBlank()) str("private-key-passphrase", p.privateKeyPassphrase)
    }
    // Without this list mihomo accepts any host key. The pin is the same field sing-box used.
    if (p.hostKeys.isNotEmpty()) list("host-key", p.hostKeys)
}

private fun YMap.wireguard(p: MihomoProfile) {
    raw("type", "wireguard")
    str("private-key", p.privateKey)
    val v4 = p.localAddresses.firstOrNull { !it.contains(':') }
    val v6 = p.localAddresses.firstOrNull { it.contains(':') }
    if (v4 != null) str("ip", v4)
    if (v6 != null) str("ipv6", v6)
    if (p.mtu > 0) num("mtu", p.mtu)
    bool("udp", true)
    str("server", p.server)
    numAlways("port", p.port)
    str("public-key", p.peerPublicKey)
    if (p.preSharedKey.isNotBlank()) str("pre-shared-key", p.preSharedKey)
    if (p.reserved.size == 3) raw("reserved", "[${p.reserved.joinToString(", ")}]")
}

private fun YMap.mieru(p: MihomoProfile) {
    raw("type", "mieru")
    str("server", p.server)
    numAlways("port", p.port)
    str("transport", p.transport.ifBlank { "TCP" })
    str("username", p.username)
    str("password", p.password)
    bool("udp", true)
}

private fun YMap.endpoint(p: MihomoProfile) {
    str("server", p.server)
    numAlways("port", p.port)
}

private class YDoc {
    val lines = ArrayList<String>()
    fun add(indent: Int, text: String) {
        lines += "  ".repeat(indent) + text
    }
    fun text() = lines.joinToString("\n") + "\n"
}

private class YMap(val doc: YDoc, val indent: Int) {
    fun str(key: String, value: String) {
        if (value.isNotEmpty()) doc.add(indent, "$key: ${quote(value)}")
    }
    fun strForce(key: String, value: String) {
        doc.add(indent, "$key: ${quote(value)}")
    }
    fun raw(key: String, value: String) {
        // Literals we write ourselves. A profile string must go through str(), which quotes it.
        check(value.none { it == '\n' || it == '\r' || it == '"' || it == '#' }) { "unquoted yaml" }
        doc.add(indent, "$key: $value")
    }
    fun num(key: String, value: Int) {
        if (value != 0) doc.add(indent, "$key: $value")
    }
    fun numAlways(key: String, value: Int) {
        doc.add(indent, "$key: $value")
    }
    fun bool(key: String, value: Boolean) {
        if (value) doc.add(indent, "$key: true")
    }
    fun map(key: String, block: YMap.() -> Unit) {
        doc.add(indent, "$key:")
        YMap(doc, indent + 1).block()
    }
    fun list(key: String, items: List<String>) {
        if (items.isEmpty()) return
        doc.add(indent, "$key:")
        items.forEach { doc.add(indent + 1, "- ${quote(it)}") }
    }
    fun listRaw(key: String, items: List<String>) {
        if (items.isEmpty()) return
        doc.add(indent, "$key:")
        items.forEach { doc.add(indent + 1, "- $it") }
    }
    fun proxies(items: List<YMap.() -> Unit>) {
        doc.add(indent, "proxies:")
        items.forEach { body ->
            val start = doc.lines.size
            YMap(doc, indent + 2).body()
            if (doc.lines.size > start) {
                val trimmed = doc.lines[start].trimStart()
                doc.lines[start] = "  ".repeat(indent + 1) + "- " + trimmed
            }
        }
    }
    fun mapList(key: String, block: YMap.() -> Unit) {
        doc.add(indent, "$key:")
        val start = doc.lines.size
        YMap(doc, indent + 2).block()
        if (doc.lines.size > start) {
            val trimmed = doc.lines[start].trimStart()
            doc.lines[start] = "  ".repeat(indent + 1) + "- " + trimmed
        }
    }
}

internal fun quote(s: String): String = buildString {
    append('"')
    for (c in s) when (c) {
        '\\' -> append("\\\\")
        '"' -> append("\\\"")
        '\n' -> append("\\n")
        '\r' -> append("\\r")
        '\t' -> append("\\t")
        else -> append(c)
    }
    append('"')
}

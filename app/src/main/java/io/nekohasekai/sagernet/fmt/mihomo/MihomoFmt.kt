package io.nekohasekai.sagernet.fmt.mihomo

import io.nekohasekai.sagernet.database.DataStore
import io.nekohasekai.sagernet.database.ProxyEntity
import io.nekohasekai.sagernet.fmt.AbstractBean
import io.nekohasekai.sagernet.fmt.hysteria.HysteriaBean
import io.nekohasekai.sagernet.fmt.hysteria.getFirstPort
import io.nekohasekai.sagernet.fmt.http.HttpBean
import io.nekohasekai.sagernet.fmt.mieru.MieruBean
import io.nekohasekai.sagernet.fmt.naive.NaiveBean
import io.nekohasekai.sagernet.fmt.shadowsocks.ShadowsocksBean
import io.nekohasekai.sagernet.fmt.socks.SOCKSBean
import io.nekohasekai.sagernet.fmt.ssh.SSHBean
import io.nekohasekai.sagernet.fmt.trojan.TrojanBean
import io.nekohasekai.sagernet.fmt.trojan_go.TrojanGoBean
import io.nekohasekai.sagernet.fmt.tuic.TuicBean
import io.nekohasekai.sagernet.fmt.v2ray.StandardV2RayBean
import io.nekohasekai.sagernet.fmt.v2ray.VMessBean
import io.nekohasekai.sagernet.fmt.v2ray.isTLS
import io.nekohasekai.sagernet.fmt.wireguard.AmneziaWG
import io.nekohasekai.sagernet.fmt.wireguard.WireGuardBean
import io.nekohasekai.sagernet.kombain.ActiveEngine
import io.nekohasekai.sagernet.kombain.EngineDecision
import io.nekohasekai.sagernet.kombain.MihomoProfile
import io.nekohasekai.sagernet.kombain.ProtocolKind
import io.nekohasekai.sagernet.kombain.buildMihomoYaml
import io.nekohasekai.sagernet.kombain.isPortRange
import io.nekohasekai.sagernet.kombain.resolveEngine
import io.nekohasekai.sagernet.ktx.app
import moe.matsuri.nb4a.proxy.anytls.AnyTLSBean
import moe.matsuri.nb4a.proxy.config.ConfigBean
import moe.matsuri.nb4a.proxy.neko.NekoBean
import moe.matsuri.nb4a.proxy.shadowtls.ShadowTLSBean
import moe.matsuri.nb4a.utils.listByLineOrComma
import java.io.File

/** Bundled mihomo core (app/executableSo/<abi>/libmihomo.so). */
object Mihomo {
    fun executable(): File = File(app.applicationInfo.nativeLibraryDir, "libmihomo.so")
    fun isAvailable() = executable().canExecute()
}

fun ProxyEntity.engineDecision(): EngineDecision =
    resolveEngine(requireBean().toMihomoProfile(), requireBean().engine, DataStore.defaultEngine.orEmpty())

fun AbstractBean.buildMihomoYaml(listenPort: Int): String =
    buildMihomoYaml(toMihomoProfile(), listenPort, DataStore.logLevel)

fun AbstractBean.toMihomoProfile(): MihomoProfile {
    val hysteria = this as? HysteriaBean
    val hop = hysteria != null && isPortRange(hysteria.serverPorts.orEmpty())
    val server = if (hop) serverAddress.orEmpty() else finalAddress?.takeIf { it.isNotBlank() } ?: serverAddress.orEmpty()
    val port = when {
        hop -> getFirstPort(hysteria!!.serverPorts)
        finalPort > 0 -> finalPort
        else -> serverPort ?: 443
    }
    val base = MihomoProfile(
        kind = ProtocolKind.UNKNOWN,
        server = server,
        port = port,
        customJson = !customOutboundJson.isNullOrBlank() || !customConfigJson.isNullOrBlank(),
        explicitXray = (this as? StandardV2RayBean)?.xrayEngine == true,
    )
    return when (this) {
        is ShadowTLSBean -> base.copy(kind = ProtocolKind.SHADOWTLS)
        is TrojanBean -> v2(base, ProtocolKind.TROJAN).copy(password = password.orEmpty().ifBlank { uuid.orEmpty() })
        is HttpBean -> v2(base, ProtocolKind.HTTP).copy(
            username = username.orEmpty(),
            password = password.orEmpty(),
            network = if (isTLS()) "tls" else "",
        )
        is VMessBean -> if (isVLESS) v2(base, ProtocolKind.VLESS) else v2(base, ProtocolKind.VMESS).copy(
            alterId = alterId ?: 0,
            encryption = encryption.orEmpty(),
        )
        is HysteriaBean -> base.copy(
            kind = if (protocolVersion == 1) ProtocolKind.HYSTERIA else ProtocolKind.HYSTERIA2,
            ports = if (hop) serverPorts.orEmpty().replace(':', '-') else "",
            hopInterval = hopInterval ?: 0,
            password = authPayload.orEmpty(),
            auth = if (authPayloadType == HysteriaBean.TYPE_BASE64) authPayload.orEmpty() else "",
            authStr = if (authPayloadType != HysteriaBean.TYPE_BASE64) authPayload.orEmpty() else "",
            obfs = obfuscation.orEmpty(),
            sni = sni.orEmpty(),
            insecure = allowInsecure == true || DataStore.globalAllowInsecure,
            alpn = splitList(alpn),
            certificate = caText.orEmpty(),
            upMbps = uploadMbps ?: 0,
            downMbps = downloadMbps ?: 0,
            hyProtocol = when (protocol) {
                HysteriaBean.PROTOCOL_FAKETCP -> "faketcp"
                HysteriaBean.PROTOCOL_WECHAT_VIDEO -> "wechat"
                else -> "udp"
            },
        )
        is TuicBean -> base.copy(
            kind = ProtocolKind.TUIC,
            uuid = uuid.orEmpty(),
            password = token.orEmpty(),
            tuicVersion = protocolVersion ?: 5,
            sni = sni.orEmpty(),
            alpn = splitList(alpn),
            congestion = congestionController.orEmpty(),
            udpRelayMode = udpRelayMode.orEmpty(),
            reduceRtt = reduceRTT == true,
            disableSni = disableSNI == true,
            insecure = allowInsecure == true || DataStore.globalAllowInsecure,
            certificate = caText.orEmpty(),
        )
        is AnyTLSBean -> base.copy(
            kind = ProtocolKind.ANYTLS,
            password = password.orEmpty(),
            sni = sni.orEmpty(),
            alpn = splitList(alpn),
            fingerprint = utlsFingerprint.orEmpty(),
            insecure = allowInsecure == true || DataStore.globalAllowInsecure,
            certificate = certificates.orEmpty(),
            ech = !echConfig.isNullOrBlank(),
            echConfig = echConfig.orEmpty(),
        )
        is ShadowsocksBean -> base.copy(
            kind = ProtocolKind.SHADOWSOCKS,
            cipher = method.orEmpty(),
            password = password.orEmpty(),
            plugin = plugin.orEmpty(),
            udpOverTcp = sUoT == true,
        )
        is SOCKSBean -> base.copy(
            kind = ProtocolKind.SOCKS,
            username = username.orEmpty(),
            password = password.orEmpty(),
            socksVersion = protocolVersion(),
            udpOverTcp = sUoT == true,
        )
        is SSHBean -> base.copy(
            kind = ProtocolKind.SSH,
            username = username.orEmpty(),
            password = if (authType == SSHBean.AUTH_TYPE_PASSWORD) password.orEmpty() else "",
            privateKey = if (authType == SSHBean.AUTH_TYPE_PRIVATE_KEY) privateKey.orEmpty() else "",
            privateKeyPassphrase = privateKeyPassphrase.orEmpty(),
            hostKeys = publicKey.orEmpty().listByLineOrComma(),
        )
        is WireGuardBean -> base.copy(
            kind = ProtocolKind.WIREGUARD,
            privateKey = privateKey.orEmpty(),
            peerPublicKey = peerPublicKey.orEmpty(),
            preSharedKey = peerPreSharedKey.orEmpty(),
            localAddresses = localAddress.orEmpty().listByLineOrComma(),
            mtu = mtu ?: 0,
            reserved = parseReserved(reserved.orEmpty()),
            amnezia = AmneziaWG.isEnabled(amneziaParams),
        )
        is MieruBean -> base.copy(
            kind = ProtocolKind.MIERU,
            username = username.orEmpty(),
            password = password.orEmpty(),
            transport = protocol.orEmpty().ifBlank { "TCP" },
        )
        is io.nekohasekai.sagernet.fmt.sudoku.SudokuBean -> base.copy(kind = ProtocolKind.SUDOKU)
        is NaiveBean -> base.copy(kind = ProtocolKind.NAIVE)
        is TrojanGoBean -> base.copy(kind = ProtocolKind.TROJAN_GO)
        is ConfigBean -> base.copy(kind = ProtocolKind.CONFIG)
        is NekoBean -> base.copy(kind = ProtocolKind.NEKO)
        else -> base
    }
}

private fun StandardV2RayBean.v2(base: MihomoProfile, kind: ProtocolKind): MihomoProfile {
    val reality = !realityPubKey.isNullOrBlank()
    return base.copy(
        kind = kind,
        uuid = uuid.orEmpty(),
        flow = if (kind == ProtocolKind.VLESS) encryption.orEmpty() else "",
        encryption = if (kind == ProtocolKind.VLESS) vlessEncryption.orEmpty() else "",
        network = type.orEmpty(),
        host = host.orEmpty(),
        path = path.orEmpty(),
        wsMaxEarlyData = wsMaxEarlyData ?: 0,
        earlyDataHeaderName = earlyDataHeaderName.orEmpty(),
        packetEncoding = packetEncoding ?: 0,
        xhttpMode = xhttpMode.orEmpty(),
        xhttpExtra = xhttpExtra.orEmpty(),
        sni = sni.orEmpty(),
        alpn = splitList(alpn),
        fingerprint = utlsFingerprint.orEmpty(),
        certificate = certificates.orEmpty(),
        insecure = allowInsecure == true || DataStore.globalAllowInsecure,
        ech = enableECH == true,
        echConfig = echConfig.orEmpty(),
        realityPublicKey = if (reality) realityPubKey.orEmpty() else "",
        realityShortId = realityShortId.orEmpty(),
        sniAlts = if (reality) splitList(sniAlts) else emptyList(),
        mux = enableMux == true,
    )
}

private fun splitList(raw: String?): List<String> =
    raw.orEmpty().split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }

private fun parseReserved(raw: String): List<Int> {
    val parts = raw.split(',', ' ', '\n').map { it.trim().removePrefix("[").removeSuffix("]") }.filter { it.isNotEmpty() }
    if (parts.size != 3) return emptyList()
    return parts.map { it.toIntOrNull() ?: return emptyList() }
}

fun ActiveEngine.visibleMark(fallback: Boolean): String {
    val mark = " · ${label()}"
    return if (fallback) "$mark · запасной" else mark
}

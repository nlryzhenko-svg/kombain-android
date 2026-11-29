package io.nekohasekai.sagernet.kombain

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.nekohasekai.sagernet.ktx.app
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** One server the user deployed with Kombain. Secrets are encrypted at rest (Android Keystore). */
data class ServerNode(
    var id: String = java.util.UUID.randomUUID().toString(),
    var name: String = "",
    var host: String = "",
    var sshPort: Int = 22,
    var user: String = "root",
    var password: String = "",
    var privateKey: String = "",
    /** single | entry | exit */
    var role: String = "single",
    /** for an entry node: id of its exit node */
    var exitId: String = "",
    var protocols: String = "vless",
    /** high-port HTTPS subscription; off unless the user asks for it */
    var shareSub: Boolean = false,
    var sni: String = "",
    /** Reality target when a neighbour site was picked ("ip:443"); empty = the site itself */
    var dest: String = "",
    var vpnPort: Int = 443,
    var hyPort: Int = 443,
    var xhPort: Int = 8443,
    var tuicPort: Int = 8443,
    var tgPort: Int = 9443,
    var sdPort: Int = 8880,
    /** tg://proxy link of the server's Telegram proxy (one for everybody) */
    var tgLink: String = "",
    /** server-side random port change every N days, 0 = off */
    var autoPorts: Int = 0,
    /** protection against DPI freezes (see `harden` in kombain-node.sh) */
    var fp: String = "firefox",
    var antifreeze: Boolean = true,
    var sniRotation: Boolean = true,
    // off by default: on Russian mobile networks frequent new UDP flows made Hysteria2 flaky
    var hop: Boolean = false,
    /** what the server reports: other names of the masking site, Hysteria2 hop range */
    var sniAlts: String = "",
    var hyHop: String = "",
    /** last backup of the server (KB_EXPORT): keys, users, settings — enough to move to a new VPS */
    var backup: String = "",
    var backupAt: Long = 0L,
    /** secret for the encrypted reserve subscription (see AltSub) */
    var altSecret: String = "",
    var hostKey: String = "",
    var groupId: Long = 0L,
    var installedAt: Long = 0L,
    /** last `stats` JSON and when it was taken */
    var stats: String = "",
    var statsAt: Long = 0L,
    /** last background health check: "" = fine, otherwise a short problem text */
    var health: String = "",
    /** own domain: NaiveProxy + AnyTLS on a Let's Encrypt certificate */
    var domain: String = "",
    var nvPort: Int = 0,
    var atPort: Int = 0,
    /** XHTTP through a CDN: the address clients use and the origin port the CDN fetches from */
    var cdnHost: String = "",
    var cdnPort: Int = 0,
    /** the server's IPv6 address used in the «IPv6» profiles ("" = off) */
    var host6: String = "",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("name", name); put("host", host); put("sshPort", sshPort); put("user", user)
        put("password", password); put("privateKey", privateKey); put("role", role); put("exitId", exitId)
        put("protocols", protocols); put("shareSub", shareSub); put("sni", sni); put("dest", dest); put("vpnPort", vpnPort); put("hyPort", hyPort)
        put("xhPort", xhPort); put("tuicPort", tuicPort); put("tgPort", tgPort); put("sdPort", sdPort); put("tgLink", tgLink); put("autoPorts", autoPorts)
        put("fp", fp); put("antifreeze", antifreeze); put("sniRotation", sniRotation); put("hop", hop)
        put("sniAlts", sniAlts); put("hyHop", hyHop)
        put("backup", backup); put("backupAt", backupAt); put("altSecret", altSecret)
        put("hostKey", hostKey); put("groupId", groupId); put("installedAt", installedAt)
        put("domain", domain); put("nvPort", nvPort); put("atPort", atPort); put("cdnHost", cdnHost); put("cdnPort", cdnPort); put("host6", host6)
        put("stats", stats); put("statsAt", statsAt); put("health", health)
    }

    companion object {
        fun fromJson(o: JSONObject) = ServerNode(
            id = o.optString("id"), name = o.optString("name"), host = o.optString("host"),
            sshPort = o.optInt("sshPort", 22), user = o.optString("user", "root"),
            password = o.optString("password"), privateKey = o.optString("privateKey"),
            role = o.optString("role", "single"), exitId = o.optString("exitId"),
            protocols = o.optString("protocols", "vless,hy2"), shareSub = o.optBoolean("shareSub", false),
            sni = o.optString("sni"), dest = o.optString("dest"),
            vpnPort = o.optInt("vpnPort", 443), hyPort = o.optInt("hyPort", 443),
            xhPort = o.optInt("xhPort", 8443), tuicPort = o.optInt("tuicPort", 8443),
            tgPort = o.optInt("tgPort", 9443), sdPort = o.optInt("sdPort", 8880), tgLink = o.optString("tgLink"), autoPorts = o.optInt("autoPorts", 0),
            // servers added before 3.4 have none of the protection until it is switched on
            fp = o.optString("fp", "chrome"), antifreeze = o.optBoolean("antifreeze", false),
            sniRotation = o.optBoolean("sniRotation", false), hop = o.optBoolean("hop", false),
            sniAlts = o.optString("sniAlts"), hyHop = o.optString("hyHop"),
            backup = o.optString("backup"), backupAt = o.optLong("backupAt"), altSecret = o.optString("altSecret"),
            hostKey = o.optString("hostKey"), groupId = o.optLong("groupId"), installedAt = o.optLong("installedAt"),
            stats = o.optString("stats"), statsAt = o.optLong("statsAt"), health = o.optString("health"),
            domain = o.optString("domain"), nvPort = o.optInt("nvPort"), atPort = o.optInt("atPort"),
            cdnHost = o.optString("cdnHost"), cdnPort = o.optInt("cdnPort"), host6 = o.optString("host6"),
        )
    }

    val hasTelegram get() = "tg" in protocols.split(',')
    val hasSudoku get() = "sudoku" in protocols.split(',')
    val hasDomain get() = domain.isNotBlank() && protocols.split(',').any { it == "naive" || it == "anytls" }
    val hasCdn get() = cdnHost.isNotBlank() && "cdn" in protocols.split(',')
}

object ServerStore {
    private const val PREFS = "kombain_servers"
    private const val KEY_ALIAS = "kombain_servers_key"

    private val prefs get() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun all(): MutableList<ServerNode> {
        val raw = prefs.getString("servers", null) ?: return mutableListOf()
        val json = runCatching { decrypt(raw) }.getOrNull() ?: return mutableListOf()
        val arr = JSONArray(json)
        return (0 until arr.length()).map { ServerNode.fromJson(arr.getJSONObject(it)) }.toMutableList()
    }

    @Synchronized
    fun saveAll(list: List<ServerNode>) {
        val arr = JSONArray().apply { list.forEach { put(it.toJson()) } }
        prefs.edit().putString("servers", encrypt(arr.toString())).apply()
    }

    fun get(id: String) = all().firstOrNull { it.id == id }

    fun upsert(node: ServerNode) {
        val list = all()
        val i = list.indexOfFirst { it.id == node.id }
        if (i >= 0) list[i] = node else list.add(node)
        saveAll(list)
    }

    fun remove(id: String) = saveAll(all().filter { it.id != id })

    // ---- crypto: AES-256-GCM key in Android Keystore. minSdk is 23, so there is no plaintext fallback.

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    /** Small secrets (tokens) stored with the same Keystore key as the servers. */
    @Synchronized
    fun getSecret(name: String): String {
        val raw = prefs.getString("secret_$name", null) ?: return ""
        return runCatching { decrypt(raw) }.getOrDefault("")
    }

    @Synchronized
    fun setSecret(name: String, value: String) {
        prefs.edit().apply { if (value.isBlank()) remove("secret_$name") else putString("secret_$name", encrypt(value)) }.apply()
    }

    private fun encrypt(plain: String): String {
        val k = key()
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, k) }
        val data = c.doFinal(plain.toByteArray())
        return "g:" + Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(data, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        if (stored.startsWith("p:")) error("SSH-секрет без Keystore больше не читается")
        val parts = stored.split(":")
        val k = key()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, Base64.decode(parts[1], Base64.NO_WRAP)))
        return String(c.doFinal(Base64.decode(parts[2], Base64.NO_WRAP)))
    }
}

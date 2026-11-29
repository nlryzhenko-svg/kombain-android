package io.nekohasekai.sagernet.kombain

import android.util.Base64
import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.JSch
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.UserInfo
import com.jcraft.jsch.Session
import io.nekohasekai.sagernet.ktx.app
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader

/** Result of one kombain-node.sh run. */
class NodeResult(
    val ok: Boolean,
    val error: String?,
    /** links[]: {user, proto, link}; bridge: vless:// for a cascade entry */
    val json: JSONObject?,
    /** server health from `stats` */
    val stats: JSONObject? = null,
    /** find-sni: [{domain, dest, ms}] best first */
    val sites: org.json.JSONArray? = null,
    /** KB_EXPORT: backup of the server's keys and settings (base64 tar.gz), see `import` */
    val export: String? = null,
)

/**
 * Runs the bundled kombain-node.sh on a server over SSH, streaming its progress.
 * First-use host keys require explicit user confirmation and are then pinned per server.
 */
class SshRunner(
    private val node: ServerNode,
    private val log: (String) -> Unit,
    private val approveHostKey: (String) -> Boolean,
) {

    private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    private fun connect(): Session {
        val jsch = JSch()
        var approvedFingerprint: String? = null
        var seenFingerprint: String? = null
        var hostKeyRejected = false
        var hostKeyChanged = false
        var legacyPin = false
        val gate = SshAuthGate(node.password)
        var credentialsArmed = false

        fun armCredentials() {
            if (credentialsArmed) return
            credentialsArmed = true
            // Only after the host key is accepted. JSch has not started userauth yet.
            gate.accepted = true
            if (node.privateKey.isNotBlank()) {
                jsch.addIdentity(
                    "kombain",
                    node.privateKey.trim().toByteArray(),
                    null,
                    node.password.takeIf { it.isNotBlank() }?.toByteArray(),
                )
            }
        }

        // JSch calls this during the handshake, before user authentication.
        // Credentials are attached only when the decision is ACCEPT.
        jsch.hostKeyRepository = object : HostKeyRepository {
            override fun check(host: String, key: ByteArray): Int {
                val presented = try {
                    SshTrust.opensshSha256(key)
                } catch (_: Exception) {
                    hostKeyChanged = true
                    return HostKeyRepository.CHANGED
                }
                seenFingerprint = presented
                legacyPin = node.hostKey.isNotBlank() && !node.hostKey.startsWith(SshTrust.PREFIX)
                when (SshTrust.decide(node.hostKey, presented, approveHostKey)) {
                    SshTrust.Decision.ACCEPT -> {
                        approvedFingerprint = presented
                        armCredentials()
                        return HostKeyRepository.OK
                    }
                    SshTrust.Decision.CHANGED -> {
                        hostKeyChanged = true
                        return HostKeyRepository.CHANGED
                    }
                    SshTrust.Decision.REJECT -> {
                        hostKeyRejected = true
                        return HostKeyRepository.NOT_INCLUDED
                    }
                }
            }

            override fun add(hostkey: HostKey?, ui: UserInfo?) = Unit
            override fun remove(host: String?, type: String?) = Unit
            override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
            override fun getKnownHostsRepositoryID(): String = "DAK pinned SSH host keys"
            override fun getHostKey(): Array<HostKey> = emptyArray()
            override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
        }

        val s = jsch.getSession(node.user.ifBlank { "root" }, node.host.trim(), node.sshPort)
        // Do not call setPassword: the password is released by [gate] only after acceptance.
        s.userInfo = gate
        s.setConfig("StrictHostKeyChecking", "yes")
        s.setConfig("PreferredAuthentications", "publickey,keyboard-interactive,password")
        s.setServerAliveInterval(15_000)
        log("Подключаюсь к ${node.host}:${node.sshPort}…")
        try {
            s.connect(15_000)
        } catch (e: Exception) {
            val m = e.message.orEmpty()
            val reason = when {
                hostKeyRejected && legacyPin ->
                    "Нужно заново подтвердить ключ сервера: отпечаток теперь SHA256, как в панели хостера. Откройте сервер в приложении и сверьте его."
                hostKeyRejected -> "Подтверждение SSH-ключа отклонено. Подключение остановлено."
                hostKeyChanged -> "Ключ SSH-сервера изменился (${seenFingerprint ?: "неизвестный отпечаток"}). Подключение остановлено; проверьте сервер отдельно."
                m.contains("Auth fail", true) || m.contains("auth", true) -> "Неверный логин, пароль или ключ"
                m.contains("timeout", true) -> "Сервер не отвечает (проверьте IP и SSH-порт)"
                m.contains("refused", true) -> "Порт SSH закрыт (проверьте SSH-порт)"
                else -> "Не удалось подключиться: $m"
            }
            s.disconnect()
            throw IllegalStateException(reason)
        }

        val fingerprint = approvedFingerprint
        if (fingerprint != null && node.hostKey != fingerprint) {
            node.hostKey = fingerprint
            ServerStore.upsert(node)
            log("SSH-ключ сервера подтверждён и сохранён: $fingerprint")
        }
        return s
    }

    private fun exec(s: Session, command: String, stdin: ByteArray?, onLine: (String) -> Unit): Int {
        val ch = s.openChannel("exec") as ChannelExec
        ch.setCommand(command)
        val out = ch.inputStream
        val input = ch.outputStream
        ch.connect(15_000)
        if (stdin != null) {
            input.write(stdin)
            input.flush()
        }
        input.close()
        BufferedReader(InputStreamReader(out, Charsets.UTF_8)).useLines { lines ->
            lines.forEach(onLine)
        }
        while (!ch.isClosed) Thread.sleep(100)
        val code = ch.exitStatus
        ch.disconnect()
        return code
    }

    /** Uploads the installer and runs it with [args]. Blocking — call from a background thread. */
    fun run(args: List<String>): NodeResult {
        val s = try {
            connect()
        } catch (e: Exception) {
            return NodeResult(false, e.message, null)
        }
        try {
            val script = app.assets.open("kombain/kombain-node.sh").use { it.readBytes() }
            val path = "/tmp/kombain-node.sh"
            exec(s, "cat > $path && chmod 700 $path", script) {}
            val root = node.user.ifBlank { "root" } == "root"
            val cmdArgs = args.joinToString(" ") { q(it) }
            // KB_WITH_EXPORT: every result also carries a backup the app keeps for «Переехать»
            val run = "env KB_WITH_EXPORT=1 bash $path $cmdArgs 2>&1"
            val cmd = if (root) run
            else if (node.password.isNotBlank()) "sudo -S -p '' $run"
            else "sudo -n $run"
            val stdin = if (!root && node.password.isNotBlank()) (node.password + "\n").toByteArray() else null

            var result: JSONObject? = null
            var stats: JSONObject? = null
            var sites: org.json.JSONArray? = null
            var export: String? = null
            var error: String? = null
            val code = exec(s, cmd, stdin) { line ->
                when {
                    line.startsWith("KB_STEP ") -> log("• " + line.removePrefix("KB_STEP "))
                    line.startsWith("KB_ERROR ") -> {
                        error = line.removePrefix("KB_ERROR ")
                        log("✖ $error")
                    }

                    line.startsWith("KB_RESULT ") -> result = runCatching {
                        JSONObject(String(Base64.decode(line.removePrefix("KB_RESULT ").trim(), Base64.DEFAULT)))
                    }.getOrNull()

                    line.startsWith("KB_SNI ") -> sites = runCatching {
                        org.json.JSONArray(String(Base64.decode(line.removePrefix("KB_SNI ").trim(), Base64.DEFAULT)))
                    }.getOrNull()

                    line.startsWith("KB_EXPORT ") -> export = line.removePrefix("KB_EXPORT ").trim()

                    line.startsWith("KB_STATS ") -> stats = runCatching {
                        JSONObject(String(Base64.decode(line.removePrefix("KB_STATS ").trim(), Base64.DEFAULT)))
                    }.getOrNull()

                    line.isNotBlank() -> log("  $line")
                }
            }
            exec(s, "rm -f $path", null) {}
            if (code != 0 && error == null) {
                error = if (!root) "Команда завершилась с кодом $code (нужен sudo без ограничений или вход под root)"
                else "Команда завершилась с кодом $code"
            }
            val ok = error == null && (result != null || stats != null || sites != null || export != null || args.firstOrNull() in setOf("status", "uninstall"))
            return NodeResult(ok, error, result, stats, sites, export)
        } catch (e: Exception) {
            return NodeResult(false, "Ошибка SSH: ${e.message}", null)
        } finally {
            s.disconnect()
        }
    }
}

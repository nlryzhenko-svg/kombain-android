package io.nekohasekai.sagernet.kombain

import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import java.security.MessageDigest
import java.util.Base64

/**
 * OpenSSH host-key fingerprints (`SHA256:` + unpadded base64 of SHA-256 over the raw key blob)
 * and the decision made before any password or private key is offered to the server.
 */
object SshTrust {
    const val PREFIX = "SHA256:"

    fun opensshSha256(keyBlob: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(keyBlob)
        return PREFIX + Base64.getEncoder().withoutPadding().encodeToString(digest)
    }

    enum class Decision { ACCEPT, CHANGED, REJECT }

    /**
     * A stored `SHA256:` pin must match exactly. Anything else (empty, or the old MD5
     * `aa:bb:…` form) is confirmed again through [approve] and is never treated as already trusted.
     * A different SHA256 pin is a changed host: [approve] is not asked, so a prompt cannot
     * click through a mismatch.
     */
    fun decide(stored: String, presented: String, approve: (String) -> Boolean): Decision {
        if (!presented.startsWith(PREFIX)) return Decision.CHANGED
        if (stored.startsWith(PREFIX)) {
            return if (stored == presented) Decision.ACCEPT else Decision.CHANGED
        }
        return if (approve(presented)) Decision.ACCEPT else Decision.REJECT
    }
}

/**
 * JSch asks for a password only during userauth, after [com.jcraft.jsch.HostKeyRepository.check].
 * Answers stay withheld until the host key was accepted, so a rejected key cannot receive them.
 */
class SshAuthGate(private val password: String) : UserInfo, UIKeyboardInteractive {
    @Volatile
    var accepted: Boolean = false

    @Volatile
    var passwordRequested: Boolean = false

    override fun getPassphrase(): String? = null

    override fun getPassword(): String? {
        passwordRequested = true
        return if (accepted) password else null
    }

    override fun promptPassword(message: String?): Boolean {
        passwordRequested = true
        return accepted && password.isNotBlank()
    }

    override fun promptPassphrase(message: String?): Boolean = false

    override fun promptYesNo(message: String?): Boolean = false

    override fun showMessage(message: String?) = Unit

    override fun promptKeyboardInteractive(
        destination: String?,
        name: String?,
        instruction: String?,
        prompt: Array<out String>?,
        echo: BooleanArray?,
    ): Array<String>? {
        passwordRequested = true
        if (!accepted || password.isBlank() || prompt == null) return null
        return Array(prompt.size) { password }
    }
}

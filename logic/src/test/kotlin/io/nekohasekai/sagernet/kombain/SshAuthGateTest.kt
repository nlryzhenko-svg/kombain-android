package io.nekohasekai.sagernet.kombain

import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.UserInfo
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList

class SshAuthGateTest {
    @Test
    fun rejectedHostKeyDoesNotSendThePassword() {
        val seen = CopyOnWriteArrayList<String>()
        val sshd = SshServer.setUpDefaultServer()
        sshd.port = 0
        sshd.keyPairProvider = SimpleGeneratorHostKeyProvider(Files.createTempFile("dak-host", ".ser"))
        sshd.passwordAuthenticator = org.apache.sshd.server.auth.password.PasswordAuthenticator { _, password, _ ->
            seen.add(password)
            false
        }
        sshd.start()
        try {
            val gate = SshAuthGate("secret-password")
            val jsch = JSch()
            jsch.hostKeyRepository = rejectAll()
            val session = jsch.getSession("root", "127.0.0.1", sshd.port)
            session.userInfo = gate
            session.setConfig("StrictHostKeyChecking", "yes")
            session.timeout = 5_000
            val failed = runCatching { session.connect(5_000) }.isFailure
            session.disconnect()
            assertTrue(failed)
            assertFalse(gate.passwordRequested)
            assertTrue(seen.isEmpty())
        } finally {
            sshd.stop()
        }
    }

    @Test
    fun acceptedHostKeyIsAllowedToSendThePassword() {
        val seen = CopyOnWriteArrayList<String>()
        val sshd = SshServer.setUpDefaultServer()
        sshd.port = 0
        sshd.keyPairProvider = SimpleGeneratorHostKeyProvider(Files.createTempFile("dak-host", ".ser"))
        sshd.passwordAuthenticator = org.apache.sshd.server.auth.password.PasswordAuthenticator { _, password, _ ->
            seen.add(password)
            false
        }
        sshd.start()
        try {
            val gate = SshAuthGate("secret-password")
            val jsch = JSch()
            jsch.hostKeyRepository = object : HostKeyRepository {
                override fun check(host: String, key: ByteArray): Int {
                    gate.accepted = true
                    return HostKeyRepository.OK
                }
                override fun add(hostkey: HostKey, ui: UserInfo) = Unit
                override fun remove(host: String?, type: String?) = Unit
                override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
                override fun getKnownHostsRepositoryID() = "test"
                override fun getHostKey(): Array<HostKey> = emptyArray()
                override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
            }
            val session = jsch.getSession("root", "127.0.0.1", sshd.port)
            session.userInfo = gate
            session.setConfig("StrictHostKeyChecking", "yes")
            session.timeout = 5_000
            val error = runCatching { session.connect(5_000) }.exceptionOrNull()
            session.disconnect()
            assertTrue(gate.passwordRequested, "connect failed before the password: $error")
            assertTrue(seen.contains("secret-password"))
        } finally {
            sshd.stop()
        }
    }

    private fun rejectAll(): HostKeyRepository = object : HostKeyRepository {
        override fun check(host: String, key: ByteArray) = HostKeyRepository.NOT_INCLUDED
        override fun add(hostkey: HostKey, ui: UserInfo) = Unit
        override fun remove(host: String?, type: String?) = Unit
        override fun remove(host: String?, type: String?, key: ByteArray?) = Unit
        override fun getKnownHostsRepositoryID() = "test"
        override fun getHostKey(): Array<HostKey> = emptyArray()
        override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
    }
}

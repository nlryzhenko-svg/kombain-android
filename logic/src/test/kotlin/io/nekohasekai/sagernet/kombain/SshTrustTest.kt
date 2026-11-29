package io.nekohasekai.sagernet.kombain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class SshTrustTest {
    @Test
    fun fingerprintMatchesOpenSshSha256() {
        val blob = "ssh-ed25519 test key".encodeToByteArray()
        assertEquals("SHA256:rNQiu1u0JDCNa9KtjQy3XH/8zGkR+GTgatoN3dPKg88", SshTrust.opensshSha256(blob))
    }

    @Test
    fun matchingPinIsAcceptedWithoutAsking() {
        val pin = "SHA256:abc"
        var asked = false
        val decision = SshTrust.decide(pin, pin) {
            asked = true
            true
        }
        assertEquals(SshTrust.Decision.ACCEPT, decision)
        assertFalse(asked)
    }

    @Test
    fun differentSha256IsChangedAndDoesNotAsk() {
        var asked = false
        val decision = SshTrust.decide("SHA256:old", "SHA256:new") {
            asked = true
            true
        }
        assertEquals(SshTrust.Decision.CHANGED, decision)
        assertFalse(asked)
    }

    @Test
    fun legacyMd5AndEmptyPinRequireApproval() {
        assertEquals(SshTrust.Decision.REJECT, SshTrust.decide("aa:bb:cc:dd", "SHA256:new") { false })
        assertEquals(SshTrust.Decision.ACCEPT, SshTrust.decide("", "SHA256:new") { true })
        assertEquals(SshTrust.Decision.REJECT, SshTrust.decide("", "SHA256:new") { false })
    }
}

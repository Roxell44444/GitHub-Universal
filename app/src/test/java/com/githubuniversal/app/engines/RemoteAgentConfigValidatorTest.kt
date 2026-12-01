package com.githubuniversal.app.engines

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteAgentConfigValidatorTest {
    @Test fun acceptsHttpsEndpointAndNormalizesCertificateFingerprint() {
        val fingerprint = "AA".repeat(32)
        val config = RemoteAgentConfigValidator.create(
            "https://192.168.1.4:47831/",
            fingerprint.chunked(2).joinToString(":"),
            "abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG"
        )
        assertEquals("https://192.168.1.4:47831", config.endpoint)
        assertEquals(fingerprint.lowercase(), config.certificateFingerprint)
    }

    @Test fun refusesHttpAndEndpointWithCredentialsOrPath() {
        assertTrue(runCatching {
            RemoteAgentConfigValidator.normalizeEndpoint("http://192.168.1.4:47831")
        }.isFailure)
        assertTrue(runCatching {
            RemoteAgentConfigValidator.normalizeEndpoint("https://user:pass@192.168.1.4:47831")
        }.isFailure)
        assertTrue(runCatching {
            RemoteAgentConfigValidator.normalizeEndpoint("https://192.168.1.4:47831/api")
        }.isFailure)
    }

    @Test fun validatesFingerprintAndPairingToken() {
        assertTrue(runCatching {
            RemoteAgentConfigValidator.normalizeFingerprint("abc123")
        }.isFailure)
        assertTrue(runCatching {
            RemoteAgentConfigValidator.validateToken("short")
        }.isFailure)
    }
}

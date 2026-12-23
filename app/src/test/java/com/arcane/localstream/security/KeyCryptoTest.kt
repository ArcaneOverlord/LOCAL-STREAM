package com.arcane.localstream.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyCryptoTest {
    @Test fun saltedTokenHashVerifiesOnlyTheOriginalToken() {
        val token = "ls_scoped_test-token"
        val salt = "00112233445566778899aabbccddeeff"
        val hash = KeyCrypto.hashToken(token, salt)
        assertTrue(KeyCrypto.verifyToken(token, salt, hash))
        assertFalse(KeyCrypto.verifyToken("different-token", salt, hash))
    }

    @Test fun malformedStoredHashMaterialFailsClosed() {
        assertFalse(KeyCrypto.verifyToken("token", "not-hex", "00"))
        assertFalse(KeyCrypto.verifyToken("", "0011", "00"))
        assertFalse(KeyCrypto.verifyToken(null, "0011", "00"))
    }

    @Test fun hashComparisonIsCaseInsensitiveForHex() {
        val token = "token"
        val salt = "0011"
        val hash = KeyCrypto.hashToken(token, salt)
        assertTrue(KeyCrypto.constantTimeEqualsHex(hash, hash.uppercase()))
    }
}

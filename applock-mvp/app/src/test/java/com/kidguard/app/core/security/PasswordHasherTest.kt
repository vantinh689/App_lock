package com.kidguard.app.core.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PasswordHasherTest {

    private val hasher = PasswordHasher()

    @Test
    fun `identical secrets produce distinct random salts and hashes`() {
        val hash1 = hasher.hashSecret("2580".toCharArray(), iterations = 10_000)
        val hash2 = hasher.hashSecret("2580".toCharArray(), iterations = 10_000)

        assertNotEquals(hash1.saltBase64, hash2.saltBase64)
        assertNotEquals(hash1.hashBase64, hash2.hashBase64)
        assertTrue(hasher.verifySecret("2580".toCharArray(), hash1))
        assertTrue(hasher.verifySecret("2580".toCharArray(), hash2))
    }

    @Test
    fun `wrong secret or malformed hash returns false safely`() {
        val stored = hasher.hashSecret("904218".toCharArray(), iterations = 10_000)

        assertFalse(hasher.verifySecret("904219".toCharArray(), stored))
        assertFalse(hasher.verifySecret(charArrayOf(), stored))
        assertFalse(
            hasher.verifySecret(
                "904218".toCharArray(),
                SaltedHash(hashBase64 = "!!!not-base64!!!", saltBase64 = stored.saltBase64, iterations = 10_000)
            )
        )
    }
}
